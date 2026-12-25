using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// The host's side for games that take players directly at a UDP port. Asks the game for its world and gives every
    /// player's connection a port of its own towards the game.
    /// </summary>
    internal sealed class ClassicHost : IDisposable
    {
        /// <summary>Most connections one player holds; a further one replaces the oldest.</summary>
        private const int MaxConnections = 8;

        /// <summary>How long a connection without any packet is kept.</summary>
        private static readonly TimeSpan ConnectionIdle = TimeSpan.FromSeconds(60);

        private static readonly IPEndPoint PingAddress = new IPEndPoint(IPAddress.Loopback, ClassicPacket.GamePort);

        private readonly Socket _finder = BedrockUdp.Open(IPAddress.Loopback);
        private readonly ulong _id = BedrockUdp.RandomId();
        private readonly Action<byte[], int, IPEndPoint> _toPlayer;
        private readonly object _gate = new object();
        private readonly Dictionary<string, byte[]> _keys = new Dictionary<string, byte[]>();
        private readonly List<Connection> _connections = new List<Connection>();
        private readonly Dictionary<IPEndPoint, Connection> _lanes = new Dictionary<IPEndPoint, Connection>();
        private volatile IPEndPoint _gameAddress = PingAddress;
        private volatile bool _active;
        private volatile bool _closed;

        /// <param name="toPlayer">Sends a game packet through the tunnel to the given address.</param>
        public ClassicHost(Action<byte[], int, IPEndPoint> toPlayer)
        {
            _toPlayer = toPlayer;
        }

        /// <summary>Raised on a worker thread whenever the game answers with its world description.</summary>
        public event Action<byte[]> WorldReceived;

        /// <summary>Whether players may connect to the game this way.</summary>
        public bool Active
        {
            set => _active = value;
        }

        public void Start()
        {
            BedrockUdp.ReceiveLoop(_finder, "Bedrock ping", () => _closed, HandlePong);
        }

        /// <summary>Asks the game for its world and closes connections that are no longer used.</summary>
        public void Refresh()
        {
            BedrockUdp.Send(_finder, ClassicPacket.Ping((ulong)Environment.TickCount, _id), PingAddress);
            lock (_gate)
                _connections.Where(c => DateTime.UtcNow - c.Port.LastActivity > ConnectionIdle).ToList().ForEach(Close);
        }

        /// <summary>The key of a player, the same one until <see cref="Disconnect"/>.</summary>
        public byte[] KeyOf(string machineId)
        {
            lock (_gate)
            {
                if (!_keys.TryGetValue(machineId, out var key))
                    _keys[machineId] = key = TunnelKey.Create();
                return key;
            }
        }

        /// <summary>Closes the connections of a player and makes their key useless. Returns the number of connections.</summary>
        public int Disconnect(string machineId)
        {
            lock (_gate)
            {
                _keys.Remove(machineId);
                var own = _connections.Where(c => c.MachineId == machineId).ToList();
                own.ForEach(Close);
                return own.Count;
            }
        }

        /// <summary>Takes a tunnel packet of a player's connection; <c>false</c> when it belongs to none.</summary>
        public bool HandleTunnel(byte[] data, int length, IPEndPoint from)
        {
            var (key, number) = TunnelKey.Read(data, length);
            Connection connection;
            lock (_gate)
            {
                _lanes.TryGetValue(from, out connection);
                if (key != null)
                {
                    string machineId = _keys.FirstOrDefault(k => k.Value.SequenceEqual(key)).Key;
                    if (machineId != null && _active && !_closed)
                        AddLane(machineId, number, from);
                    return true;
                }
            }
            connection?.Port.SendToGame(data, length);
            return connection != null;
        }

        public void Dispose()
        {
            lock (_gate)
            {
                _closed = true;
                _connections.ToList().ForEach(Close);
            }
            _finder.Close();
        }

        private void HandlePong(byte[] data, int length, IPEndPoint from)
        {
            byte[] world = from.Equals(PingAddress) ? ClassicPacket.WorldData(data, length) : null;
            if (world == null || world.Length > BedrockWorld.MaxSize)
                return;
            string text = ClassicPacket.Fields(world).ElementAtOrDefault(ClassicPacket.PortField);
            _gameAddress = ushort.TryParse(text, out ushort port) && port > 0 ? new IPEndPoint(IPAddress.Loopback, port) : PingAddress;
            WorldReceived?.Invoke(world);
        }

        /// <summary>Adds a lane to a player's connection, which is opened with its first one.</summary>
        private void AddLane(string machineId, ulong number, IPEndPoint lane)
        {
            if (_lanes.TryGetValue(lane, out var previous))
            {
                if (previous.MachineId == machineId && previous.Number == number)
                    return;
                Close(previous);
            }
            var connection = _connections.FirstOrDefault(c => c.MachineId == machineId && c.Number == number) ?? Open(machineId, number);
            if (connection.Lanes.Add(lane))
                _lanes[lane] = connection;
        }

        private Connection Open(string machineId, ulong number)
        {
            var own = _connections.Where(c => c.MachineId == machineId).ToList();
            if (own.Count >= MaxConnections)
                Close(own.OrderBy(c => c.Port.LastActivity).First());
            var connection = new Connection(machineId, number);
            connection.Port = new GamePort("Bedrock game port", BedrockUdp.IsThisComputer, (data, length) => _toPlayer(data, length, connection.Lanes.Next()));
            connection.Port.AddGameAddress(_gameAddress);
            _connections.Add(connection);
            LinkLog.Info("A player's Bedrock game connects to the world.");
            return connection;
        }

        private void Close(Connection connection)
        {
            _connections.Remove(connection);
            foreach (var lane in connection.Lanes.All())
                _lanes.Remove(lane);
            connection.Port.Dispose();
        }

        private sealed class Connection
        {
            public Connection(string machineId, ulong number)
            {
                MachineId = machineId;
                Number = number;
            }

            public string MachineId { get; }

            /// <summary>Number the player's Campfire gave the connection.</summary>
            public ulong Number { get; }

            /// <summary>Where the packets of this connection arrive from in the tunnel.</summary>
            public TunnelLanes<IPEndPoint> Lanes { get; } = new TunnelLanes<IPEndPoint>();

            public GamePort Port { get; set; }
        }
    }
}
