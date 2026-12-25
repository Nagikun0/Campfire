using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Threading;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// The player's side for games that take players directly at a UDP port. Answers the game's search for LAN worlds
    /// with the host's world and carries every connection of the game into the tunnel.
    /// </summary>
    internal sealed class ClassicGuest : IDisposable
    {
        /// <summary>Most connections open at once; a further one replaces the least used.</summary>
        private const int MaxConnections = 8;

        /// <summary>How long a connection without any packet is kept.</summary>
        private static readonly TimeSpan ConnectionIdle = TimeSpan.FromSeconds(60);

        /// <summary>How often the lanes of a connection are named to the host again.</summary>
        private static readonly TimeSpan NameInterval = TimeSpan.FromSeconds(10);

        private static readonly IPEndPoint GameAddress = new IPEndPoint(IPAddress.Loopback, ClassicPacket.GamePort);

        private readonly Func<IPEndPoint> _tunnel;
        private readonly object _gate = new object();
        private readonly Dictionary<IPEndPoint, Connection> _connections = new Dictionary<IPEndPoint, Connection>();
        private Socket _relay;
        private volatile Socket _search;
        private volatile byte[] _world;
        private volatile byte[] _key;
        private volatile bool _closed;

        /// <param name="tunnel">The local address that leads to the host's tunnel port, or <c>null</c>.</param>
        public ClassicGuest(Func<IPEndPoint> tunnel)
        {
            _tunnel = tunnel;
        }

        /// <summary>The key that names this player in the tunnel.</summary>
        public byte[] Key
        {
            set => _key = value;
        }

        /// <summary>Shows a world in the game's LAN list; called again and again with the current description.</summary>
        public void Announce(byte[] worldData, string name)
        {
            lock (_gate)
            {
                if (_closed)
                    return;
                if (_relay == null)
                {
                    var relay = BedrockUdp.Open(IPAddress.Any);
                    _relay = relay;
                    BedrockUdp.ReceiveLoop(relay, "Bedrock game port", () => _closed, HandleGame);
                }
                _world = BedrockWorld.WithPort(BedrockWorld.WithName(worldData, name), BedrockUdp.PortOf(_relay));
                if (_search == null && !TryOpenSearch())
                    BedrockUdp.Send(_relay, ClassicPacket.Pong(null, _world), GameAddress);
            }
            Maintain();
        }

        /// <summary>Takes the world out of the LAN list. Open connections stay.</summary>
        public void Withdraw()
        {
            lock (_gate)
            {
                _world = null;
                var search = _search;
                _search = null;
                search?.Close();
            }
            Maintain();
        }

        public void Dispose()
        {
            Withdraw();
            lock (_gate)
            {
                _closed = true;
                _connections.Values.ToList().ForEach(Close);
                _relay?.Close();
            }
        }

        /// <summary>Takes the port the game sends its search to. <c>false</c> while the game holds it itself.</summary>
        private bool TryOpenSearch()
        {
            Socket search;
            try
            {
                search = BedrockUdp.OpenExactly(IPAddress.Any, ClassicPacket.GamePort);
            }
            catch (SocketException)
            {
                return false;
            }
            _search = search;
            BedrockUdp.ReceiveLoop(search, "Bedrock search", () => _search != search, AnswerPing);
            return true;
        }

        private void AnswerPing(byte[] data, int length, IPEndPoint from)
        {
            var world = _world;
            if (world != null && ClassicPacket.IsPing(data, length) && BedrockUdp.IsThisComputer(from.Address))
                BedrockUdp.Send(_relay, ClassicPacket.Pong(data, world), from);
        }

        /// <summary>Passes a packet of the game on this computer to the host.</summary>
        private void HandleGame(byte[] data, int length, IPEndPoint from)
        {
            if (!BedrockUdp.IsThisComputer(from.Address))
                return;
            if (ClassicPacket.IsPing(data, length))
            {
                AnswerPing(data, length, from);
                return;
            }
            bool opens = ClassicPacket.IsConnectRequest(data, length);
            var tunnel = _tunnel();
            if (tunnel == null || _key == null)
                return;
            Connection connection;
            lock (_gate)
            {
                if (!_connections.TryGetValue(from, out connection))
                {
                    if (!opens || _closed)
                        return;
                    connection = Open(from);
                }
            }
            connection.Touch();
            if (opens || !connection.Answered)
                NameLanes(connection);
            BedrockUdp.Send(connection.Lanes.Next(), data, length, tunnel);
        }

        /// <summary>Tells the host which connection the lanes belong to.</summary>
        private void NameLanes(Connection connection)
        {
            var tunnel = _tunnel();
            var key = _key;
            if (tunnel == null || key == null)
                return;
            connection.NamedAt = DateTime.UtcNow;
            byte[] packet = TunnelKey.Packet(key, connection.Number);
            foreach (var lane in connection.Lanes.All())
                BedrockUdp.Send(lane, packet, tunnel);
        }

        private Connection Open(IPEndPoint game)
        {
            if (_connections.Count >= MaxConnections)
                Close(_connections.Values.OrderBy(c => c.LastActivity).First());
            var connection = new Connection(game);
            for (int i = 0; i < TunnelLanes<Socket>.Count; i++)
            {
                var lane = BedrockUdp.Open(IPAddress.Loopback);
                connection.Lanes.Add(lane);
                BedrockUdp.ReceiveLoop(lane, "Bedrock tunnel", () => connection.Closed, (data, length, from) =>
                {
                    if (!from.Equals(_tunnel()))
                        return;
                    connection.Answered = true;
                    connection.Touch();
                    BedrockUdp.Send(_relay, data, length, game);
                });
            }
            _connections[game] = connection;
            LinkLog.Info("The Bedrock game on this computer connects to the room's world.");
            return connection;
        }

        /// <summary>Closes unused connections and names the lanes of the others.</summary>
        private void Maintain()
        {
            List<Connection> due;
            lock (_gate)
            {
                _connections.Values.Where(c => DateTime.UtcNow - c.LastActivity > ConnectionIdle).ToList().ForEach(Close);
                due = _connections.Values.Where(c => DateTime.UtcNow - c.NamedAt > NameInterval).ToList();
            }
            due.ForEach(NameLanes);
        }

        private void Close(Connection connection)
        {
            _connections.Remove(connection.Game);
            connection.Closed = true;
            foreach (var lane in connection.Lanes.All())
                lane.Close();
        }

        private sealed class Connection
        {
            private long _lastActivity = DateTime.UtcNow.Ticks;

            public Connection(IPEndPoint game)
            {
                Game = game;
            }

            public IPEndPoint Game { get; }

            /// <summary>Random number the host tells this connection by.</summary>
            public ulong Number { get; } = BedrockUdp.RandomId();

            /// <summary>The sockets that lead into the tunnel.</summary>
            public TunnelLanes<Socket> Lanes { get; } = new TunnelLanes<Socket>();

            /// <summary>When the lanes were last named to the host, in UTC.</summary>
            public DateTime NamedAt { get; set; }

            /// <summary>Whether a packet of the host has arrived.</summary>
            public volatile bool Answered;

            public volatile bool Closed;

            public DateTime LastActivity => new DateTime(Interlocked.Read(ref _lastActivity), DateTimeKind.Utc);

            public void Touch()
            {
                Interlocked.Exchange(ref _lastActivity, DateTime.UtcNow.Ticks);
            }
        }
    }
}
