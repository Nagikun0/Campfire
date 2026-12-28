using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link;

namespace Campfire.Online
{
    /// <summary>A post that is not published yet.</summary>
    internal sealed class ForumDraft
    {
        public string Id { get; set; } = Guid.NewGuid().ToString("N");
        /// <summary>When it was changed last.</summary>
        public DateTime Time { get; set; }
        public string Board { get; set; } = "";
        public string Title { get; set; } = "";
        public string Body { get; set; } = "";
        /// <summary>Format of the text.</summary>
        public string Style { get; set; } = "";
        /// <summary>Id of the attached group, or empty.</summary>
        public string Group { get; set; } = "";

        public string[] Photos { get; set; } = Array.Empty<string>();
        public bool IsEmpty => Photos.Length == 0 && string.IsNullOrWhiteSpace(Title) && string.IsNullOrWhiteSpace(Body);

        /// <summary>The key for publishing <paramref name="content"/> from this draft; the same content always has the same key.</summary>
        public string KeyFor(string content) => ForumDrafts.Hash(Id + "/" + content);
    }

    /// <summary>
    /// The drafts of the current account. They are kept only on this computer, encrypted with a key of the Windows user, and
    /// stay after signing out. Files are read and written in order in the background.
    /// </summary>
    internal static class ForumDrafts
    {
        public const string FolderName = "drafts";
        private const string Suffix = ".draft";

        private static readonly object Gate = new object();
        private static Task _work = Task.CompletedTask;
        private static string _user;

        private static byte[] Scope => Encoding.UTF8.GetBytes("drafts|" + OnlineService.BaseUrl);

        /// <summary>All drafts, the one changed last first; <c>null</c> while signed out or loading.</summary>
        public static IReadOnlyList<ForumDraft> All { get; private set; }

        /// <summary>Raised when <see cref="All"/> changes.</summary>
        public static event Action Changed;

        /// <summary>Loads the drafts of an account; <c>null</c> after signing out.</summary>
        public static async void Use(string user)
        {
            if (user == _user)
                return;
            _user = user;
            Show(null);
            if (user == null)
                return;
            string folder = FolderOf(user);
            var saved = await Run(() => Read(folder));
            if (user != _user)
                return;
            var known = All ?? new ForumDraft[0];
            Show(known.Concat(saved.Where(draft => known.All(k => k.Id != draft.Id))));
        }

        /// <summary>Adds or replaces a draft; returns whether it was written.</summary>
        public static Task<bool> Save(ForumDraft draft)
        {
            if (_user == null)
                return Task.FromResult(false);
            string folder = FolderOf(_user);
            Show(Without(draft.Id).Concat(new[] { draft }));
            return Run(() => Write(folder, draft));
        }

        public static void Delete(string id)
        {
            if (_user == null)
                return;
            string path = Path.Combine(FolderOf(_user), id + Suffix);
            if (All?.Any(draft => draft.Id == id) == true)
                Show(Without(id));
            Run(() => Remove(path));
        }

        /// <summary>Waits a moment for unfinished writes.</summary>
        public static void Flush()
        {
            Task work;
            lock (Gate)
                work = _work;
            work.Wait(TimeSpan.FromSeconds(2));
        }

        internal static string Hash(string text)
        {
            using (var sha = SHA256.Create())
                return string.Concat(sha.ComputeHash(Encoding.UTF8.GetBytes(text)).Take(16).Select(b => b.ToString("x2")));
        }

        private static IEnumerable<ForumDraft> Without(string id) => (All ?? new ForumDraft[0]).Where(draft => draft.Id != id);

        private static void Show(IEnumerable<ForumDraft> drafts)
        {
            All = drafts?.OrderByDescending(draft => draft.Time).ToArray();
            Changed?.Invoke();
        }

        private static Task<T> Run<T>(Func<T> action)
        {
            lock (Gate)
            {
                var next = _work.ContinueWith(_ => action(), CancellationToken.None, TaskContinuationOptions.None, TaskScheduler.Default);
                _work = next;
                return next;
            }
        }

        // ======================== Files ========================

        private static string FolderOf(string user) =>
            Path.Combine(AppSettings.DataDirectory, FolderName, Hash(OnlineService.BaseUrl + "|" + user));

        private static bool IsFileProblem(Exception ex) =>
            ex is IOException || ex is UnauthorizedAccessException || ex is CryptographicException;

        /// <summary>Reads the drafts in a folder. Files that cannot be read are skipped.</summary>
        private static List<ForumDraft> Read(string folder)
        {
            var drafts = new List<ForumDraft>();
            try
            {
                if (!Directory.Exists(folder))
                    return drafts;
                foreach (string file in Directory.GetFiles(folder, "*" + Suffix))
                {
                    try
                    {
                        string text = Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(file), Scope, DataProtectionScope.CurrentUser));
                        if (Json.TryParse(text) is Dictionary<string, object> row)
                            drafts.Add(Parse(Path.GetFileNameWithoutExtension(file), row));
                    }
                    catch (Exception ex) when (IsFileProblem(ex))
                    {
                    }
                }
            }
            catch (Exception ex) when (IsFileProblem(ex))
            {
            }
            return drafts;
        }

        private static ForumDraft Parse(string id, Dictionary<string, object> row)
        {
            string Field(string name) => row.TryGetValue(name, out var value) ? value as string ?? "" : "";
            return new ForumDraft
            {
                Id = id,
                Time = DateTimeOffset.FromUnixTimeMilliseconds(row.TryGetValue("at", out var at) && at is double time ? (long)time : 0).LocalDateTime,
                Board = Field("board"),
                Title = Field("title"),
                Body = Field("text"),
                Style = Field("style"),
                Group = Field("group"),
                Photos = Field("photos").Split(new[] { ',' }, StringSplitOptions.RemoveEmptyEntries),
            };
        }

        private static bool Write(string folder, ForumDraft draft)
        {
            string text = Json.Serialize(new Dictionary<string, object>
            {
                ["at"] = new DateTimeOffset(draft.Time).ToUnixTimeMilliseconds(),
                ["board"] = draft.Board,
                ["title"] = draft.Title,
                ["text"] = draft.Body,
                ["style"] = draft.Style,
                ["group"] = draft.Group,
                ["photos"] = string.Join(",", draft.Photos),
            });
            try
            {
                Directory.CreateDirectory(folder);
                string path = Path.Combine(folder, draft.Id + Suffix), temporary = path + ".tmp";
                File.WriteAllBytes(temporary, ProtectedData.Protect(Encoding.UTF8.GetBytes(text), Scope, DataProtectionScope.CurrentUser));
                if (File.Exists(path))
                    File.Replace(temporary, path, null);
                else
                    File.Move(temporary, path);
                return true;
            }
            catch (Exception ex) when (IsFileProblem(ex))
            {
                return false;
            }
        }

        private static bool Remove(string path)
        {
            try
            {
                if (File.Exists(path))
                    File.Delete(path);
                return true;
            }
            catch (Exception ex) when (IsFileProblem(ex))
            {
                return false;
            }
        }
    }
}
