using System;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link;

namespace Campfire.Online
{
    internal static class PublicData
    {
        private static readonly string Key = Assembly.GetExecutingAssembly().GetCustomAttributes<AssemblyMetadataAttribute>()
            .FirstOrDefault(a => a.Key == "DataPublicKey")?.Value?.Trim();
        private static readonly HttpClient Client = new HttpClient(new HttpClientHandler
            { AllowAutoRedirect = false, UseCookies = false }) { Timeout = TimeSpan.FromSeconds(3), MaxResponseContentBufferSize = 4194304 };
        private static long retry;
        private static string Hash(string text)
        {
            using (var sha = SHA256.Create())
                return BitConverter.ToString(sha.ComputeHash(Encoding.UTF8.GetBytes(text))).Replace("-", "");
        }

        /// <summary>由带有网关的网络接口得出的网络标识；没有这类接口时为空。</summary>
        internal static string Network()
        {
            try
            {
                var parts = NetworkInterface.GetAllNetworkInterfaces()
                    .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                    .Select(n => new { n.Id, Properties = n.GetIPProperties() })
                    .Where(n => n.Properties.GatewayAddresses.Count > 0)
                    .SelectMany(n => n.Properties.UnicastAddresses.Where(u => u.Address.AddressFamily == AddressFamily.InterNetwork)
                        .Select(u => n.Id + u.Address)
                        .Concat(n.Properties.GatewayAddresses.Select(g => n.Id + g.Address)))
                    .Distinct().OrderBy(x => x, StringComparer.Ordinal).ToArray();
                return parts.Length == 0 ? "" : Hash(string.Join(",", parts));
            }
            catch { return ""; }
        }

        private static string FileName(string key) => Path.Combine(AppSettings.DataDirectory, "Cache",
            Hash(OnlineService.BaseUrl + "\n" + key) + ".bin");

        internal static void Save(string key, string value, DateTime expires)
        {
            try
            {
                var path = FileName(key);
                Directory.CreateDirectory(Path.GetDirectoryName(path));
                var bytes = Encoding.UTF8.GetBytes(expires.Ticks + "\n" + value);
                File.WriteAllBytes(path, ProtectedData.Protect(bytes, null, DataProtectionScope.CurrentUser));
            }
            catch { }
        }

        internal static string Read(string key, out DateTime expires)
        {
            expires = DateTime.MinValue;
            try
            {
                var path = FileName(key);
                if (!File.Exists(path)) return null;
                var value = Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(path), null, DataProtectionScope.CurrentUser));
                int end = value.IndexOf('\n');
                expires = new DateTime(long.Parse(value.Substring(0, end)), DateTimeKind.Utc);
                return expires > DateTime.UtcNow ? value.Substring(end + 1) : null;
            }
            catch { return null; }
        }

        internal static void Forget(string key)
        {
            try { File.Delete(FileName(key)); } catch { }
        }

        internal static bool Public(string path) => path == "/v1/manifest?platform=windows" || path == "/v1/nodes" ||
            path == "/v1/lobby" || path == "/v1/maps/categories";

        internal static bool Verify(string key, string header, string path, byte[] body)
        {
            try
            {
                var parts = header.Split('.');
                if (parts.Length != 2 || parts[0].Length != 10 || !long.TryParse(parts[0], out long time)) return false;
                long age = DateTimeOffset.UtcNow.ToUnixTimeSeconds() - time;
                if (age < -30 || age >= 3600) return false;
                var bytes = Convert.FromBase64String(key);
                var signature = Convert.FromBase64String(parts[1]);
                if (bytes.Length != 65 || bytes[0] != 4 || signature.Length != 64) return false;
                var parameters = new ECParameters
                {
                    Curve = ECCurve.NamedCurves.nistP256,
                    Q = new ECPoint { X = bytes.Skip(1).Take(32).ToArray(), Y = bytes.Skip(33).ToArray() },
                };
                byte[] prefix = Encoding.UTF8.GetBytes(parts[0] + "\n" + path + "\n");
                var data = new byte[prefix.Length + body.Length];
                prefix.CopyTo(data, 0);
                body.CopyTo(data, prefix.Length);
                using (var ecdsa = ECDsa.Create(parameters))
                    return ecdsa.VerifyData(data, signature, HashAlgorithmName.SHA256);
            }
            catch { return false; }
        }

        internal static async Task<HttpResponseMessage> Fetch(string host, string path, CancellationToken cancellation)
        {
            if (string.IsNullOrEmpty(Key) || !Public(path) || Uri.CheckHostName(host) != UriHostNameType.Dns ||
                DateTime.UtcNow.Ticks < Interlocked.Read(ref retry)) return null;
            try
            {
                using (var reply = await Client.GetAsync("https://" + host + path, cancellation).ConfigureAwait(false))
                {
                    if ((int)reply.StatusCode == 200 && reply.Headers.TryGetValues("x-campfire-signature", out var headers))
                    {
                        var body = await reply.Content.ReadAsByteArrayAsync().ConfigureAwait(false);
                        if (Verify(Key, headers.Single(), path, body))
                            return new HttpResponseMessage { Content = new ByteArrayContent(body) };
                    }
                }
            }
            catch { cancellation.ThrowIfCancellationRequested(); }
            Interlocked.Exchange(ref retry, DateTime.UtcNow.AddMinutes(5).Ticks);
            return null;
        }
    }
}
