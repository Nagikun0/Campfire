using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace Campfire.Online
{
    /// <summary>仅接收服务域名的本机 CONNECT 请求。</summary>
    internal sealed class RelayTunnel
    {
        private const string FailureHeader = "X-Campfire-Connect";
        private static readonly byte[] BadGateway = Encoding.ASCII.GetBytes(
            "HTTP/1.1 502 Bad Gateway\r\n" + FailureHeader + ": failed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
        private readonly TcpListener listener = new TcpListener(IPAddress.Loopback, 0);
        private readonly SemaphoreSlim slots = new SemaphoreSlim(64);
        private readonly string destination;
        private readonly string host;
        public WebProxy Proxy { get; }

        public RelayTunnel(string domain, string host)
        {
            destination = "CONNECT " + domain + ":443 HTTP/1.";
            this.host = host;
            listener.Start(64);
            Proxy = new WebProxy("127.0.0.1", ((IPEndPoint)listener.LocalEndpoint).Port);
            _ = AcceptAsync();
        }

        public void Stop() => listener.Stop();

        internal static bool ConnectFailed(WebException error) =>
            error?.Status == WebExceptionStatus.ProtocolError && error.Response is HttpWebResponse response &&
            response.StatusCode == HttpStatusCode.BadGateway && response.Headers[FailureHeader] == "failed";

        private async Task AcceptAsync()
        {
            try
            {
                while (true)
                {
                    var socket = await listener.AcceptTcpClientAsync().ConfigureAwait(false);
                    if (slots.Wait(0)) _ = ForwardAsync(socket);
                    else socket.Dispose();
                }
            }
            catch (SocketException) { }
            catch (ObjectDisposedException) { }
        }

        private async Task<bool> ReadConnectAsync(TcpClient socket, NetworkStream local)
        {
            using (var timeout = new CancellationTokenSource(5000))
            using (timeout.Token.Register(socket.Close))
            {
                var bytes = new byte[8192];
                int length = 0;
                while (length < bytes.Length)
                {
                    int read = await local.ReadAsync(bytes, length, bytes.Length - length).ConfigureAwait(false);
                    if (read == 0) return false;
                    length += read;
                    string header = Encoding.ASCII.GetString(bytes, 0, length);
                    if (!header.EndsWith("\r\n\r\n", StringComparison.Ordinal)) continue;
                    string line = header.Split('\r')[0];
                    return line.Equals(destination + "1", StringComparison.OrdinalIgnoreCase) ||
                        line.Equals(destination + "0", StringComparison.OrdinalIgnoreCase);
                }
                return false;
            }
        }

        private async Task<bool> ConnectAsync(TcpClient upstream)
        {
            try
            {
                await upstream.ConnectAsync(host, 443).ConfigureAwait(false);
                return true;
            }
            catch (Exception ex) when (ex is SocketException || ex is InvalidOperationException || ex is ArgumentException)
            {
                return false;
            }
        }

        private async Task ForwardAsync(TcpClient socket)
        {
            try
            {
                using (socket)
                using (var upstream = new TcpClient())
                {
                    var local = socket.GetStream();
                    if (!await ReadConnectAsync(socket, local).ConfigureAwait(false)) return;
                    var connect = ConnectAsync(upstream);
                    if (await Task.WhenAny(connect, Task.Delay(5000)).ConfigureAwait(false) != connect ||
                        !await connect.ConfigureAwait(false))
                    {
                        await local.WriteAsync(BadGateway, 0, BadGateway.Length).ConfigureAwait(false);
                        return;
                    }
                    var remote = upstream.GetStream();
                    byte[] ok = Encoding.ASCII.GetBytes("HTTP/1.1 200 Connection Established\r\n\r\n");
                    await local.WriteAsync(ok, 0, ok.Length).ConfigureAwait(false);
                    var send = local.CopyToAsync(remote, 16384);
                    var receive = remote.CopyToAsync(local, 16384);
                    await Task.WhenAny(send, receive).ConfigureAwait(false);
                    upstream.Close();
                    socket.Close();
                    await Task.WhenAll(send, receive).ConfigureAwait(false);
                }
            }
            catch (Exception ex) when (ex is IOException || ex is SocketException || ex is ObjectDisposedException || ex is InvalidOperationException) { }
            finally { slots.Release(); }
        }
    }
}
