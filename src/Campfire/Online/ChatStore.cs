using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Campfire.Link;

namespace Campfire.Online
{
    /// <summary>How far the saved part of a chat reaches.</summary>
    internal sealed class ChatPosition
    {
        /// <summary>What the service returned with the last history answer; empty after the user came back to a group.</summary>
        public string Base { get; set; }
        public long Since { get; set; }
        /// <summary>The newest message with nothing missing before it up to the next hole.</summary>
        public long Head { get; set; }

        /// <summary>Whether the service can continue from here.</summary>
        public bool IsKnown => !string.IsNullOrEmpty(Base);
        /// <summary>Whether the saved messages are from before the user came back to the group.</summary>
        public bool IsRejoined => Base == "";

        public ChatPosition Copy() => (ChatPosition)MemberwiseClone();
    }

    /// <summary>One page of saved messages, oldest first.</summary>
    internal sealed class SavedPage
    {
        public List<ChatMessage> Messages { get; } = new List<ChatMessage>();
        /// <summary>Messages that were not delivered.</summary>
        public List<ChatMessage> Pending { get; } = new List<ChatMessage>();
        /// <summary>Whether older messages follow without a hole.</summary>
        public bool More { get; set; }
        /// <summary>Whether messages may be missing right before this page.</summary>
        public bool Hole { get; set; }
    }

    /// <summary>What is shown before the service answers.</summary>
    internal sealed class SavedLists
    {
        public Dictionary<string, object> Lists { get; set; }
        public Dictionary<string, ChatPosition> Positions { get; } = new Dictionary<string, ChatPosition>();
        public List<(string Id, string Tag, string Image)> Avatars { get; } = new List<(string, string, string)>();
        public Dictionary<string, object[]> Members { get; } = new Dictionary<string, object[]>();
    }

    /// <summary>
    /// The chats of one account in a database on this computer. Contents are encrypted with a key that only the current
    /// Windows user can open. It stays after signing out. All work runs in order on one background thread.
    /// </summary>
    internal sealed class ChatStore
    {
        public const string FolderName = "chats";
        private const int PageSize = 50, SavedAvatars = 1000;
        private const string DatabaseSuffix = ".db", KeySuffix = ".key", DamagedSuffix = ".damaged";

        private static readonly object Gate = new object();
        private static readonly BlockingCollection<Action> Work = new BlockingCollection<Action>();
        private static bool _started;
        private static ChatStore _current;

        private static string Folder => Path.Combine(AppSettings.DataDirectory, FolderName);
        private static byte[] Scope => Encoding.UTF8.GetBytes("chats|" + OnlineService.BaseUrl);

        private readonly string _path;
        private readonly byte[] _cipherKey, _checkKey;
        private Sqlite _database;
        private bool _closed, _used;
        private string _savedLists;

        private ChatStore(string path, byte[] keys)
        {
            _path = path;
            _cipherKey = keys.Take(32).ToArray();
            _checkKey = keys.Skip(32).Take(32).ToArray();
        }

        // ======================== Background work ========================

        private static void Enqueue(Action action)
        {
            lock (Work)
            {
                if (!_started)
                {
                    _started = true;
                    new Thread(() =>
                    {
                        foreach (var next in Work.GetConsumingEnumerable())
                        {
                            try
                            {
                                lock (Gate)
                                    next();
                            }
                            catch (Exception ex)
                            {
                                // The saved chats are only a copy; a failed step is skipped.
                                System.Diagnostics.Debug.WriteLine(ex);
                            }
                        }
                    }) { IsBackground = true, Name = "Chats" }.Start();
                }
            }
            Work.Add(action);
        }

        private static Task<T> Ask<T>(Func<T> read)
        {
            var result = new TaskCompletionSource<T>(TaskCreationOptions.RunContinuationsAsynchronously);
            Enqueue(() =>
            {
                T value = default;
                try
                {
                    value = read();
                }
                finally
                {
                    result.TrySetResult(value);
                }
            });
            return result.Task;
        }

        /// <summary>Waits a moment for unfinished writes.</summary>
        public static void Flush()
        {
            if (_started)
                Ask(() => true).Wait(TimeSpan.FromSeconds(2));
        }

        /// <summary>Runs <paramref name="action"/> while the database file is closed.</summary>
        public static void WhileClosed(Action action)
        {
            lock (Gate)
            {
                _current?.CloseDatabase();
                action();
            }
        }

        // ======================== Opening and deleting ========================

        /// <summary>
        /// Opens the saved chats of the session <paramref name="token"/>. With <paramref name="user"/> the file of that account
        /// is used, or created. Returns <c>null</c> when there is none.
        /// </summary>
        public static Task<ChatStore> OpenAsync(string token, string user = null) => Ask(() =>
        {
            try
            {
                _current?.CloseDatabase();
                var store = Open(token, user);
                if (store != null && !store.Run(database => { }))
                    store = null;
                if (_current != null)
                    _current._closed = true;
                return _current = store;
            }
            catch (Exception ex) when (IsStorageProblem(ex))
            {
                return null;
            }
        });

        private static bool IsStorageProblem(Exception ex) =>
            ex is IOException || ex is UnauthorizedAccessException || ex is CryptographicException || ex is SqliteException
            || ex is DllNotFoundException || ex is EntryPointNotFoundException || ex is BadImageFormatException;

        private static byte[] Hash(string text)
        {
            using (var sha = SHA256.Create())
                return sha.ComputeHash(Encoding.UTF8.GetBytes(text));
        }

        private static ChatStore Open(string token, string user)
        {
            byte[] session = Hash(token);
            if (user == null)
            {
                if (!Directory.Exists(Folder))
                    return null;
                foreach (string file in Directory.GetFiles(Folder, "*" + KeySuffix))
                {
                    var keys = ReadKeys(file);
                    if (keys != null && keys.Skip(64).SequenceEqual(session))
                        return new ChatStore(Path.ChangeExtension(file, DatabaseSuffix), keys);
                }
                return null;
            }

            Directory.CreateDirectory(Folder);
            string name = string.Concat(Hash(OnlineService.BaseUrl + "|" + user).Take(16).Select(b => b.ToString("x2")));
            string path = Path.Combine(Folder, name + DatabaseSuffix), keyPath = Path.Combine(Folder, name + KeySuffix);
            var known = File.Exists(keyPath) ? ReadKeys(keyPath) : null;
            if (known == null)
            {
                DeleteDatabase(path);
                known = new byte[96];
                using (var random = RandomNumberGenerator.Create())
                    random.GetBytes(known);
            }
            if (!known.Skip(64).SequenceEqual(session))
            {
                session.CopyTo(known, 64);
                string temporary = keyPath + ".tmp";
                File.WriteAllBytes(temporary, ProtectedData.Protect(known, Scope, DataProtectionScope.CurrentUser));
                File.Delete(keyPath);
                File.Move(temporary, keyPath);
            }
            return new ChatStore(path, known);
        }

        /// <summary>The two keys and the hash of the session, or <c>null</c> when the file cannot be opened.</summary>
        private static byte[] ReadKeys(string file)
        {
            try
            {
                var keys = ProtectedData.Unprotect(File.ReadAllBytes(file), Scope, DataProtectionScope.CurrentUser);
                return keys.Length == 96 ? keys : null;
            }
            catch (CryptographicException)
            {
                return null;
            }
        }

        private static void DeleteDatabase(string path)
        {
            File.Delete(path);
            File.Delete(path + "-journal");
            File.Delete(path + DamagedSuffix);
        }

        /// <summary>Renames a damaged file; the newest one is kept.</summary>
        private static void SetAside(string path)
        {
            File.Delete(path + DamagedSuffix);
            File.Move(path, path + DamagedSuffix);
            File.Delete(path + "-journal");
        }

        /// <summary>Closes the file of the account that signed out.</summary>
        public static void Close() => Enqueue(() =>
        {
            if (_current == null)
                return;
            _current.CloseDatabase();
            _current._closed = true;
            _current = null;
        });

        /// <summary>Deletes everything saved for this account; returns whether it worked.</summary>
        public Task<bool> EraseAsync() => Ask(() =>
        {
            CloseDatabase();
            _savedLists = null;
            try
            {
                DeleteDatabase(_path);
                return true;
            }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException)
            {
                return false;
            }
        });

        // ======================== Database ========================

        private void CloseDatabase()
        {
            _database?.Dispose();
            _database = null;
        }

        private void OpenDatabase()
        {
            _database = new Sqlite(_path);
            _database.Execute("PRAGMA journal_mode=TRUNCATE");
            _database.Execute("PRAGMA synchronous=NORMAL");
            _database.Execute("PRAGMA secure_delete=ON");
            _database.Execute("CREATE TABLE IF NOT EXISTS lists(name TEXT PRIMARY KEY NOT NULL,data BLOB NOT NULL) WITHOUT ROWID");
            _database.Execute("CREATE TABLE IF NOT EXISTS positions(peer TEXT PRIMARY KEY NOT NULL,base TEXT NOT NULL,since INTEGER NOT NULL,head INTEGER NOT NULL) WITHOUT ROWID");
            _database.Execute("CREATE TABLE IF NOT EXISTS messages(peer TEXT NOT NULL,pending INTEGER NOT NULL,id INTEGER NOT NULL,data BLOB NOT NULL,"
                + "PRIMARY KEY(peer,pending,id)) WITHOUT ROWID");
            // Messages may be missing right before the message with the id "above".
            _database.Execute("CREATE TABLE IF NOT EXISTS holes(peer TEXT NOT NULL,above INTEGER NOT NULL,PRIMARY KEY(peer,above)) WITHOUT ROWID");
            _database.Execute("CREATE TABLE IF NOT EXISTS avatars(id TEXT PRIMARY KEY NOT NULL,tag TEXT NOT NULL,saved INTEGER NOT NULL,data BLOB NOT NULL) WITHOUT ROWID");
            _database.Execute("DELETE FROM avatars WHERE id NOT IN (SELECT id FROM avatars ORDER BY saved DESC LIMIT ?)", SavedAvatars);
        }

        /// <summary>Runs <paramref name="work"/> as one transaction; a damaged file is replaced by an empty one.</summary>
        private bool Run(Action<Sqlite> work)
        {
            if (_closed)
                return false;
            for (int attempt = 0; ; attempt++)
            {
                try
                {
                    if (_database == null)
                        OpenDatabase();
                    _database.Execute("BEGIN");
                    work(_database);
                    _database.Execute("COMMIT");
                    _used = true;
                    return true;
                }
                catch (Exception ex) when (IsStorageProblem(ex) || ex is FormatException || ex is InvalidCastException || ex is KeyNotFoundException
                                           || ex is NullReferenceException)
                {
                    CloseDatabase();
                    if (!(ex is SqliteException problem && problem.IsDamage) || attempt > 0)
                        return false;
                    // A file that breaks while in use starts empty the next time.
                    _closed = _used;
                    try
                    {
                        SetAside(_path);
                        _savedLists = null;
                    }
                    catch (Exception e) when (e is IOException || e is UnauthorizedAccessException)
                    {
                        return false;
                    }
                    if (_closed)
                        return false;
                }
            }
        }

        private void Write(Action<Sqlite> work) => Enqueue(() => Run(work));

        // ======================== Encryption ========================

        private byte[] Sign(byte[] data, int length, string place)
        {
            using (var hmac = new HMACSHA256(_checkKey))
            {
                byte[] name = Encoding.UTF8.GetBytes(place + "\n");
                hmac.TransformBlock(name, 0, name.Length, null, 0);
                hmac.TransformFinalBlock(data, 0, length);
                return hmac.Hash;
            }
        }

        /// <summary>Encrypts a text; <paramref name="place"/> ties it to its row.</summary>
        private byte[] Seal(string text, string place)
        {
            using (var aes = Aes.Create())
            {
                aes.Key = _cipherKey;
                aes.GenerateIV();
                byte[] plain = Encoding.UTF8.GetBytes(text), cipher;
                using (var encryptor = aes.CreateEncryptor())
                    cipher = encryptor.TransformFinalBlock(plain, 0, plain.Length);
                var sealedData = new byte[16 + cipher.Length + 32];
                aes.IV.CopyTo(sealedData, 0);
                cipher.CopyTo(sealedData, 16);
                Sign(sealedData, 16 + cipher.Length, place).CopyTo(sealedData, 16 + cipher.Length);
                return sealedData;
            }
        }

        /// <summary>Decrypts a text, or returns <c>null</c> when it was changed.</summary>
        private string Unseal(byte[] data, string place)
        {
            int length = data.Length - 32;
            if (length < 32)
                return null;
            byte[] expected = Sign(data, length, place);
            int difference = 0;
            for (int i = 0; i < 32; i++)
                difference |= expected[i] ^ data[length + i];
            if (difference != 0)
                return null;
            using (var aes = Aes.Create())
            {
                aes.Key = _cipherKey;
                aes.IV = data.Take(16).ToArray();
                using (var decryptor = aes.CreateDecryptor())
                    return Encoding.UTF8.GetString(decryptor.TransformFinalBlock(data, 16, length - 16));
            }
        }

        // ======================== Lists ========================

        public Task<SavedLists> ReadListsAsync() => Ask(() =>
        {
            var saved = new SavedLists();
            Run(database =>
            {
                foreach (var row in database.Query("SELECT name,data FROM lists"))
                {
                    string name = (string)row[0];
                    object value = Json.TryParse(Unseal((byte[])row[1], "lists|" + name));
                    if (name == "lists")
                        saved.Lists = value as Dictionary<string, object>;
                    else if (value is object[] members)
                        saved.Members[name] = members;
                }
                foreach (var row in database.Query("SELECT peer,base,since,head FROM positions"))
                    saved.Positions[(string)row[0]] = new ChatPosition { Base = (string)row[1], Since = (long)row[2], Head = (long)row[3] };
                foreach (var row in database.Query("SELECT id,tag,data FROM avatars"))
                {
                    string id = (string)row[0], tag = (string)row[1], image = Unseal((byte[])row[2], "avatars|" + id + "|" + tag);
                    if (image != null)
                        saved.Avatars.Add((id, tag, image));
                }
            });
            return saved;
        });

        public void SaveLists(Dictionary<string, object> lists) => Enqueue(() =>
        {
            string text = Json.Serialize(lists);
            if (text != _savedLists && Run(database => database.Execute("INSERT OR REPLACE INTO lists(name,data) VALUES('lists',?)", Seal(text, "lists|lists"))))
                _savedLists = text;
        });

        /// <summary>Saves the members of a group.</summary>
        public void SaveMembers(string group, object[] members) =>
            Write(database => database.Execute("INSERT OR REPLACE INTO lists(name,data) VALUES(?,?)", group, Seal(Json.Serialize(members), "lists|" + group)));

        public void SaveAvatars(IReadOnlyList<(string Id, string Tag, string Image)> avatars) => Write(database =>
        {
            foreach (var (id, tag, image) in avatars)
            {
                database.Execute("INSERT OR REPLACE INTO avatars(id,tag,saved,data) VALUES(?,?,?,?)", id, tag,
                    DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), Seal(image ?? "", "avatars|" + id + "|" + tag));
            }
        });

        // ======================== Chats ========================

        private void Put(Sqlite database, string peer, ChatMessage message, bool pending) =>
            database.Execute("INSERT OR REPLACE INTO messages(peer,pending,id,data) VALUES(?,?,?,?)", peer, pending ? 1 : 0, message.Id,
                Seal(Json.Serialize(message.ToRow()), "messages|" + peer + "|" + message.Id));

        private ChatMessage Take(object[] row, string peer) =>
            Json.TryParse(Unseal((byte[])row[1], "messages|" + peer + "|" + (long)row[0])) is Dictionary<string, object> content ? ChatMessage.FromRow(content) : null;

        private static void PutPosition(Sqlite database, string peer, ChatPosition position)
        {
            if (position?.Base == null)
                database.Execute("DELETE FROM positions WHERE peer=?", peer);
            else
                database.Execute("INSERT OR REPLACE INTO positions(peer,base,since,head) VALUES(?,?,?,?)", peer, position.Base, position.Since, position.Head);
        }

        /// <summary>The first number of a result, or <c>null</c>.</summary>
        private static long? Number(Sqlite database, string sql, params object[] values) => (long?)database.Query(sql, values).FirstOrDefault()?[0];

        /// <summary>
        /// Reads the newest saved messages, or the ones before <paramref name="before"/>, down to the next hole; with
        /// <paramref name="through"/>, holes are passed over.
        /// </summary>
        public Task<SavedPage> ReadAsync(string peer, long before = 0, bool through = false) => Ask(() =>
        {
            var page = new SavedPage();
            Run(database =>
            {
                page.Messages.Clear();
                page.Pending.Clear();
                long end = before > 0 ? before : long.MaxValue;
                long? hole = through ? null : Number(database, "SELECT MAX(above) FROM holes WHERE peer=? AND above<?", peer, end);
                var rows = database.Query("SELECT id,data FROM messages WHERE peer=? AND pending=0 AND id<? AND id>=? ORDER BY id DESC LIMIT ?", peer,
                    end, hole ?? 0, PageSize + 1);
                page.More = rows.Count > PageSize;
                page.Hole = !page.More && hole != null;
                page.Messages.AddRange(rows.Take(PageSize).Reverse().Select(row => Take(row, peer)).Where(m => m != null));
                if (before == 0)
                    page.Pending.AddRange(database.Query("SELECT id,data FROM messages WHERE peer=? AND pending=1 ORDER BY id", peer).Select(row => Take(row, peer)).Where(m => m != null));
            });
            return page;
        });

        /// <summary>
        /// Saves messages that follow <paramref name="after"/> with the position they lead to; with <paramref name="hole"/>,
        /// messages may be missing before the first one.
        /// </summary>
        public void Append(string peer, IReadOnlyList<ChatMessage> messages, ChatPosition position, long after = long.MaxValue, bool hole = false)
        {
            var copies = messages.Select(m => m.Copy()).ToList();
            position = position?.Copy();
            Write(database =>
            {
                database.Execute("DELETE FROM holes WHERE peer=? AND above>?", peer, after);
                foreach (var message in copies)
                    Put(database, peer, message, false);
                if (hole && copies.Count > 0)
                    database.Execute("INSERT OR IGNORE INTO holes(peer,above) VALUES(?,?)", peer, copies[0].Id);
                PutPosition(database, peer, position);
            });
        }

        /// <summary>
        /// Saves a page of the service that ends before <paramref name="above"/>. <paramref name="more"/> tells whether the
        /// service holds older messages; with <paramref name="replace"/> the saved messages are dropped first. Returns whether the
        /// page reaches the messages saved before it, and whether there are any.
        /// </summary>
        public Task<(bool Joined, bool Older)> MergeAsync(string peer, IReadOnlyList<ChatMessage> messages, bool more, ChatPosition position,
            long above = long.MaxValue, bool replace = false)
        {
            var copies = messages.Select(m => m.Copy()).ToList();
            position = position?.Copy();
            return Ask(() =>
            {
                bool joined = false, older = false;
                Run(database =>
                {
                    if (replace)
                    {
                        database.Execute("DELETE FROM messages WHERE peer=? AND pending=0", peer);
                        database.Execute("DELETE FROM holes WHERE peer=?", peer);
                    }
                    long first = copies.Count > 0 ? copies[0].Id : above, last = copies.Count > 0 ? copies[copies.Count - 1].Id : above;
                    older = Number(database, "SELECT MAX(id) FROM messages WHERE peer=? AND pending=0 AND id<?", peer, first) != null;
                    long? met = Number(database, "SELECT MIN(id) FROM messages WHERE peer=? AND pending=0 AND id>=? AND id<=?", peer, first, last);
                    joined = older && met != null && Number(database, "SELECT above FROM holes WHERE peer=? AND above=?", peer, met) == null;
                    database.Execute("DELETE FROM holes WHERE peer=? AND above>=? AND above<=?", peer, more ? first : 0, above);
                    foreach (var message in copies)
                        Put(database, peer, message, false);
                    if (more && !joined && copies.Count > 0)
                        database.Execute("INSERT OR IGNORE INTO holes(peer,above) VALUES(?,?)", peer, first);
                    PutPosition(database, peer, position);
                });
                return (joined, older);
            });
        }

        /// <summary>Saves the position of a chat.</summary>
        public void SavePosition(string peer, ChatPosition position)
        {
            position = position.Copy();
            Write(database => PutPosition(database, peer, position));
        }

        /// <summary>Replaces the messages that were not delivered.</summary>
        public void SavePending(string peer, IReadOnlyList<ChatMessage> messages)
        {
            var copies = messages.Select(m => m.Copy()).ToList();
            Write(database =>
            {
                database.Execute("DELETE FROM messages WHERE peer=? AND pending=1", peer);
                foreach (var message in copies)
                    Put(database, peer, message, true);
            });
        }

        /// <summary>Sets the reactions of saved messages.</summary>
        public void SetReactions(string peer, IReadOnlyList<(long Id, IReadOnlyList<Reaction> Reactions)> changes)
        {
            if (changes.Count == 0)
                return;
            Write(database =>
            {
                foreach (var (id, reactions) in changes)
                {
                    var row = database.Query("SELECT id,data FROM messages WHERE peer=? AND pending=0 AND id=?", peer, id).FirstOrDefault();
                    var message = row == null ? null : Take(row, peer);
                    if (message == null)
                        continue;
                    message.Reactions = reactions;
                    Put(database, peer, message, false);
                }
            });
        }

        /// <summary>Deletes the messages of a chat.</summary>
        public void Clear(string peer) => Write(database => ClearChat(database, peer, true));

        /// <summary>Deletes a chat with everything known about it.</summary>
        public void Delete(string peer) => Write(database =>
        {
            ClearChat(database, peer, true);
            database.Execute("DELETE FROM lists WHERE name=?", peer);
        });

        private static void ClearChat(Sqlite database, string peer, bool pending)
        {
            database.Execute("DELETE FROM messages WHERE peer=? AND pending<=?", peer, pending ? 1 : 0);
            database.Execute("DELETE FROM holes WHERE peer=?", peer);
            database.Execute("DELETE FROM positions WHERE peer=?", peer);
        }

        /// <summary>Deletes the messages of the <paramref name="cleared"/> chats and everything of chats that are not <paramref name="known"/>.</summary>
        public void Keep(ICollection<string> cleared, ICollection<string> known)
        {
            var empty = cleared.ToList();
            var all = new HashSet<string>(known);
            Write(database =>
            {
                foreach (string peer in empty)
                    ClearChat(database, peer, false);
                // Steps from one chat to the next through the index.
                string at = "";
                while ((at = (string)database.Query("SELECT MIN(peer) FROM messages WHERE peer>?", at)[0][0]) != null)
                {
                    if (!all.Contains(at))
                        ClearChat(database, at, true);
                }
                foreach (string name in database.Query("SELECT name FROM lists WHERE name<>'lists'").Select(row => (string)row[0]).Where(n => !all.Contains(n)).ToList())
                    database.Execute("DELETE FROM lists WHERE name=?", name);
            });
        }
    }

    internal sealed class SqliteException : Exception
    {
        private const int Corrupt = 11, NotDatabase = 26;
        private readonly int _code;

        public SqliteException(int code, string message) : base(message) => _code = code & 0xFF;

        public bool IsDamage => _code == Corrupt || _code == NotDatabase;
    }

    /// <summary>A connection to a database file through the SQLite library of Windows.</summary>
    internal sealed class Sqlite : IDisposable
    {
        private const string Library = "winsqlite3.dll";
        private const int Ok = 0, Row = 100, Done = 101, ReadWriteCreate = 6, IntegerType = 1, BlobType = 4, NullType = 5;
        private static readonly IntPtr Transient = new IntPtr(-1);

        private IntPtr _handle;

        public Sqlite(string path)
        {
            int code = sqlite3_open_v2(Encoding.UTF8.GetBytes(path + "\0"), out _handle, ReadWriteCreate, IntPtr.Zero);
            if (code != Ok)
            {
                Dispose();
                throw new SqliteException(code, "open");
            }
            sqlite3_busy_timeout(_handle, 2000);
        }

        public void Dispose()
        {
            if (_handle != IntPtr.Zero)
                sqlite3_close_v2(_handle);
            _handle = IntPtr.Zero;
        }

        public void Execute(string sql, params object[] values) => Query(sql, values);

        /// <summary>Runs one statement; integers come back as long, blobs as byte arrays, everything else as text.</summary>
        public List<object[]> Query(string sql, params object[] values)
        {
            Check(sqlite3_prepare16_v2(_handle, sql, -1, out var statement, IntPtr.Zero), sql);
            try
            {
                for (int i = 0; i < values.Length; i++)
                {
                    if (values[i] is byte[] blob)
                        Check(sqlite3_bind_blob(statement, i + 1, blob, blob.Length, Transient), sql);
                    else if (values[i] is string text)
                        Check(sqlite3_bind_text16(statement, i + 1, text, text.Length * 2, Transient), sql);
                    else
                        Check(sqlite3_bind_int64(statement, i + 1, Convert.ToInt64(values[i])), sql);
                }
                var rows = new List<object[]>();
                int code;
                while ((code = sqlite3_step(statement)) == Row)
                {
                    var row = new object[sqlite3_column_count(statement)];
                    for (int i = 0; i < row.Length; i++)
                        row[i] = Column(statement, i);
                    rows.Add(row);
                }
                if (code != Done)
                    throw new SqliteException(code, sql);
                return rows;
            }
            finally
            {
                sqlite3_finalize(statement);
            }
        }

        private static object Column(IntPtr statement, int index)
        {
            int type = sqlite3_column_type(statement, index);
            if (type == IntegerType)
                return sqlite3_column_int64(statement, index);
            if (type == NullType)
                return null;
            if (type != BlobType)
                return Marshal.PtrToStringUni(sqlite3_column_text16(statement, index));
            var data = sqlite3_column_blob(statement, index);
            var blob = new byte[sqlite3_column_bytes(statement, index)];
            if (blob.Length > 0)
                Marshal.Copy(data, blob, 0, blob.Length);
            return blob;
        }

        private static void Check(int code, string sql)
        {
            if (code != Ok)
                throw new SqliteException(code, sql);
        }

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_open_v2(byte[] path, out IntPtr database, int flags, IntPtr vfs);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_close_v2(IntPtr database);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_busy_timeout(IntPtr database, int milliseconds);

        [DllImport(Library, CharSet = CharSet.Unicode), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_prepare16_v2(IntPtr database, string sql, int bytes, out IntPtr statement, IntPtr tail);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_bind_blob(IntPtr statement, int index, byte[] value, int bytes, IntPtr destructor);

        [DllImport(Library, CharSet = CharSet.Unicode), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_bind_text16(IntPtr statement, int index, string value, int bytes, IntPtr destructor);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_bind_int64(IntPtr statement, int index, long value);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_step(IntPtr statement);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_finalize(IntPtr statement);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_column_count(IntPtr statement);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_column_type(IntPtr statement, int index);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern long sqlite3_column_int64(IntPtr statement, int index);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern IntPtr sqlite3_column_text16(IntPtr statement, int index);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern IntPtr sqlite3_column_blob(IntPtr statement, int index);

        [DllImport(Library), DefaultDllImportSearchPaths(DllImportSearchPath.System32)]
        private static extern int sqlite3_column_bytes(IntPtr statement, int index);
    }
}
