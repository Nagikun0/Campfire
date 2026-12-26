using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Security;
using System.Net.Sockets;
using System.Net.NetworkInformation;
using System.Net.WebSockets;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link;

namespace Campfire.Online
{
    internal static class Relay
    {
        private const string Header = "x-campfire-relay";
        private static readonly object Gate = new object();
        private static readonly SemaphoreSlim Updating = new SemaphoreSlim(1);
        private static readonly HttpClient Direct = new HttpClient(new HttpClientHandler
            { AllowAutoRedirect = false, UseCookies = false }) { Timeout = TimeSpan.FromSeconds(8) };
        private static readonly Uri Origin = OnlineService.IsAvailable ? new Uri(OnlineService.BaseUrl) : null;
        private static readonly Timer Timer = new Timer(_ => Tick(), null, Timeout.Infinite, Timeout.Infinite);
        private static readonly Timer NetworkTimer = new Timer(_ => CheckNetwork(), null, Timeout.Infinite, Timeout.Infinite);
        private static string networkId;
        private static Route probing;
        private static DateTime retry, refresh, measured, nextFailureProbe;
        private static int version;
        private static bool selected;
        private static int mode;
        private static Route saved;
        private static volatile Route active;
        private static volatile Task selection = Task.CompletedTask;

        internal sealed class Route
        {
            public string Host, Ticket, Data;
            public DateTime Expires;
            public RelayTunnel Tunnel;
            public HttpMessageInvoker Client;
        }

        public static int Mode
        {
            get => mode;
            set
            {
                AppSettings.Set("online.route", value.ToString());
                mode = value;
                Reset();
            }
        }

        public static void Start()
        {
            if (Origin == null || Origin.Scheme != "https" || Origin.Port != 443) return;
            int.TryParse(AppSettings.Get("online.route"), out mode);
            networkId = PublicData.Network();
            NetworkChange.NetworkAddressChanged += (s, e) => NetworkTimer.Change(1000, Timeout.Infinite);
            Reset();
            Timer.Change(30000, 30000);
        }

        private static void CheckNetwork()
        {
            string current = PublicData.Network();
            lock (Gate)
            {
                if (current.Length == 0 || current == networkId) return;
                networkId = current;
                Reset(true);
            }
        }

        private static void Reset(bool invalidate = false)
        {
            lock (Gate)
            {
                version++;
                if (invalidate) PublicData.Forget("relay");
                active = null;
                retry = refresh = measured = nextFailureProbe = DateTime.MinValue;
                selection = Task.Run(UpdateAsync);
            }
        }

        private static void Tick() => Task.Run(UpdateAsync);

        public static async Task WaitForSelectionAsync(CancellationToken cancellation)
        {
            var current = selection;
            if (!current.IsCompleted)
                await Task.WhenAny(current, Task.Delay(3000, cancellation)).ConfigureAwait(false);
            cancellation.ThrowIfCancellationRequested();
        }

        /// <summary>从直连服务签发的票据中读取选路地区。</summary>
        internal static bool Eligible(int preference, string ticket)
        {
            if (string.IsNullOrWhiteSpace(ticket) || ticket.Length > 2048) return false;
            if (preference == 1) return true;
            if (preference != 0) return false;
            int separator = ticket.IndexOf('.');
            if (separator <= 0 || separator == ticket.Length - 1) return false;
            try
            {
                string data = ticket.Substring(0, separator).Replace('-', '+').Replace('_', '/');
                var bytes = Convert.FromBase64String(data.PadRight((data.Length + 3) / 4 * 4, '='));
                var value = Json.TryParse(Encoding.UTF8.GetString(bytes)) as Dictionary<string, object>;
                return value != null && value.TryGetValue("country", out var country) && Equals(country, "CN");
            }
            catch (FormatException) { return false; }
        }

        internal static bool PreferRelay(long direct, long hk) => hk != long.MaxValue &&
            (direct == long.MaxValue || !(direct + 30 < hk && direct * 10 < hk * 8));

        private static bool Proxied()
        {
            try { return WebRequest.DefaultWebProxy?.IsBypassed(Origin) == false; }
            catch { return true; }
        }

        private static async Task UpdateAsync()
        {
            await Updating.WaitAsync().ConfigureAwait(false);
            try
            {
                int generation;
                DateTime now = DateTime.UtcNow;
                bool renew, test;
                lock (Gate)
                {
                    if (mode == 2)
                    {
                        saved?.Tunnel.Stop();
                        saved?.Client.Dispose();
                        saved = null;
                        return;
                    }
                    if (now < retry || Origin == null || Origin.Scheme != "https" || Origin.Port != 443) return;
                    generation = version;
                    renew = now >= refresh;
                    test = mode == 0 && now - measured >= TimeSpan.FromHours(1);
                }
                if (Proxied() || (!renew && !test && (mode != 1 || active != null))) return;
                Route route = saved;
                if (renew)
                {
                    string network = PublicData.Network();
                    string stored = PublicData.Read("relay", out var expires);
                    bool cached = network.Length > 0 && stored != null && stored.StartsWith(network + "\n", StringComparison.Ordinal);
                    string data = cached ? stored.Substring(network.Length + 1) :
                        await Direct.GetStringAsync(new Uri(Origin, "/v1/relay")).ConfigureAwait(false);
                    var json = Json.Parse(data) as Dictionary<string, object>;
                    lock (Gate) { if (generation != version) return; }
                    string ticket = json != null && json.TryGetValue("ticket", out var field) ? field as string : null;
                    if (json == null || !json.TryGetValue("enabled", out var enabled) || !(enabled is bool)) throw new FormatException();
                    int ttl = Equals(enabled, true) ? Math.Min(21600, Convert.ToInt32(json["expiresIn"])) : 21600;
                    string host = Equals(enabled, true) ? (string)json["host"] : null;
                    if (ttl < 60 || (Equals(enabled, true) && (Convert.ToInt32(json["port"]) != 443 ||
                        Uri.CheckHostName(host) == UriHostNameType.Unknown || string.IsNullOrEmpty(ticket)))) throw new FormatException();
                    if (!cached)
                    {
                        expires = now.AddSeconds(ttl);
                        lock (Gate)
                        {
                            if (generation != version) return;
                            PublicData.Save("relay", network + "\n" + data, expires);
                        }
                    }
                    if (!Equals(enabled, true) || !Eligible(mode, ticket))
                    {
                        lock (Gate)
                        {
                            if (generation != version) return;
                            active = saved = null;
                            selected = false;
                            measured = now;
                            refresh = expires;
                        }
                        route?.Tunnel.Stop();
                        route?.Client.Dispose();
                        return;
                    }
                    var tunnel = route?.Host == host ? route.Tunnel : new RelayTunnel(Origin.IdnHost, host);
                    var client = route?.Tunnel == tunnel ? route.Client : new HttpMessageInvoker(new HttpClientHandler
                        { Proxy = tunnel.Proxy, AllowAutoRedirect = false, UseCookies = false });
                    test |= mode == 0 && route?.Host != host;
                    route = new Route { Host = host, Ticket = ticket, Data = json.TryGetValue("data", out var domain) ? domain as string : null, Expires = expires, Tunnel = tunnel, Client = client };
                    if (saved != null && saved.Tunnel != tunnel)
                    {
                        saved.Tunnel.Stop();
                        saved.Client.Dispose();
                    }
                    saved = route;
                }
                if (route == null) return;
                bool use = selected;
                if (test)
                {
                    var direct = Latency(null);
                    var hk = Latency(route);
                    await Task.WhenAll(direct, hk).ConfigureAwait(false);
                    use = PreferRelay(direct.Result, hk.Result);
                }
                lock (Gate)
                {
                    if (generation != version) return;
                    if (renew) refresh = route.Expires;
                    if (test) measured = now;
                    selected = use;
                    active = mode == 1 || use ? route : null;
                }
            }
            catch { lock (Gate) retry = DateTime.UtcNow.AddMinutes(5); }
            finally { Updating.Release(); }
        }

        private static async Task<long> Latency(Route route)
        {
            try
            {
                using (var socket = new TcpClient())
                using (var timeout = new CancellationTokenSource(4000))
                using (timeout.Token.Register(socket.Close))
                {
                    var watch = Stopwatch.StartNew();
                    await socket.ConnectAsync(route?.Host ?? Origin.IdnHost, 443).ConfigureAwait(false);
                    using (var tls = new SslStream(socket.GetStream()))
                        await tls.AuthenticateAsClientAsync(Origin.IdnHost).ConfigureAwait(false);
                    return watch.ElapsedMilliseconds;
                }
            }
            catch { return long.MaxValue; }
        }

        private static Route Current()
        {
            var route = active;
            return route != null && route.Expires > DateTime.UtcNow && !Proxied() ? route : null;
        }

        public static Route Configure(ClientWebSocket socket)
        {
            var route = Current();
            if (route != null)
            {
                socket.Options.Proxy = route.Tunnel.Proxy;
                socket.Options.SetRequestHeader(Header, route.Ticket);
            }
            else if (Proxied()) socket.Options.Proxy = WebRequest.DefaultWebProxy;
            return route;
        }

        private static WebException WebError(Exception error)
        {
            for (; error != null; error = error.InnerException)
                if (error is WebException web) return web;
            return null;
        }

        private static void RefreshTicket(Route route)
        {
            lock (Gate)
                if (route != null && route == active) Reset(true);
        }

        internal static async Task SocketFailedAsync(Route route, Exception error)
        {
            var web = WebError(error);
            if (web?.Response is HttpWebResponse response)
            {
                using (response)
                {
                    if (response.StatusCode == HttpStatusCode.Forbidden && route != null)
                    {
                        try
                        {
                            using (var reader = new StreamReader(response.GetResponseStream()))
                            {
                                var buffer = new char[128];
                                int count = await reader.ReadBlockAsync(buffer, 0, buffer.Length).ConfigureAwait(false);
                                if (new string(buffer, 0, count) == "{\"error\":\"relay\"}") RefreshTicket(route);
                            }
                        }
                        catch (Exception ex) when (ex is IOException || ex is WebException || ex is ObjectDisposedException) { }
                    }
                    if ((int)response.StatusCode >= 400 && (int)response.StatusCode < 500) return;
                }
            }
            Failed(route);
        }

        private static async Task CheckCancelledAsync(Route route)
        {
            lock (Gate)
            {
                if (route == null || route != active || route == probing) return;
                probing = route;
            }
            long latency = await Latency(route).ConfigureAwait(false);
            lock (Gate)
            {
                if (probing == route) probing = null;
                if (active == route && latency == long.MaxValue) Failed(route);
            }
        }

        private static void Failed(Route route)
        {
            lock (Gate)
            {
                if (mode == 2 || DateTime.UtcNow < retry || route?.Tunnel != active?.Tunnel) return;
                if (route == null)
                {
                    if (DateTime.UtcNow < nextFailureProbe) return;
                    nextFailureProbe = DateTime.UtcNow.AddMinutes(5);
                }
                version++;
                active = null;
                measured = DateTime.MinValue;
                if (route != null)
                {
                    retry = DateTime.UtcNow.AddMinutes(5);
                    return;
                }
            }
            Tick();
        }

        internal sealed class Handler : DelegatingHandler
        {
            public Handler(HttpMessageHandler direct) : base(direct) { }

            protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellation)
            {
                var url = request.RequestUri;
                if (Origin == null || url.Scheme != "https" || url.IdnHost != Origin.IdnHost || url.Port != 443 ||
                    !url.AbsolutePath.StartsWith("/v1/", StringComparison.Ordinal) || url.AbsolutePath == "/v1/relay" ||
                    url.AbsolutePath.StartsWith("/v1/download/", StringComparison.Ordinal))
                    return await base.SendAsync(request, cancellation).ConfigureAwait(false);

                string path = url.PathAndQuery;
                if ((request.Method == HttpMethod.Post && path == "/v1/lobby/rooms") ||
                    (request.Method == HttpMethod.Delete && path.StartsWith("/v1/lobby/rooms/", StringComparison.Ordinal)))
                    PublicData.Save("lobby", "direct", DateTime.UtcNow.AddSeconds(30));
                bool publicGet = request.Method == HttpMethod.Get && PublicData.Public(path);
                if (publicGet) await WaitForSelectionAsync(cancellation).ConfigureAwait(false);
                var route = Current();
                if (publicGet && route?.Data != null && (path != "/v1/lobby" || PublicData.Read("lobby", out _) == null))
                {
                    var result = await PublicData.Fetch(route.Data, path, cancellation).ConfigureAwait(false);
                    if (result != null) return result;
                }
                try
                {
                    if (route == null) return await base.SendAsync(request, cancellation).ConfigureAwait(false);
                    request.Headers.Add(Header, route.Ticket);
                    var response = await route.Client.SendAsync(request, cancellation).ConfigureAwait(false);
                    if (response.StatusCode != HttpStatusCode.Forbidden ||
                        await response.Content.ReadAsStringAsync().ConfigureAwait(false) != "{\"error\":\"relay\"}") return response;
                    response.Dispose();
                    RefreshTicket(route);
                }
                catch (Exception ex) when (ex is HttpRequestException || ex is OperationCanceledException)
                {
                    var web = WebError(ex);
                    var status = web?.Status;
                    if (ex is OperationCanceledException || cancellation.IsCancellationRequested || status == WebExceptionStatus.RequestCanceled)
                    {
                        _ = CheckCancelledAsync(route);
                        throw;
                    }
                    Failed(route);
                    bool connectFailed = RelayTunnel.ConnectFailed(web);
                    web?.Response?.Dispose();
                    bool beforeSend = status == WebExceptionStatus.NameResolutionFailure ||
                        status == WebExceptionStatus.ProxyNameResolutionFailure || status == WebExceptionStatus.ConnectFailure || connectFailed;
                    if (route == null || (request.Method != HttpMethod.Get && !beforeSend) || cancellation.IsCancellationRequested) throw;
                }
                finally { request.Headers.Remove(Header); }
                return await base.SendAsync(request, cancellation).ConfigureAwait(false);
            }
        }
    }
}
