using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link.Room;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// Runs next to the hosting Bedrock game. Finds its world, passes signaling between the game and the players, and
    /// carries the game traffic of every player through one UDP port.
    /// </summary>
    internal sealed class BedrockHost : IDisposable
    {
        /// <summary>Most connections one player holds; a further one replaces the oldest.</summary>
        private const int MaxConnections = 8;

        /// <summary>Most games one player signals from; a further one replaces the oldest.</summary>
        private const int MaxGames = 4;

        /// <summary>Error code sent to a player's game while no world is open.</summary>
        private const string NoWorldCode = "1";

        private static readonly TimeSpan RequestInterval = TimeSpan.FromSeconds(2);

        /// <summary>How long the game may leave requests unanswered before its world counts as closed.</summary>
        private static readonly TimeSpan WorldSilence = TimeSpan.FromSeconds(20);

        /// <summary>How long a connection without any packet is kept.</summary>
        private static readonly TimeSpan ConnectionIdle = TimeSpan.FromSeconds(60);

        /// <summary>How long the discovery port may take to answer before a world found by a ping is used.</summary>
        private static readonly TimeSpan ClassicDelay = TimeSpan.FromSeconds(1.5);

        private static readonly IPEndPoint GameAddress = new IPEndPoint(IPAddress.Loopback, DiscoveryPacket.GamePort);

        private readonly ClassicHost _classic;
        private readonly DiscoverySocket _finder = new DiscoverySocket(IPAddress.Loopback);
        private readonly Socket _tunnel = BedrockUdp.Open(IPAddress.Loopback, RoomServer.PreferredPort);
        private readonly TaskCompletionSource<bool> _found = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        private readonly object _gate = new object();
        private readonly Dictionary<string, BedrockLink> _links = new Dictionary<string, BedrockLink>();
        private readonly List<Game> _games = new List<Game>();
        private readonly List<Connection> _connections = new List<Connection>();
        private readonly Dictionary<IPEndPoint, Connection> _tunnelSources = new Dictionary<IPEndPoint, Connection>();
        private readonly object _worldGate = new object();
        private volatile FoundWorld _world;
        private DateTime? _classicSeen;
        private volatile bool _closed;

        private BedrockHost()
        {
            TunnelPort = BedrockUdp.PortOf(_tunnel);
            _classic = new ClassicHost((data, length, player) => BedrockUdp.Send(_tunnel, data, length, player));
        }

        /// <summary>Raised on a worker thread when the world appears or its description changes.</summary>
        public event Action WorldChanged;

        /// <summary>The UDP port of this computer that takes the players' game traffic.</summary>
        public int TunnelPort { get; }

        /// <summary>The world, or <c>null</c> before it is found.</summary>
        public BedrockWorld World => _world?.Info;

        /// <summary>Whether the game still answers with its world.</summary>
        public bool IsWorldOpen => _world != null && DateTime.UtcNow - _world.Seen < WorldSilence;

        public static BedrockHost Start()
        {
            var host = new BedrockHost();
            host._finder.WorldReceived += host.OnWorld;
            host._finder.Start("Bedrock finder");
            host._classic.WorldReceived += host.OnClassicWorld;
            host._classic.Start();
            BedrockUdp.ReceiveLoop(host._tunnel, "Bedrock tunnel", () => host._closed, host.HandleTunnel);
            _ = host.RunAsync();
            return host;
        }

        /// <summary>Completes once a world on this computer has been found.</summary>
        public async Task WaitForWorldAsync(CancellationToken token)
        {
            using (token.Register(() => _found.TrySetCanceled()))
                await _found.Task.ConfigureAwait(false);
        }

        /// <summary>Serves the signaling connection of a player until it ends. A newer one of the same player replaces it.</summary>
        public async Task ServeAsync(string machineId, BedrockLink link, CancellationToken token)
        {
            BedrockLink previous;
            lock (_gate)
            {
                _links.TryGetValue(machineId, out previous);
                _links[machineId] = link;
            }
            previous?.Dispose();
            link.SendKey(_classic.KeyOf(machineId));
            link.SendWorld(_world?.Data);
            try
            {
                await link.RunAsync(_ => { }, (game, text) => OnPlayerText(machineId, game, text), _ => { }, token).ConfigureAwait(false);
            }
            finally
            {
                lock (_gate)
                {
                    if (_links.TryGetValue(machineId, out var current) && current == link)
                        _links.Remove(machineId);
                }
            }
        }

        /// <summary>Closes everything a player has open. Returns the number of closed game connections.</summary>
        public int Disconnect(string machineId)
        {
            BedrockLink link;
            int closed;
            lock (_gate)
            {
                if (_links.TryGetValue(machineId, out link))
                    _links.Remove(machineId);
                var own = _connections.Where(c => c.Game.MachineId == machineId).ToList();
                closed = own.Count;
                own.ForEach(Close);
                _games.Where(g => g.MachineId == machineId).ToList().ForEach(Close);
            }
            closed += _classic.Disconnect(machineId);
            link?.Dispose();
            return closed;
        }

        public void Dispose()
        {
            List<BedrockLink> links;
            lock (_gate)
            {
                if (_closed)
                    return;
                _closed = true;
                links = _links.Values.ToList();
                _links.Clear();
                _connections.ToList().ForEach(Close);
                _games.ToList().ForEach(Close);
            }
            links.ForEach(l => l.Dispose());
            _finder.Dispose();
            _classic.Dispose();
            _tunnel.Close();
            _found.TrySetCanceled();
        }

        // ======================== World ========================

        private async Task RunAsync()
        {
            while (!_closed)
            {
                _finder.SendRequest(GameAddress);
                _classic.Refresh();
                lock (_gate)
                    _connections.Where(c => DateTime.UtcNow - c.Port.LastActivity > ConnectionIdle).ToList().ForEach(Close);
                await Task.Delay(RequestInterval).ConfigureAwait(false);
            }
        }

        private void OnWorld(DiscoveryPacket packet, IPEndPoint from)
        {
            if (from.Equals(GameAddress) && packet.WorldData.Length <= BedrockWorld.MaxSize && !ClassicPacket.IsWorldData(packet.WorldData))
                UseWorld(packet.Sender, packet.SenderVersion, packet.WorldData);
        }

        /// <summary>Uses the world of a game that takes players directly, unless the discovery port shows one.</summary>
        private void OnClassicWorld(byte[] data)
        {
            var now = DateTime.UtcNow;
            var first = _classicSeen ?? (_classicSeen = now).Value;
            var current = _world;
            if (current == null ? now - first >= ClassicDelay : ClassicPacket.IsWorldData(current.Data) || now - current.Seen >= WorldSilence)
                UseWorld(0, 0, data);
        }

        private void UseWorld(ulong networkId, ulong version, byte[] data)
        {
            bool same;
            lock (_worldGate)
            {
                var before = _world;
                same = before != null && before.NetworkId == networkId && before.Data.SequenceEqual(data);
                var info = same ? before.Info : BedrockWorld.Parse(data);
                if (info == null)
                {
                    if (before == null)
                        LinkLog.Warn($"A Bedrock world was found, but its description could not be read (format {data.FirstOrDefault()}).");
                    return;
                }
                _world = new FoundWorld(networkId, version, data, info);
                _classic.Active = ClassicPacket.IsWorldData(data);
                if (before == null)
                    LinkLog.Info($"Bedrock world found (version {(info.Version.Length > 0 ? info.Version : "unknown, format " + data[0])}).");
            }
            _found.TrySetResult(true);
            if (same)
                return;

            List<BedrockLink> links;
            lock (_gate)
                links = _links.Values.ToList();
            links.ForEach(l => l.SendWorld(data));
            WorldChanged?.Invoke();
        }

        // ======================== Signaling ========================

        /// <summary>Signaling of a player's game on its way to the hosting game.</summary>
        private void OnPlayerText(string machineId, ulong gameId, string text)
        {
            var signal = BedrockSignal.Parse(text);
            if (signal == null)
                return;
            var world = _world;
            if (world == null || ClassicPacket.IsWorldData(world.Data))
            {
                Reply(machineId, gameId, new BedrockSignal(BedrockSignal.Error, signal.ConnectionId, NoWorldCode));
                return;
            }

            if (signal.Type == BedrockSignal.Offer)
            {
                string ufrag = SessionDescription.Ufrag(signal.Data);
                var connection = ufrag == null ? null : OpenConnection(machineId, gameId, signal.ConnectionId);
                if (connection == null)
                    return;
                LinkLog.Info("A player's Bedrock game connects to the world.");
                SendToGame(connection.Game, world, new BedrockSignal(BedrockSignal.Offer, signal.ConnectionId, SessionDescription.WithoutCandidates(signal.Data)));
                foreach (string candidate in SessionDescription.LocalCandidates(connection.Port.Port, ufrag))
                    SendToGame(connection.Game, world, new BedrockSignal(BedrockSignal.Candidate, signal.ConnectionId, candidate));
            }
            else if (signal.Type == BedrockSignal.Error)
            {
                LinkLog.Warn("A player's Bedrock game reports " + BedrockSignal.Describe(text) + ".");
                Connection failed;
                lock (_gate)
                {
                    failed = _connections.FirstOrDefault(c => c.Id == signal.ConnectionId && c.Game.MachineId == machineId);
                    if (failed != null)
                        Close(failed);
                }
                if (failed != null)
                    SendToGame(failed.Game, world, signal);
            }
        }

        /// <summary>Signaling of the hosting game on its way to a player's game.</summary>
        private void OnGameText(Game game, string text)
        {
            var signal = BedrockSignal.Parse(text);
            Connection connection;
            lock (_gate)
                connection = signal == null ? null : _connections.FirstOrDefault(c => c.Id == signal.ConnectionId && c.Game == game);
            if (connection == null)
                return;
            switch (signal.Type)
            {
                case BedrockSignal.Answer:
                    connection.GameUfrag = SessionDescription.Ufrag(signal.Data);
                    foreach (string candidate in SessionDescription.Candidates(signal.Data))
                        connection.Port.AddGameAddress(SessionDescription.ParseCandidate(candidate));
                    Reply(game.MachineId, game.Id, new BedrockSignal(BedrockSignal.Answer, signal.ConnectionId, SessionDescription.WithoutCandidates(signal.Data)));
                    break;
                case BedrockSignal.Candidate:
                    connection.Port.AddGameAddress(SessionDescription.ParseCandidate(signal.Data));
                    break;
                case BedrockSignal.Error:
                    LinkLog.Warn("The Bedrock game reports " + BedrockSignal.Describe(text) + ".");
                    Reply(game.MachineId, game.Id, signal);
                    lock (_gate)
                        Close(connection);
                    break;
            }
        }

        private void Reply(string machineId, ulong gameId, BedrockSignal signal)
        {
            BedrockLink link;
            lock (_gate)
                _links.TryGetValue(machineId, out link);
            link?.SendSignal(gameId, signal.ToString());
        }

        private static void SendToGame(Game game, FoundWorld world, BedrockSignal signal)
        {
            game.Socket.SendText(world.NetworkId, world.Version, signal.ToString(), GameAddress);
        }

        /// <summary>A new connection of a player's game, or <c>null</c> when the number is taken or the room is closed.</summary>
        private Connection OpenConnection(string machineId, ulong gameId, ulong connectionId)
        {
            lock (_gate)
            {
                if (_closed || !_links.ContainsKey(machineId) || _connections.Any(c => c.Id == connectionId))
                    return null;
                var game = _games.FirstOrDefault(g => g.MachineId == machineId && g.Id == gameId);
                if (game == null)
                {
                    var others = _games.Where(g => g.MachineId == machineId).ToList();
                    if (others.Count >= MaxGames)
                        Close(others[0]);
                    game = new Game(machineId, gameId);
                    game.Socket.TextReceived += (packet, from) => OnGameText(game, packet.Text);
                    game.Socket.Start("Bedrock player");
                    _games.Add(game);
                }

                var own = _connections.Where(c => c.Game.MachineId == machineId).ToList();
                if (own.Count >= MaxConnections)
                    Close(own[0]);
                var connection = new Connection(connectionId, game);
                connection.Port = new GamePort("Bedrock game port", BedrockUdp.IsThisComputer, (data, length) =>
                {
                    var target = connection.TunnelSource;
                    if (target != null)
                        BedrockUdp.Send(_tunnel, data, length, target);
                });
                _connections.Add(connection);
                return connection;
            }
        }

        private void Close(Game game)
        {
            _connections.Where(c => c.Game == game).ToList().ForEach(Close);
            _games.Remove(game);
            game.Socket.Dispose();
        }

        private void Close(Connection connection)
        {
            if (!_connections.Remove(connection))
                return;
            if (connection.TunnelSource != null)
                _tunnelSources.Remove(connection.TunnelSource);
            connection.Port.Dispose();
        }

        // ======================== Game traffic ========================

        /// <summary>
        /// Passes a packet of a player to the hosting game. A connection check names the connection that its sender
        /// belongs to; packets of unknown senders are dropped.
        /// </summary>
        private void HandleTunnel(byte[] data, int length, IPEndPoint from)
        {
            if (_classic.HandleTunnel(data, length, from))
                return;
            Connection connection;
            lock (_gate)
            {
                _tunnelSources.TryGetValue(from, out connection);
                if (StunPacket.IsStun(data, length) && StunPacket.IsRequest(data))
                {
                    string gameUfrag = StunPacket.Username(data, length)?.Split(':')[0];
                    var named = gameUfrag == null ? null : _connections.FirstOrDefault(c => c.GameUfrag == gameUfrag);
                    if (named != null && named != connection)
                    {
                        if (named.TunnelSource != null)
                            _tunnelSources.Remove(named.TunnelSource);
                        if (connection != null)
                            connection.TunnelSource = null;
                        named.TunnelSource = from;
                        _tunnelSources[from] = named;
                        connection = named;
                    }
                }
            }
            connection?.Port.SendToGame(data, length);
        }

        private sealed class FoundWorld
        {
            public FoundWorld(ulong networkId, ulong version, byte[] data, BedrockWorld info)
            {
                NetworkId = networkId;
                Version = version;
                Data = data;
                Info = info;
                Seen = DateTime.UtcNow;
            }

            public ulong NetworkId { get; }

            /// <summary>Discovery version of the hosting game; 0 for games without the discovery port.</summary>
            public ulong Version { get; }

            public byte[] Data { get; }

            public BedrockWorld Info { get; }

            public DateTime Seen { get; }
        }

        /// <summary>A player's game as the hosting game sees it.</summary>
        private sealed class Game
        {
            public Game(string machineId, ulong id)
            {
                MachineId = machineId;
                Id = id;
            }

            public string MachineId { get; }

            /// <summary>Network ID of the game on the player's computer.</summary>
            public ulong Id { get; }

            public DiscoverySocket Socket { get; } = new DiscoverySocket(IPAddress.Loopback);
        }

        private sealed class Connection
        {
            public Connection(ulong id, Game game)
            {
                Id = id;
                Game = game;
            }

            public ulong Id { get; }

            public Game Game { get; }

            public GamePort Port { get; set; }

            /// <summary>The name the hosting game takes connection checks under.</summary>
            public volatile string GameUfrag;

            /// <summary>Where the packets of this connection arrive from in the tunnel.</summary>
            public volatile IPEndPoint TunnelSource;
        }
    }
}
