using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// One member of the LAN discovery network with its own network ID. Sends and receives world descriptions and
    /// signaling text, and repeats signaling until the other side confirms it.
    /// </summary>
    internal sealed class DiscoverySocket : IDisposable
    {
        private static readonly int[] RepeatDelays = { 100, 200, 400, 500, 500, 500, 500 };
        private static readonly TimeSpan SeenLifetime = TimeSpan.FromSeconds(15);

        private readonly Socket _socket;
        private readonly ulong _nonce = BedrockUdp.RandomId();
        private readonly ConcurrentDictionary<ulong, byte> _pending = new ConcurrentDictionary<ulong, byte>();
        private readonly Dictionary<(ulong, ulong, ulong), DateTime> _seen = new Dictionary<(ulong, ulong, ulong), DateTime>();
        private long _sequence;
        private volatile bool _closed;

        public DiscoverySocket(IPAddress address)
        {
            _socket = BedrockUdp.Open(address);
        }

        public ulong NetworkId { get; } = BedrockUdp.RandomId();

        /// <summary>Raised on a worker thread when a game answered a request with its world.</summary>
        public event Action<DiscoveryPacket, IPEndPoint> WorldReceived;

        /// <summary>Raised on a worker thread, once per message, when signaling text for this network ID arrived.</summary>
        public event Action<DiscoveryPacket, IPEndPoint> TextReceived;

        public void Start(string name)
        {
            BedrockUdp.ReceiveLoop(_socket, name, () => _closed, Handle);
        }

        public void SendRequest(IPEndPoint target)
        {
            BedrockUdp.Send(_socket, DiscoveryPacket.Request(NetworkId), target);
        }

        public void SendWorld(byte[] worldData, IPEndPoint target)
        {
            BedrockUdp.Send(_socket, DiscoveryPacket.Response(NetworkId, worldData), target);
        }

        /// <summary>Sends signaling text; <paramref name="version"/> is the discovery version of the recipient.</summary>
        public void SendText(ulong recipient, ulong version, string text, IPEndPoint target)
        {
            if (version == 0)
            {
                BedrockUdp.Send(_socket, DiscoveryPacket.Message(NetworkId, recipient, text), target);
                return;
            }
            ulong sequence = (ulong)Interlocked.Increment(ref _sequence);
            byte[] data = DiscoveryPacket.Reliable(NetworkId, recipient, _nonce, sequence, text);
            _pending[sequence] = 0;
            BedrockUdp.Send(_socket, data, target);
            _ = RepeatAsync(sequence, data, target, text);
        }

        public void Dispose()
        {
            _closed = true;
            _socket.Close();
        }

        private async Task RepeatAsync(ulong sequence, byte[] data, IPEndPoint target, string text)
        {
            foreach (int delay in RepeatDelays)
            {
                await Task.Delay(delay).ConfigureAwait(false);
                if (_closed || !_pending.ContainsKey(sequence))
                    return;
                BedrockUdp.Send(_socket, data, target);
            }
            await Task.Delay(500).ConfigureAwait(false);
            if (!_closed && _pending.TryRemove(sequence, out _))
                LinkLog.Warn("The Bedrock game did not confirm: " + BedrockSignal.Describe(text));
        }

        private void Handle(byte[] data, int length, IPEndPoint from)
        {
            var packet = DiscoveryPacket.Parse(data, length);
            if (packet == null || packet.Sender == NetworkId)
                return;
            switch (packet.Type)
            {
                case DiscoveryType.Response:
                    WorldReceived?.Invoke(packet, from);
                    break;
                case DiscoveryType.Message when packet.Recipient == NetworkId:
                    Deliver(packet, from);
                    break;
                case DiscoveryType.Reliable when packet.Recipient == NetworkId:
                    BedrockUdp.Send(_socket, DiscoveryPacket.Acknowledgement(NetworkId, packet), from);
                    if (IsFirst(packet))
                        Deliver(packet, from);
                    break;
                case DiscoveryType.Acknowledgement when packet.Recipient == NetworkId && packet.Nonce == _nonce:
                    _pending.TryRemove(packet.Sequence, out _);
                    break;
            }
        }

        private void Deliver(DiscoveryPacket packet, IPEndPoint from)
        {
            if (packet.Text.Length > 0 && packet.Text != "Ping")
                TextReceived?.Invoke(packet, from);
        }

        /// <summary>False when the same reliable packet arrived before.</summary>
        private bool IsFirst(DiscoveryPacket packet)
        {
            var now = DateTime.UtcNow;
            foreach (var old in _seen.Where(s => now - s.Value > SeenLifetime).Select(s => s.Key).ToList())
                _seen.Remove(old);
            var key = (packet.Sender, packet.Nonce, packet.Sequence);
            if (_seen.ContainsKey(key))
                return false;
            _seen[key] = now;
            return true;
        }
    }
}
