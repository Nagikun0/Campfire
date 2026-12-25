using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Threading;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// The UDP port that stands in for the remote game of one connection. Packets of the game on this computer come
    /// in here and packets of the remote game go out from here, unchanged and still encrypted.
    /// </summary>
    internal sealed class GamePort : IDisposable
    {
        private const int MaxOpenChecks = 512;

        private readonly Socket _socket;
        private readonly Action<byte[], int> _fromGame;
        private readonly Func<IPAddress, bool> _isGame;
        private readonly object _gate = new object();
        private readonly HashSet<IPEndPoint> _known = new HashSet<IPEndPoint>();
        private readonly Dictionary<string, IPEndPoint> _openChecks = new Dictionary<string, IPEndPoint>();
        private readonly Queue<string> _checkOrder = new Queue<string>();
        private IPEndPoint _dataEndPoint;
        private volatile bool _closed;
        private long _lastActivity = DateTime.UtcNow.Ticks;

        /// <param name="isGame">Tells which addresses belong to the game. Packets from other addresses are dropped.</param>
        public GamePort(string name, Func<IPAddress, bool> isGame, Action<byte[], int> fromGame)
        {
            _isGame = isGame;
            _fromGame = fromGame;
            _socket = BedrockUdp.Open(IPAddress.Any);
            Port = BedrockUdp.PortOf(_socket);
            BedrockUdp.ReceiveLoop(_socket, name, () => _closed, HandleFromGame);
        }

        public int Port { get; }

        /// <summary>When the last packet passed in either direction, in UTC.</summary>
        public DateTime LastActivity => new DateTime(Interlocked.Read(ref _lastActivity), DateTimeKind.Utc);

        /// <summary>Adds an address where the game listens; <c>null</c> and addresses that do not belong to the game are ignored.</summary>
        public void AddGameAddress(IPEndPoint address)
        {
            if (address == null || !_isGame(address.Address))
                return;
            lock (_gate)
                _known.Add(address);
        }

        /// <summary>Passes a packet of the remote game to the game on this computer.</summary>
        public void SendToGame(byte[] data, int length)
        {
            Interlocked.Exchange(ref _lastActivity, DateTime.UtcNow.Ticks);
            foreach (var target in Targets(data, length))
                BedrockUdp.Send(_socket, data, length, target);
        }

        public void Dispose()
        {
            _closed = true;
            _socket.Close();
        }

        private void HandleFromGame(byte[] data, int length, IPEndPoint from)
        {
            if (!_isGame(from.Address))
                return;
            Interlocked.Exchange(ref _lastActivity, DateTime.UtcNow.Ticks);
            lock (_gate)
            {
                _known.Add(from);
                if (!StunPacket.IsStun(data, length))
                    _dataEndPoint = from;
                else if (StunPacket.IsRequest(data))
                    RememberCheck(StunPacket.TransactionId(data), from);
            }
            _fromGame(data, length);
        }

        private void RememberCheck(string id, IPEndPoint from)
        {
            if (!_openChecks.ContainsKey(id))
                _checkOrder.Enqueue(id);
            _openChecks[id] = from;
            while (_checkOrder.Count > MaxOpenChecks)
                _openChecks.Remove(_checkOrder.Dequeue());
        }

        /// <summary>
        /// An answer goes to the address that asked. Everything else goes to the address the game sends data from, or
        /// to every known address before there is one.
        /// </summary>
        private IPEndPoint[] Targets(byte[] data, int length)
        {
            lock (_gate)
            {
                if (StunPacket.IsStun(data, length) && !StunPacket.IsRequest(data)
                    && _openChecks.TryGetValue(StunPacket.TransactionId(data), out var asked))
                    return new[] { asked };
                return _dataEndPoint != null ? new[] { _dataEndPoint } : _known.ToArray();
            }
        }
    }
}
