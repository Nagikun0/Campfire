using System;
using System.IO;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link.Room;

namespace Campfire.Link.Bedrock
{
    /// <summary>
    /// The connection between a player's and the host's Campfire that carries the world description and the
    /// signaling of a Bedrock room in both directions. Messages use the request framing of the room service.
    /// </summary>
    internal sealed class BedrockLink : IDisposable
    {
        private const string WorldMessage = "world";
        private const string SignalMessage = "signal";
        private const string KeyMessage = "key";
        private const string PingMessage = "ping";

        /// <summary>Largest signaling text accepted, in bytes.</summary>
        private const int MaxSignal = 48 * 1024;

        private static readonly TimeSpan PingInterval = TimeSpan.FromSeconds(10);

        /// <summary>How long the other side may stay silent before the connection counts as lost.</summary>
        private static readonly TimeSpan SilenceLimit = TimeSpan.FromSeconds(40);

        private readonly Stream _stream;
        private readonly Action _close;
        private readonly object _gate = new object();
        private Task _sending = Task.CompletedTask;
        private volatile bool _closed;

        /// <param name="close">Closes the connection behind <paramref name="stream"/>.</param>
        public BedrockLink(Stream stream, Action close)
        {
            _stream = stream;
            _close = close;
        }

        /// <summary>Sends the world description, or an empty one while no world is open.</summary>
        public void SendWorld(byte[] worldData)
        {
            Send(WorldMessage, worldData ?? Array.Empty<byte>());
        }

        /// <summary>Sends the key that names the player in the tunnel.</summary>
        public void SendKey(byte[] key)
        {
            Send(KeyMessage, key);
        }

        /// <summary>Sends signaling text from or to the player's game with the network ID <paramref name="game"/>.</summary>
        public void SendSignal(ulong game, string text)
        {
            byte[] bytes = Encoding.UTF8.GetBytes(text);
            if (bytes.Length > MaxSignal)
                return;
            var body = new byte[8 + bytes.Length];
            for (int i = 0; i < 8; i++)
                body[7 - i] = (byte)(game >> (8 * i));
            Buffer.BlockCopy(bytes, 0, body, 8, bytes.Length);
            Send(SignalMessage, body);
        }

        /// <summary>Reads messages until the connection ends, and closes it.</summary>
        public async Task RunAsync(Action<byte[]> world, Action<ulong, string> signal, Action<byte[]> key, CancellationToken token)
        {
            using (var silence = CancellationTokenSource.CreateLinkedTokenSource(token))
            using (silence.Token.Register(Dispose))
            {
                _ = PingAsync();
                try
                {
                    while (true)
                    {
                        silence.CancelAfter(SilenceLimit);
                        var message = await RoomFraming.ReadRequestAsync(_stream, silence.Token).ConfigureAwait(false);
                        if (message == null)
                            return;
                        if (message.Kind == WorldMessage && message.Body.Length <= BedrockWorld.MaxSize)
                            world(message.Body);
                        else if (message.Kind == SignalMessage && message.Body.Length > 8 && message.Body.Length <= 8 + MaxSignal)
                            signal(ReadId(message.Body), Encoding.UTF8.GetString(message.Body, 8, message.Body.Length - 8));
                        else if (message.Kind == KeyMessage && message.Body.Length == TunnelKey.Size)
                            key(message.Body);
                    }
                }
                catch (Exception ex) when (ex is OperationCanceledException || RoomClient.IsConnectionError(ex))
                {
                }
                finally
                {
                    Dispose();
                }
            }
        }

        public void Dispose()
        {
            _closed = true;
            _close();
        }

        private async Task PingAsync()
        {
            while (!_closed)
            {
                Send(PingMessage, Array.Empty<byte>());
                await Task.Delay(PingInterval).ConfigureAwait(false);
            }
        }

        /// <summary>Queues a message behind the ones still being written.</summary>
        private void Send(string kind, byte[] body)
        {
            lock (_gate)
            {
                if (!_closed)
                    _sending = SendAfterAsync(_sending, kind, body);
            }
        }

        private async Task SendAfterAsync(Task previous, string kind, byte[] body)
        {
            await previous.ConfigureAwait(false);
            if (_closed)
                return;
            try
            {
                await RoomFraming.WriteRequestAsync(_stream, kind, body, CancellationToken.None).ConfigureAwait(false);
            }
            catch (Exception ex) when (RoomClient.IsConnectionError(ex))
            {
                Dispose();
            }
        }

        private static ulong ReadId(byte[] body)
        {
            ulong id = 0;
            for (int i = 0; i < 8; i++)
                id = (id << 8) | body[i];
            return id;
        }
    }
}
