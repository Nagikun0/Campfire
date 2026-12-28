using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.WebSockets;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Online;

namespace Campfire.Link.Lobby
{
    /// <summary>A connection that receives the room list whenever it changes. Belongs to the UI thread.</summary>
    internal sealed class LobbyLive
    {
        private static readonly TimeSpan PingInterval = TimeSpan.FromSeconds(50);
        private static readonly TimeSpan ConnectTimeout = TimeSpan.FromSeconds(20);
        private static readonly Random Jitter = new Random();
        private CancellationTokenSource _run;

        /// <summary>Raised with each list the service sends.</summary>
        public event Action<LobbyList> Received;

        /// <summary>The list received last on the current connection; <c>null</c> without one.</summary>
        public LobbyList Latest { get; private set; }

        public void Start()
        {
            if (_run != null || !LobbyClient.IsAvailable)
                return;
            _run = new CancellationTokenSource();
            _ = RunAsync(_run.Token);
        }

        public void Stop()
        {
            _run?.Cancel();
            _run = null;
            Latest = null;
        }

        private async Task RunAsync(CancellationToken cancellation)
        {
            for (int failures = 0; !cancellation.IsCancellationRequested; failures++)
            {
                try
                {
                    await ConnectAsync(cancellation);
                }
                catch (PlatformNotSupportedException)
                {
                    return;
                }
                catch (Exception ex) when (ex is WebSocketException || ex is OperationCanceledException || ex is IOException
                                           || ex is ObjectDisposedException || ex is InvalidOperationException || ex is WebException)
                {
                }
                if (cancellation.IsCancellationRequested)
                    return;
                if (Latest != null)
                    failures = 0;
                Latest = null;
                try
                {
                    await Task.Delay(TimeSpan.FromSeconds(Math.Min(300, 5 << Math.Min(failures, 6)) * (0.7 + Jitter.NextDouble() * 0.6)), cancellation);
                }
                catch (OperationCanceledException)
                {
                    return;
                }
            }
        }

        private async Task ConnectAsync(CancellationToken cancellation)
        {
            using (var socket = new ClientWebSocket())
            using (var ended = CancellationTokenSource.CreateLinkedTokenSource(cancellation))
            {
                using (var connecting = CancellationTokenSource.CreateLinkedTokenSource(cancellation))
                {
                    connecting.CancelAfter(ConnectTimeout);
                    await Relay.WaitForSelectionAsync(connecting.Token);
                    var route = Relay.Configure(socket);
                    try
                    {
                        await socket.ConnectAsync(new Uri("ws" + OnlineService.BaseUrl.Substring(4) + "/v1/lobby/live"), connecting.Token);
                    }
                    catch (Exception ex)
                    {
                        if (!cancellation.IsCancellationRequested) await Relay.SocketFailedAsync(route, ex);
                        throw;
                    }
                }
                var heard = DateTime.UtcNow;
                _ = PingAsync(socket, () => heard, ended.Token);
                try
                {
                    var buffer = new byte[16384];
                    using (var message = new MemoryStream())
                    {
                        while (true)
                        {
                            var part = await socket.ReceiveAsync(new ArraySegment<byte>(buffer), cancellation);
                            heard = DateTime.UtcNow;
                            if (part.MessageType == WebSocketMessageType.Close)
                                return;
                            message.Write(buffer, 0, part.Count);
                            if (!part.EndOfMessage)
                                continue;
                            string text = Encoding.UTF8.GetString(message.ToArray());
                            message.SetLength(0);
                            if (text != "pong" && !cancellation.IsCancellationRequested && Json.TryParse(text) is Dictionary<string, object> body
                                && body.TryGetValue("event", out var name) && "rooms".Equals(name))
                            {
                                Latest = LobbyClient.Parse(body, Latest);
                                Received?.Invoke(Latest);
                            }
                        }
                    }
                }
                finally
                {
                    ended.Cancel();
                }
            }
        }

        /// <summary>Asks for a sign of life now and then, and drops a connection that gives none.</summary>
        private static async Task PingAsync(ClientWebSocket socket, Func<DateTime> heard, CancellationToken cancellation)
        {
            try
            {
                while (true)
                {
                    await Task.Delay(PingInterval, cancellation);
                    var asked = DateTime.UtcNow;
                    await socket.SendAsync(new ArraySegment<byte>(Encoding.UTF8.GetBytes("ping")), WebSocketMessageType.Text, true, cancellation);
                    await Task.Delay(TimeSpan.FromSeconds(15), cancellation);
                    if (heard() < asked)
                        socket.Abort();
                }
            }
            catch (Exception ex) when (ex is OperationCanceledException || ex is WebSocketException || ex is ObjectDisposedException
                                       || ex is InvalidOperationException || ex is IOException)
            {
            }
        }
    }
}
