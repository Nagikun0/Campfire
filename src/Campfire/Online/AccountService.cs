using System;
using System.Collections.Generic;
using System.IO;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Threading.Tasks;
using Campfire.Link;

namespace Campfire.Online
{
    internal sealed class LoginDevice
    {
        public string Id { get; }
        public string Platform { get; }
        public DateTime SignedInAt { get; }
        public bool Current { get; }
        public string Model { get; }
        public string SystemName { get; }
        public string Version { get; }
        public string Place { get; }

        public LoginDevice(Dictionary<string, object> row)
        {
            Id = (string)row["id"];
            Platform = (string)row["platform"];
            SignedInAt = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["createdAt"])).LocalDateTime;
            Current = (bool)row["current"];
            Model = row.TryGetValue("model", out var model) ? model as string : null;
            SystemName = row.TryGetValue("os", out var os) ? os as string : null;
            Version = row.TryGetValue("app", out var app) ? app as string : null;
            Place = row.TryGetValue("place", out var place) ? place as string : null;
            if (string.IsNullOrEmpty(Id)) throw new FormatException();
        }
    }

    /// <summary>A password reset requested on a signed-in device.</summary>
    internal sealed class DeviceReset
    {
        private const int OpenDays = 7;

        public DateTime ReadyAt { get; }
        public DateTime ClosesAt => ReadyAt.AddDays(OpenDays);
        public bool Ready { get; }
        public bool Current { get; }

        public DeviceReset(Dictionary<string, object> row)
        {
            ReadyAt = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["readyAt"])).LocalDateTime;
            Ready = (bool)row["ready"];
            Current = (bool)row["current"];
        }
    }

    internal sealed class AccountService
    {
        private static readonly HttpClient Client = new HttpClient(new Relay.Handler(new HttpClientHandler
        {
            AllowAutoRedirect = false,
            UseCookies = false
        })) { Timeout = TimeSpan.FromSeconds(20) };

        private static string FilePath => Path.Combine(AppSettings.DataDirectory, "account.bin");
        private static byte[] Scope => Encoding.UTF8.GetBytes(OnlineService.BaseUrl);
        private string _token;
        public bool HasSession => _token != null;

        private const string NicknameKey = "account.nickname";

        /// <summary>The nickname of the signed-in account, kept on this computer; <c>null</c> when nobody is signed in.</summary>
        internal static string SavedNickname
        {
            get => OnlineService.IsAvailable && File.Exists(FilePath) ? AppSettings.Get(NicknameKey) : null;
            set
            {
                if (AppSettings.Get(NicknameKey) != value)
                    AppSettings.Set(NicknameKey, value);
            }
        }

        public string UserId { get; private set; }
        public string Handle { get; private set; }
        public string Nickname { get; private set; }
        public string Avatar { get; private set; }
        public bool RegionChanged { get; private set; }
        /// <summary>The linked email with most of its name hidden; empty when none is linked.</summary>
        public string Email { get; private set; }
        public DeviceReset Reset { get; private set; }
        /// <summary>When the account will be deleted; null when no deletion is requested.</summary>
        public DateTime? DeletionAt { get; private set; }
        /// <summary>Site key of the human verification, set by the "captcha" action.</summary>
        public string SiteKey { get; private set; }
        public DateTime? CreatedAt { get; private set; }
        public IReadOnlyList<LoginDevice> Devices { get; private set; } = Array.Empty<LoginDevice>();

        private static string Model()
        {
            try
            {
                return Microsoft.Win32.Registry.GetValue(@"HKEY_LOCAL_MACHINE\HARDWARE\DESCRIPTION\System\BIOS", "SystemProductName", "") as string ?? "";
            }
            catch (Exception) { return ""; }
        }

        /// <summary>The user signed in or out, or the session was replaced.</summary>
        internal static event Action SessionChanged;

        /// <summary>The id of the user who signed in since the start; <c>null</c> for a session from before.</summary>
        internal static string SessionUser { get; private set; }

        /// <summary>The saved session, or <c>null</c> when nobody is signed in.</summary>
        internal static string ReadToken()
        {
            try
            {
                return File.Exists(FilePath)
                    ? Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(FilePath), Scope, DataProtectionScope.CurrentUser))
                    : null;
            }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException || ex is CryptographicException) { return null; }
        }

        internal static Task<HttpResponseMessage> SendListingAsync(HttpRequestMessage request, System.Threading.CancellationToken cancellation)
        {
            if (request.RequestUri.AbsoluteUri != OnlineService.BaseUrl + "/v1/lobby/rooms" || request.RequestUri.Scheme != "https")
                throw new InvalidOperationException();
            string token = ReadToken();
            if (token != null) request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
            return Client.SendAsync(request, cancellation);
        }

        private static string LanguageTag()
        {
            switch (Localization.Text.Language)
            {
                case Localization.AppLanguage.English: return "en";
                case Localization.AppLanguage.Cantonese: return "yue";
                case Localization.AppLanguage.TraditionalChinese: return "zh-Hant";
                default: return "zh-Hans";
            }
        }

        private void Clear()
        {
            SessionUser = _token = UserId = Handle = Nickname = Avatar = Email = null;
            SavedNickname = null;
            CreatedAt = null;
            Reset = null;
            DeletionAt = null;
            Devices = Array.Empty<LoginDevice>();
            if (!File.Exists(FilePath)) return;
            File.Delete(FilePath);
            SessionChanged?.Invoke();
        }

        private void SaveSession(string token, string user)
        {
            if (string.IsNullOrEmpty(token)) throw new FormatException();
            var data = ProtectedData.Protect(Encoding.UTF8.GetBytes(token), Scope, DataProtectionScope.CurrentUser);
            Directory.CreateDirectory(AppSettings.DataDirectory);
            string path = FilePath;
            string temporary = path + "." + Guid.NewGuid().ToString("N") + ".tmp";
            try
            {
                File.WriteAllBytes(temporary, data);
                if (File.Exists(path)) File.Replace(temporary, path, null);
                else File.Move(temporary, path);
                _token = token;
                SessionUser = user;
                SessionChanged?.Invoke();
            }
            finally
            {
                if (File.Exists(temporary)) File.Delete(temporary);
            }
        }

        public async Task<string> RequestAsync(string action, Dictionary<string, object> fields = null)
        {
            RegionChanged = false;
            if (action == "captcha" && !string.IsNullOrEmpty(OnlineService.SiteKey))
            {
                SiteKey = OnlineService.SiteKey;
                return null;
            }
            if (!OnlineService.IsAvailable) return "unavailable";
            try
            {
                if (action == "me" && !HasSession)
                {
                    if (!File.Exists(FilePath)) return null;
                    try
                    {
                        var data = ProtectedData.Unprotect(File.ReadAllBytes(FilePath), Scope, DataProtectionScope.CurrentUser);
                        _token = Encoding.UTF8.GetString(data);
                    }
                    catch (CryptographicException)
                    {
                        Clear();
                        return "expired";
                    }
                }
                string result;
                try
                {
                    result = await PostAsync(action, fields ?? new Dictionary<string, object>());
                }
                catch (Exception e) when (e is HttpRequestException || e is TaskCanceledException)
                {
                    result = "network";
                }
                if (action == "logout" || (action == "logout_all" && result == null) || result == "expired" || (result == "banned" && HasSession))
                {
                    Clear();
                    if (action == "logout" && result != null && result != "expired") return "local";
                }
                return result;
            }
            catch (Exception e) when (e is IOException || e is UnauthorizedAccessException || e is CryptographicException)
            {
                return "storage";
            }
            catch (Exception) { return "unavailable"; }
        }

        private async Task<string> PostAsync(string action, Dictionary<string, object> fields)
        {
            using (var request = new HttpRequestMessage(HttpMethod.Post, OnlineService.BaseUrl + "/v1/account/" + action))
            {
                request.Headers.Add("X-Campfire-Platform", "windows");
                request.Headers.Add("X-Campfire-Install", LinkSettings.LobbyId);
                fields["lang"] = LanguageTag();
                if (action == "register" || action == "login" || action == "reset" || action == "password" || action == "device_reset_finish")
                {
                    fields["app"] = OnlineService.CurrentVersion.ToString(3);
                    fields["os"] = "Windows " + Environment.OSVersion.Version.ToString(3);
                    fields["model"] = Model();
                }
                if (HasSession) request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", _token);
                request.Content = new StringContent(Json.Serialize(fields), Encoding.UTF8, "application/json");
                using (var response = await Client.SendAsync(request))
                {
                    var json = Json.TryParse(await response.Content.ReadAsStringAsync()) as Dictionary<string, object>;
                    if (json == null) return "unavailable";
                    if (!response.IsSuccessStatusCode)
                        return json.TryGetValue("error", out var error) && error is string key ? key : "unavailable";
                    if (action == "captcha")
                    {
                        SiteKey = json.TryGetValue("siteKey", out var site) ? site as string : null;
                        return string.IsNullOrEmpty(SiteKey) ? "unavailable" : null;
                    }
                    if (action == "logout" || action == "logout_all" || action == "reset_code")
                        return json.TryGetValue("ok", out var ok) && true.Equals(ok) ? null : "unavailable";
                    var user = (Dictionary<string, object>)json["user"];
                    var id = (string)user["id"];
                    var handle = (string)user["handle"];
                    var nickname = (string)user["nickname"];
                    var avatar = (string)user["avatar"];
                    DateTime? createdAt = null;
                    if (user.TryGetValue("createdAt", out var timestamp) && timestamp is double seconds && seconds > 0)
                        createdAt = DateTimeOffset.FromUnixTimeSeconds((long)seconds).LocalDateTime;
                    var devices = Array.Empty<LoginDevice>();
                    if (action == "sessions" || action == "revoke")
                    {
                        devices = Array.ConvertAll((object[])json["sessions"], row => new LoginDevice((Dictionary<string, object>)row));
                        if (Array.FindAll(devices, device => device.Current).Length != 1) return "unavailable";
                    }
                    bool renewed = action == "password" || action == "device_reset_finish";
                    if (renewed || !HasSession)
                    {
                        try { SaveSession((string)json["token"], id); }
                        catch
                        {
                            if (renewed) Clear();
                            throw;
                        }
                    }
                    RegionChanged = json.TryGetValue("regionChanged", out var changed) && true.Equals(changed);
                    UserId = id;
                    Handle = handle;
                    SavedNickname = Nickname = nickname;
                    Avatar = avatar;
                    CreatedAt = createdAt;
                    Email = user.TryGetValue("email", out var email) ? email as string : null;
                    Reset = json.TryGetValue("reset", out var reset) && reset is Dictionary<string, object> pending ? new DeviceReset(pending) : null;
                    DeletionAt = json.TryGetValue("deletion", out var deletion) && deletion is Dictionary<string, object> removal
                        ? DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(removal["dueAt"])).LocalDateTime
                        : (DateTime?)null;
                    Devices = devices;
                    return null;
                }
            }
        }
    }
}
