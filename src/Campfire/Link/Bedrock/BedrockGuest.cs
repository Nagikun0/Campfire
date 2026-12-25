using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// Runs next to a player's Bedrock game. Shows the host's world in the game's LAN list, passes signaling to the
    /// host and carries the game traffic into the tunnel.
    /// </summary>
    internal sealed class BedrockGuest : IDisposable
    {
        /// <summary>Most connections open at once; a further one replaces the oldest.</summary>
        private const int MaxConnections = 8;

        /// <summary>Error code sent to the game while the host cannot be reached.</summary>
        private const string UnreachableCode = "1";

        private static readonly TimeSpan AnnounceInterval = TimeSpan.FromSeconds(1.5);

        /// <summary>How long a connection without any packet is kept.</summary>
        private static readonly TimeSpan ConnectionIdle = TimeSpan.FromSeconds(60);

        private static readonly IPEndPoint GameAddress = new IPEndPoint(IPAddress.Loopback, DiscoveryPacket.GamePort);

        private readonly Func<string> _entryName;
        private readonly DiscoverySocket _discovery = new DiscoverySocket(IPAddress.Any);
        private readonly ClassicGuest _classic;
        private readonly object _gate = new object();
        private readonly Dictionary<ulong, Player> _players = new Dictionary<ulong, Player>();
        private readonly List<Connection> _connections = new List<Connection>();
        private volatile byte[] _worldData;
        private volatile BedrockWorld _world;
        private volatile BedrockLink _link;
        private volatile IPEndPoint _tunnel;
        private volatile bool _closed;

        /// <param name="entryName">The name of the world in the LAN list; called on a worker thread.</param>
        private BedrockGuest(Func<string> entryName)
        {
            _entryName = entryName;
            _classic = new ClassicGuest(() => _tunnel);
        }

        /// <summary>Raised on a worker thread when the host sends another world description.</summary>
        public event Action WorldChanged;

        /// <summary>The host's world, or <c>null</c> before it is known.</summary>
        public BedrockWorld World => _world;

        /// <summary>The local address that leads to the host's tunnel port.</summary>
        public IPEndPoint Tunnel
        {
            set => _tunnel = value;
        }

        public static BedrockGuest Start(Func<string> entryName)
        {
            var guest = new BedrockGuest(entryName);
            guest._discovery.TextReceived += guest.OnGameText;
            guest._discovery.Start("Bedrock discovery");
            _ = guest.RunAsync();
            return guest;
        }

        /// <summary>Uses <paramref name="link"/> to talk to the host until it ends.</summary>
        public async Task ServeAsync(BedrockLink link, CancellationToken token)
        {
            _link = link;
            try
            {
                await link.RunAsync(OnWorld, OnHostText, key => _classic.Key = key, token).ConfigureAwait(false);
            }
            finally
            {
                if (_link == link)
                    _link = null;
            }
        }

        public void Dispose()
        {
            lock (_gate)
            {
                if (_closed)
                    return;
                _closed = true;
                _connections.ToList().ForEach(Close);
            }
            _discovery.Dispose();
            _classic.Dispose();
            _link?.Dispose();
        }

        // ======================== World ========================

        /// <summary>Puts the world into the game's LAN list again and again, and closes unused connections.</summary>
        private async Task RunAsync()
        {
            while (!_closed)
            {
                var world = _worldData;
                if (world != null && ClassicPacket.IsWorldData(world))
                    _classic.Announce(world, _entryName());
                else
                    _classic.Withdraw();
                if (world != null && !ClassicPacket.IsWorldData(world))
                    _discovery.SendWorld(BedrockWorld.WithName(world, _entryName()), GameAddress);
                lock (_gate)
                    _connections.Where(c => DateTime.UtcNow - c.Port.LastActivity > ConnectionIdle).ToList().ForEach(Close);
                await Task.Delay(AnnounceInterval).ConfigureAwait(false);
            }
        }

        private void OnWorld(byte[] data)
        {
            _worldData = data.Length > 0 ? data : null;
            _world = data.Length > 0 ? BedrockWorld.Parse(data) : null;
            WorldChanged?.Invoke();
        }

        // ======================== Signaling ========================

        /// <summary>Signaling of the game on this computer on its way to the host.</summary>
        private void OnGameText(DiscoveryPacket packet, IPEndPoint from)
        {
            var signal = BedrockSignal.Parse(packet.Text);
            if (signal == null || !BedrockUdp.IsThisComputer(from.Address))
                return;
            var player = new Player(packet, from);
            lock (_gate)
                _players[packet.Sender] = player;

            Connection connection;
            lock (_gate)
                connection = _connections.FirstOrDefault(c => c.Id == signal.ConnectionId);
            switch (signal.Type)
            {
                case BedrockSignal.Offer when connection == null:
                    var link = _link;
                    var opened = link == null || _tunnel == null ? null : OpenConnection(signal.ConnectionId);
                    if (opened == null)
                    {
                        SendToGame(player, new BedrockSignal(BedrockSignal.Error, signal.ConnectionId, UnreachableCode));
                        return;
                    }
                    LinkLog.Info("The Bedrock game on this computer connects to the room's world.");
                    foreach (string candidate in SessionDescription.Candidates(signal.Data))
                        opened.Port.AddGameAddress(SessionDescription.ParseCandidate(candidate));
                    link.SendSignal(packet.Sender, new BedrockSignal(BedrockSignal.Offer, signal.ConnectionId, SessionDescription.WithoutCandidates(signal.Data)).ToString());
                    break;
                case BedrockSignal.Candidate:
                    connection?.Port.AddGameAddress(SessionDescription.ParseCandidate(signal.Data));
                    break;
                case BedrockSignal.Error:
                    LinkLog.Warn("The Bedrock game reports " + BedrockSignal.Describe(packet.Text) + ".");
                    _link?.SendSignal(packet.Sender, packet.Text);
                    if (connection != null)
                    {
                        lock (_gate)
                            Close(connection);
                    }
                    break;
            }
        }

        /// <summary>Signaling of the host on its way to the game on this computer.</summary>
        private void OnHostText(ulong gameId, string text)
        {
            var signal = BedrockSignal.Parse(text);
            Player player;
            Connection connection;
            lock (_gate)
            {
                _players.TryGetValue(gameId, out player);
                connection = signal == null ? null : _connections.FirstOrDefault(c => c.Id == signal.ConnectionId);
            }
            if (player == null || connection == null)
                return;
            if (signal.Type == BedrockSignal.Error)
            {
                LinkLog.Warn("The host reports " + BedrockSignal.Describe(text) + ".");
                SendToGame(player, signal);
                lock (_gate)
                    Close(connection);
                return;
            }
            string ufrag = signal.Type == BedrockSignal.Answer ? SessionDescription.Ufrag(signal.Data) : null;
            if (ufrag == null)
                return;
            SendToGame(player, new BedrockSignal(BedrockSignal.Answer, signal.ConnectionId, SessionDescription.WithoutCandidates(signal.Data)));
            foreach (string candidate in SessionDescription.LocalCandidates(connection.Port.Port, ufrag))
                SendToGame(player, new BedrockSignal(BedrockSignal.Candidate, signal.ConnectionId, candidate));
        }

        private void SendToGame(Player player, BedrockSignal signal)
        {
            _discovery.SendText(player.NetworkId, player.Version, signal.ToString(), player.Address);
        }

        // ======================== Game traffic ========================

        /// <summary>A new connection with its own way into the tunnel, or <c>null</c> once the room has ended.</summary>
        private Connection OpenConnection(ulong id)
        {
            lock (_gate)
            {
                if (_closed)
                    return null;
                if (_connections.Count >= MaxConnections)
                    Close(_connections[0]);
                var connection = new Connection(id, BedrockUdp.Open(IPAddress.Loopback));
                connection.Port = new GamePort("Bedrock game port", BedrockUdp.IsThisComputer, (data, length) =>
                {
                    var tunnel = _tunnel;
                    if (tunnel != null)
                        BedrockUdp.Send(connection.Socket, data, length, tunnel);
                });
                BedrockUdp.ReceiveLoop(connection.Socket, "Bedrock tunnel", () => connection.Closed, (data, length, from) =>
                {
                    if (from.Equals(_tunnel))
                        connection.Port.SendToGame(data, length);
                });
                _connections.Add(connection);
                return connection;
            }
        }

        private void Close(Connection connection)
        {
            if (!_connections.Remove(connection))
                return;
            connection.Closed = true;
            connection.Port.Dispose();
            connection.Socket.Close();
        }

        /// <summary>A game on this computer that takes part in signaling.</summary>
        private sealed class Player
        {
            public Player(DiscoveryPacket packet, IPEndPoint address)
            {
                NetworkId = packet.Sender;
                Version = packet.SenderVersion;
                Address = address;
            }

            public ulong NetworkId { get; }

            /// <summary>Discovery version of the game.</summary>
            public ulong Version { get; }

            public IPEndPoint Address { get; }
        }

        private sealed class Connection
        {
            public Connection(ulong id, Socket socket)
            {
                Id = id;
                Socket = socket;
            }

            public ulong Id { get; }

            /// <summary>The socket whose packets the host tells this connection by.</summary>
            public Socket Socket { get; }

            public GamePort Port { get; set; }

            public volatile bool Closed;
        }
    }
}
