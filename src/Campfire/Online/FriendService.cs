using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Net.NetworkInformation;
using System.Net.WebSockets;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Campfire.Link;
using Campfire.Link.Minecraft;

namespace Campfire.Online
{
    internal enum FriendsState
    {
        SignedOut,
        Connecting,
        Online,
        Banned,
        /// <summary>This version of Windows has no WebSocket support.</summary>
        Unsupported,
    }

    /// <summary>Someone in the friend list, the requests or the blocklist.</summary>
    internal sealed class Person
    {
        public string Id { get; }
        public string Nickname { get; }
        /// <summary>Changes with the avatar; empty for the default one.</summary>
        public string AvatarTag { get; }
        public bool Online { get; }
        /// <summary>"game", "host", "guest", or empty.</summary>
        public string Activity { get; } = "";
        public string ActivityDetail { get; } = "";
        /// <summary>Whether the chat with this friend stays at the top of the list.</summary>
        public bool Pinned { get; }
        public bool Mutual { get; }
        /// <summary>Rank in the community: 2 for the owner, 1 for a moderator, 0 for everyone else.</summary>
        public int Role { get; }
        public int Level { get; }
        /// <summary>The message sent with a friend request.</summary>
        public string Note { get; }

        /// <summary>Someone known only by the messages they sent.</summary>
        public Person(string id, string nickname)
        {
            Id = id;
            Nickname = nickname;
            AvatarTag = Note = "";
        }

        public Person(Dictionary<string, object> row)
        {
            Id = (string)row["id"];
            Nickname = (string)row["nickname"];
            AvatarTag = row.TryGetValue("avatar", out var tag) ? tag as string ?? "" : "";
            Online = row.TryGetValue("online", out var online) && true.Equals(online);
            Note = row.TryGetValue("note", out var note) ? note as string ?? "" : "";
            Pinned = row.TryGetValue("pinned", out var pinned) && true.Equals(pinned);
            Mutual = row.TryGetValue("mutual", out var mutual) && true.Equals(mutual);
            Level = row.TryGetValue("level", out var level) ? Convert.ToInt32(level) : 0;
            Role = row.TryGetValue("role", out var role) ? Convert.ToInt32(role) : 0;
            if (row.TryGetValue("activity", out var value) && value is Dictionary<string, object> activity)
            {
                Activity = activity["kind"] as string ?? "";
                ActivityDetail = activity["detail"] as string ?? "";
            }
        }
    }

    internal enum SendState
    {
        Sent,
        Sending,
        Failed,
    }

    /// <summary>One kind of reaction to a message: a sticker and the ids of the users who chose it.</summary>
    internal sealed class Reaction
    {
        public string Name { get; }
        public IReadOnlyList<string> Users { get; }

        public Reaction(string name, IReadOnlyList<string> users)
        {
            Name = name;
            Users = users;
        }

        /// <summary>The reactions listed in a message or an answer of the service.</summary>
        public static IReadOnlyList<Reaction> Parse(Dictionary<string, object> body)
        {
            if (!body.TryGetValue("reactions", out var value) || !(value is object[] rows) || rows.Length == 0)
                return Array.Empty<Reaction>();
            return rows.Cast<Dictionary<string, object>>()
                .Select(row => new Reaction((string)row["name"], ((object[])row["users"]).Cast<string>().ToArray())).ToArray();
        }

        /// <summary>The reactions once <paramref name="user"/> picks <paramref name="name"/>; the same one again removes it.</summary>
        public static IReadOnlyList<Reaction> Toggle(IReadOnlyList<Reaction> reactions, string user, string name)
        {
            bool own = reactions.Any(r => r.Name == name && r.Users.Contains(user));
            var next = reactions.Select(r => new Reaction(r.Name, r.Users.Where(u => u != user).Concat(!own && r.Name == name ? new[] { user } : new string[0]).ToArray())).ToList();
            if (!own && next.All(r => r.Name != name))
                next.Add(new Reaction(name, new[] { user }));
            return next.Where(r => r.Users.Count > 0).ToArray();
        }
    }

    internal sealed class ChatMessage
    {
        /// <summary>Time of the message in Unix milliseconds; also its place in the chat.</summary>
        public long Id { get; set; }
        public string Key { get; set; }
        public bool Mine { get; set; }
        public string Text { get; set; }
        /// <summary>Counts the messages of a group; 0 in chats with one friend.</summary>
        public long Seq { get; set; }
        /// <summary>The sender's id and nickname in a group.</summary>
        public string By { get; set; }
        public string Name { get; set; } = "";
        /// <summary>Empty for text, "room" for a shared room, otherwise what happened in the group.</summary>
        public string Type { get; set; } = "";
        /// <summary>The invite code of a shared room.</summary>
        public string Extra { get; set; } = "";
        public SendState State { get; set; }
        /// <summary>Why sending failed.</summary>
        public string Error { get; set; }
        /// <summary>The parts of the text that the service refused.</summary>
        public IReadOnlyList<string> Blocked { get; set; } = Array.Empty<string>();
        public IReadOnlyList<Reaction> Reactions { get; set; } = Array.Empty<Reaction>();

        /// <summary>Whether this is a line about the group instead of a message.</summary>
        public bool IsNote => Type.Length > 0 && Type != "room";

        public DateTime Time => DateTimeOffset.FromUnixTimeMilliseconds(Id).LocalDateTime;

        /// <summary>Whether sending can be tried again as it is.</summary>
        public bool CanRetry => State == SendState.Sending || (State == SendState.Failed && (Error == "network" || Error == "limited" || Error == "unavailable"));

        public ChatMessage Reply { get; set; }
        public static ChatMessage ReadReply(Dictionary<string, object> row)
        {
            if (!row.TryGetValue("reply", out var item) || !(item is Dictionary<string, object> r)) return null;
            string Field(string name) => r.TryGetValue(name, out var value) ? value as string ?? "" : "";
            return new ChatMessage { Id = Convert.ToInt64(r["id"]), By = Field("by"), Name = Field("name"), Text = Field("text") };
        }

        public ChatMessage Copy() => (ChatMessage)MemberwiseClone();

        /// <summary>The message as saved on this computer.</summary>
        public Dictionary<string, object> ToRow()
        {
            var row = new Dictionary<string, object> { ["id"] = Id, ["key"] = Key, ["mine"] = Mine, ["text"] = Text };
            if (Reply != null) row["reply"] = new Dictionary<string, object> { ["id"] = Reply.Id, ["by"] = Reply.By, ["name"] = Reply.Name, ["text"] = Reply.Text };
            if (By != null)
            {
                row["seq"] = Seq;
                row["by"] = By;
                row["name"] = Name == Localization.Text.Get("Groups.DeletedUser") ? "" : Name;
            }
            if (Type.Length > 0)
                row["type"] = Type;
            if (Extra.Length > 0)
                row["extra"] = Extra;
            if (State != SendState.Sent)
                row["error"] = Error ?? "network";
            if (Blocked.Count > 0)
                row["words"] = Blocked.ToArray();
            if (Reactions.Count > 0)
                row["reactions"] = Reactions.Select(r => new Dictionary<string, object> { ["name"] = r.Name, ["users"] = r.Users.ToArray() }).ToArray();
            return row;
        }

        public static ChatMessage FromRow(Dictionary<string, object> row)
        {
            string Field(string name) => row.TryGetValue(name, out var value) ? value as string : null;
            string by = Field("by"), error = Field("error"), sender = Field("name");
            return new ChatMessage
            {
                Id = Convert.ToInt64(row["id"]),
                Key = Field("key") ?? "",
                Mine = true.Equals(row["mine"]),
                Text = Field("text") ?? "",
                Seq = row.TryGetValue("seq", out var seq) ? Convert.ToInt64(seq) : 0,
                Reply = ReadReply(row),
                By = by,
                Name = by != null && string.IsNullOrEmpty(sender) ? Localization.Text.Get("Groups.DeletedUser") : sender ?? "",
                Type = Field("type") ?? "",
                Extra = Field("extra") ?? "",
                State = error == null ? SendState.Sent : SendState.Failed,
                Error = error,
                Blocked = BlockedWords.Of(row),
                Reactions = Reaction.Parse(row),
            };
        }

        public static ChatMessage Parse(object value)
        {
            var row = (Dictionary<string, object>)value;
            return new ChatMessage
            {
                Id = Convert.ToInt64(row["id"]),
                Key = (string)row["key"],
                Mine = Convert.ToInt32(row["mine"]) == 1,
                Text = (string)row["text"],
                Reactions = Reaction.Parse(row),
            };
        }
    }

    internal sealed class Chat
    {
        public int Unread { get; set; }
        public ChatMessage Last { get; set; }
        /// <summary>The loaded part of the chat, oldest first.</summary>
        public List<ChatMessage> Messages { get; private set; } = new List<ChatMessage>();
        /// <summary>Whether the newest messages have been loaded since the last connection.</summary>
        public bool Loaded { get; set; }
        /// <summary>Whether the messages saved on this computer have been read.</summary>
        public bool Restored { get; set; }
        /// <summary>Whether this computer or the service may hold older messages.</summary>
        public bool More => MoreSaved || Hole;
        /// <summary>Whether this computer holds the messages right before the loaded ones.</summary>
        public bool MoreSaved { get; set; }
        /// <summary>Whether messages may be missing right before the loaded ones.</summary>
        public bool Hole { get; set; }
        public ChatPosition Position { get; set; } = new ChatPosition();
        /// <summary>Whether nothing is missing between the saved messages and the ones arriving now.</summary>
        public bool IsUnbroken { get; set; }
        /// <summary>The messages that arrived over the current connection.</summary>
        public HashSet<long> Arrived { get; } = new HashSet<long>();
        /// <summary>In a group, the number of the newest message and of the last one read.</summary>
        public long Seq { get; set; }
        public long Read { get; set; }
        /// <summary>Whether an unread message mentions the user.</summary>
        public bool Mentioned { get; set; }

        /// <summary>Works out the unread count of a group.</summary>
        public void CountUnread()
        {
            Unread = (int)Math.Max(0, Seq - Read);
            Mentioned &= Unread > 0;
        }

        public void Add(ChatMessage message)
        {
            Messages.RemoveAll(m => m.Mine == message.Mine && m.Key == message.Key);
            Messages.Add(message);
            Messages = Messages.OrderBy(m => m.State == SendState.Sending).ThenBy(m => m.Id).ToList();
            if (message.State == SendState.Sent && !message.IsNote && (Last == null || message.Id >= Last.Id))
                Last = message;
        }

        /// <summary>The loaded messages that were delivered.</summary>
        public IEnumerable<ChatMessage> Sent => Messages.Where(m => m.State == SendState.Sent);

        /// <summary>The messages worth sending again.</summary>
        public IReadOnlyList<ChatMessage> Pending => Messages.Where(m => m.CanRetry).ToList();

        /// <summary>Replaces the sent messages; messages not delivered yet stay.</summary>
        public void Reset(IEnumerable<ChatMessage> newest)
        {
            var received = newest.ToList();
            Messages = received.Concat(Messages.Where(m => m.State != SendState.Sent && received.All(r => r.Key != m.Key)))
                .OrderBy(m => m.State == SendState.Sending).ThenBy(m => m.Id).ToList();
        }
    }

    /// <summary>Something worth a notification.</summary>
    internal sealed class FriendNotice
    {
        /// <summary>The friend or group whose chat is concerned, empty for none; <c>null</c> for requests and invites.</summary>
        public string Peer { get; set; }
        public string Title { get; set; }
        public string Text { get; set; }
    }

    /// <summary>
    /// Friends, groups and chats of the signed-in account. One connection to the service carries everything. All members
    /// belong to the UI thread.
    /// </summary>
    internal static partial class FriendService
    {
        /// <summary>Close codes of the service.</summary>
        private const int Expired = 4401, Banned = 4403, Replaced = 4000, Limited = 4429;
        private const string NoticesKey = "friends.notices";
        private static readonly TimeSpan PingInterval = TimeSpan.FromSeconds(50);
        private static readonly TimeSpan PongTimeout = TimeSpan.FromSeconds(15);
        private static readonly TimeSpan ReplyTimeout = TimeSpan.FromSeconds(15);
        private static readonly TimeSpan ProbeTimeout = TimeSpan.FromSeconds(5);
        private static readonly TimeSpan ReconnectTimeout = TimeSpan.FromSeconds(15);
        private static readonly TimeSpan PollInterval = TimeSpan.FromMilliseconds(200);
        private static readonly TimeSpan ActivityInterval = TimeSpan.FromMinutes(20);
        /// <summary>Messages sent after this time stay on the service until they are cleared.</summary>
        private static readonly DateTimeOffset KeptSince = new DateTimeOffset(2026, 11, 1, 0, 0, 0, TimeSpan.Zero);

        private static readonly Dictionary<int, TaskCompletionSource<Dictionary<string, object>>> Waiting =
            new Dictionary<int, TaskCompletionSource<Dictionary<string, object>>>();
        private static readonly SemaphoreSlim Sending = new SemaphoreSlim(1, 1);
        private static readonly Random Jitter = new Random();
        private static readonly Dictionary<string, Chat> Chats = new Dictionary<string, Chat>();
        private static readonly Dictionary<string, (string Tag, ImageSource Image)> Avatars = new Dictionary<string, (string, ImageSource)>();
        private static readonly Dictionary<string, string> WantedAvatars = new Dictionary<string, string>();

        private static Dispatcher _dispatcher;
        private static DispatcherTimer _refresh, _avatarTimer, _gameTimer, _saveTimer;
        private static ClientWebSocket _socket;
        private static CancellationTokenSource _run;
        private static TaskCompletionSource<bool> _wake;
        private static int _nextId;
        private static DateTime _heard;
        private static long _newestSeen;
        private static bool _everSynced;

        public static bool IsAvailable => OnlineService.IsAvailable;
        public static FriendsState State { get; private set; } = FriendsState.SignedOut;
        /// <summary>The signed-in user, or <c>null</c> before the first answer.</summary>
        public static Person Me { get; private set; }
        public static string Handle { get; private set; }
        /// <summary>What friends may see: "all", "online" or "none".</summary>
        public static string Share { get; private set; } = "all";
        public static IReadOnlyList<Person> Friends { get; private set; } = Array.Empty<Person>();
        public static IReadOnlyList<Person> Requests { get; private set; } = Array.Empty<Person>();
        public static IReadOnlyList<Person> Blocked { get; private set; } = Array.Empty<Person>();

        /// <summary>Unread messages and unanswered requests; silent groups count only when the user is mentioned.</summary>
        public static int Unread => PendingRequests + Contacts.Sum(f => Chats.TryGetValue(f.Id, out var chat) ? chat.Unread : 0)
            + Groups.Sum(g => Chats.TryGetValue(g.Id, out var chat) && (!g.Silent || chat.Mentioned) ? chat.Unread : 0);

        /// <summary>Whether messages are announced in the notification area.</summary>
        public static bool Notices
        {
            get => AppSettings.Get(NoticesKey) != "0";
            set => AppSettings.Set(NoticesKey, value ? null : "0");
        }

        /// <summary>Tells whether the chat with a friend or group is on screen.</summary>
        public static Func<string, bool> IsViewing { get; set; } = peer => false;

        /// <summary>The lists, the state or an avatar changed.</summary>
        public static event Action Changed;
        /// <summary>The messages of a chat changed.</summary>
        public static event Action<string> ChatChanged;
        public static event Action<FriendNotice> Noticed;

        public static Chat ChatWith(string peer) => Chats.TryGetValue(peer, out var chat) ? chat : Chats[peer] = new Chat();

        public static Person Find(string id) => Friends.FirstOrDefault(f => f.Id == id);

        // ======================== Connection ========================

        /// <summary>Connects now when signed in, and follows later sign-ins and sign-outs.</summary>
        public static void Start()
        {
            if (!IsAvailable || _dispatcher != null)
                return;
            _dispatcher = Dispatcher.CurrentDispatcher;
            _refresh = new DispatcherTimer { Interval = TimeSpan.FromSeconds(60) };
            _refresh.Tick += (sender, e) => _ = RefreshAsync();
            _avatarTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(120) };
            _avatarTimer.Tick += (sender, e) => LoadAvatars();
            _gameTimer = new DispatcherTimer(DispatcherPriority.Background) { Interval = TimeSpan.FromSeconds(60) };
            _gameTimer.Tick += (sender, e) => DetectGame();
            _saveTimer = new DispatcherTimer(DispatcherPriority.Background) { Interval = TimeSpan.FromSeconds(1) };
            _saveTimer.Tick += (sender, e) => SaveLists();
            Changed += () => _saveTimer.Start();
            AccountService.SessionChanged += () => _dispatcher.BeginInvoke(new Action(Restart));
            NetworkChange.NetworkAddressChanged += (sender, e) => _dispatcher.BeginInvoke(new Action(Retry));
            Restart();
        }

        public static void Stop()
        {
            _run?.Cancel();
            SaveLists();
            ChatStore.Flush();
        }

        /// <summary>Connects again at once when waiting between two attempts.</summary>
        public static void Retry()
        {
            _wake?.TrySetResult(true);
        }

        private static void SetState(FriendsState state)
        {
            if (State == state)
                return;
            State = state;
            Changed?.Invoke();
        }

        private static void Restart()
        {
            _run?.Cancel();
            _run = new CancellationTokenSource();
            SaveLists();
            Forget();
            string token = AccountService.ReadToken();
            State = token == null ? FriendsState.SignedOut : FriendsState.Connecting;
            Changed?.Invoke();
            if (token != null)
                _ = BeginAsync(token, _run.Token);
        }

        /// <summary>Empties the lists and chats in memory; what is saved stays.</summary>
        private static void Forget()
        {
            ResetCommunity();
            ResetInteractions();
            Me = null;
            Handle = null;
            Friends = Requests = Blocked = Array.Empty<Person>();
            Groups = Invites = Array.Empty<Group>();
            JoinRequests = Array.Empty<JoinRequest>();
            Applied = new HashSet<string>();
            Chats.Clear();
            Members.Clear();
            FreshMembers.Clear();
            Avatars.Clear();
            WantedAvatars.Clear();
            FormerGroups.Clear();
            LeftGroups.Clear();
            SavedPosts = null;
            _newestSeen = 0;
            _everSynced = false;
            _store = null;
            _token = null;
            _people = _groups = null;
            ChatStore.Close();
        }

        /// <summary>Shows what is saved on this computer, then connects.</summary>
        private static async Task BeginAsync(string token, CancellationToken cancellation)
        {
            var store = await ChatStore.OpenAsync(token, AccountService.SessionUser);
            var saved = store == null ? null : await store.ReadListsAsync();
            if (cancellation.IsCancellationRequested)
                return;
            _token = token;
            _store = store;
            if (saved != null)
                Restore(saved);
            await RunAsync(token, cancellation);
        }

        private static async Task RunAsync(string token, CancellationToken cancellation)
        {
            int failures = 0;
            while (!cancellation.IsCancellationRequested)
            {
                SetState(FriendsState.Connecting);
                var started = DateTime.UtcNow;
                int code = 0;
                try
                {
                    code = await ConnectAsync(token, cancellation);
                }
                catch (PlatformNotSupportedException)
                {
                    SetState(FriendsState.Unsupported);
                    return;
                }
                catch (Exception ex) when (ex is WebSocketException || ex is OperationCanceledException || ex is IOException
                                           || ex is ObjectDisposedException || ex is InvalidOperationException || ex is System.Net.WebException)
                {
                }
                foreach (var waiting in Waiting.Values.ToList())
                    waiting.TrySetResult(Problem("network"));
                if (cancellation.IsCancellationRequested)
                    return;
                _gameTimer.Stop();
                if (code == Expired || code == Banned)
                {
                    if (code == Expired)
                    {
                        SaveLists();
                        Forget();
                    }
                    SetState(code == Expired ? FriendsState.SignedOut : FriendsState.Banned);
                    return;
                }

                SetState(FriendsState.Connecting);
                failures = DateTime.UtcNow - started > TimeSpan.FromMinutes(2) ? 0 : failures + 1;
                double seconds = code == Limited || code == Replaced ? 60 : Math.Min(300, Math.Pow(2, Math.Min(failures, 9)));
                _wake = new TaskCompletionSource<bool>();
                using (cancellation.Register(() => _wake.TrySetResult(true)))
                    await Task.WhenAny(_wake.Task, Task.Delay(TimeSpan.FromSeconds(seconds * (0.8 + Jitter.NextDouble() * 0.4))));
            }
        }

        /// <summary>Runs one connection until it ends; returns the close code, or 0 when there was none.</summary>
        private static async Task<int> ConnectAsync(string token, CancellationToken cancellation)
        {
            using (var socket = new ClientWebSocket())
            using (var ended = CancellationTokenSource.CreateLinkedTokenSource(cancellation))
            {
                socket.Options.SetRequestHeader("Authorization", "Bearer " + token);
                socket.Options.SetRequestHeader("X-Campfire-Install", LinkSettings.LobbyId);
                using (var connecting = CancellationTokenSource.CreateLinkedTokenSource(cancellation))
                {
                    connecting.CancelAfter(TimeSpan.FromSeconds(20));
                    await Relay.WaitForSelectionAsync(connecting.Token);
                    var route = Relay.Configure(socket);
                    try
                    {
                        await socket.ConnectAsync(new Uri("ws" + OnlineService.BaseUrl.Substring(4) + "/v1/friends/connect"), connecting.Token);
                    }
                    catch (Exception ex)
                    {
                        if (!cancellation.IsCancellationRequested) await Relay.SocketFailedAsync(route, ex);
                        throw;
                    }
                }
                _socket = socket;
                _heard = DateTime.UtcNow;
                try
                {
                    _ = SyncAsync(socket);
                    _ = PingAsync(socket, ended.Token);
                    var buffer = new byte[16384];
                    using (var message = new MemoryStream())
                    {
                        while (true)
                        {
                            var part = await socket.ReceiveAsync(new ArraySegment<byte>(buffer), cancellation);
                            _heard = DateTime.UtcNow;
                            if (part.MessageType == WebSocketMessageType.Close)
                                return (int)(part.CloseStatus ?? 0);
                            message.Write(buffer, 0, part.Count);
                            if (!part.EndOfMessage)
                                continue;
                            string text = Encoding.UTF8.GetString(message.ToArray());
                            message.SetLength(0);
                            if (text != "pong" && Json.TryParse(text) is Dictionary<string, object> body)
                                Receive(body);
                        }
                    }
                }
                finally
                {
                    ended.Cancel();
                    if (_socket == socket)
                        _socket = null;
                    foreach (var chat in Chats.Values)
                    {
                        chat.IsUnbroken = chat.Loaded = false;
                        chat.Arrived.Clear();
                    }
                }
            }
        }

        private static async Task PingAsync(ClientWebSocket socket, CancellationToken cancellation)
        {
            try
            {
                while (true)
                {
                    await Task.Delay(PingInterval, cancellation);
                    var asked = DateTime.UtcNow;
                    await SendAsync(socket, "ping");
                    await Task.Delay(PongTimeout, cancellation);
                    if (_heard < asked)
                        socket.Abort();
                }
            }
            catch (Exception ex) when (ex is OperationCanceledException || ex is WebSocketException || ex is ObjectDisposedException
                                       || ex is InvalidOperationException || ex is IOException)
            {
            }
        }

        /// <summary>Checks a connection that left a request unanswered, and drops it when nothing comes back.</summary>
        private static async Task ProbeAsync(ClientWebSocket socket)
        {
            var asked = DateTime.UtcNow;
            try
            {
                await SendAsync(socket, "ping");
                await Task.Delay(ProbeTimeout);
                if (_socket == socket && _heard < asked)
                    socket.Abort();
            }
            catch (Exception ex) when (ex is OperationCanceledException || ex is WebSocketException || ex is ObjectDisposedException
                                       || ex is InvalidOperationException || ex is IOException)
            {
                socket.Abort();
            }
        }

        private static async Task SendAsync(ClientWebSocket socket, string text)
        {
            await Sending.WaitAsync();
            try
            {
                using (var limit = new CancellationTokenSource(ReplyTimeout))
                    await socket.SendAsync(new ArraySegment<byte>(Encoding.UTF8.GetBytes(text)), WebSocketMessageType.Text, true, limit.Token);
            }
            finally
            {
                Sending.Release();
            }
        }

        private static Dictionary<string, object> Problem(string error) => new Dictionary<string, object> { ["error"] = error };

        /// <summary>The error code of an answer, or <c>null</c> when it succeeded.</summary>
        public static string ErrorOf(Dictionary<string, object> answer) => answer.TryGetValue("error", out var error) ? error as string : null;

        /// <summary>Sends one request and returns its answer; without a connection the error is "network".</summary>
        private static async Task<Dictionary<string, object>> RequestAsync(string op, Dictionary<string, object> fields = null)
        {
            var socket = _socket;
            if (socket == null || socket.State != WebSocketState.Open)
                return Problem("network");
            int id = ++_nextId;
            var body = new Dictionary<string, object>(fields ?? new Dictionary<string, object>()) { ["id"] = id, ["op"] = op };
            var answer = new TaskCompletionSource<Dictionary<string, object>>();
            Waiting[id] = answer;
            try
            {
                await SendAsync(socket, Json.Serialize(body));
                bool answered = await Task.WhenAny(answer.Task, Task.Delay(ReplyTimeout)) == answer.Task;
                if (!answered && _socket == socket)
                    _ = ProbeAsync(socket);
                return answered && _socket == socket ? answer.Task.Result : Problem("network");
            }
            catch (Exception ex) when (ex is WebSocketException || ex is OperationCanceledException || ex is ObjectDisposedException
                                       || ex is InvalidOperationException || ex is IOException)
            {
                return Problem("network");
            }
            finally
            {
                Waiting.Remove(id);
            }
        }

        private static void Receive(Dictionary<string, object> body)
        {
            try
            {
                if (body.TryGetValue("id", out var id) && id is double number)
                {
                    if (Waiting.TryGetValue((int)number, out var waiting))
                        waiting.TrySetResult(body);
                    return;
                }
                switch (body.TryGetValue("event", out var name) ? name as string : null)
                {
                    case "interactions":
                        UpdateInteractions(body);
                        Changed?.Invoke();
                        break;
                    case "message":
                        ReceiveMessage(body);
                        break;
                    case "read":
                        ChatWith((string)body["peer"]).Unread = 0;
                        Changed?.Invoke();
                        break;
                    case "reaction":
                        ReceiveReactions((string)body["peer"], body);
                        break;
                    case "group_reaction":
                        ReceiveReactions((string)body["group"], body);
                        break;
                    case "cleared":
                        Forget((string)body["peer"]);
                        break;
                    case "group_message":
                        ReceiveGroupMessage(body);
                        break;
                    case "group_read":
                        ReceiveGroupRead(body);
                        break;
                    case "group_cleared":
                        ForgetGroup((string)body["group"]);
                        break;
                    case "groups":
                        ReceiveGroupChange(body);
                        break;
                    case "forum_post":
                    case "forum_comment":
                        ReceiveForumNews(body);
                        break;
                    case "changed":
                        _ = RefreshAsync();
                        AnnounceChange(body);
                        break;
                }
            }
            catch (Exception ex) when (ex is KeyNotFoundException || ex is InvalidCastException || ex is FormatException || ex is NullReferenceException)
            {
                // A message in an unknown form is skipped.
            }
        }

        // ======================== Lists ========================

        private static Person[] People(Dictionary<string, object> answer, string key) =>
            ((object[])answer[key]).Select(row => new Person((Dictionary<string, object>)row)).ToArray();

        private static bool ReadLists(Dictionary<string, object> answer)
        {
            if (ErrorOf(answer) != null)
                return false;
            var me = (Dictionary<string, object>)answer["me"];
            Me = new Person(me);
            Handle = me["handle"] as string;
            Share = answer["share"] as string ?? "all";
            var before = Contacts.ToList();
            Friends = People(answer, "friends");
            Requests = People(answer, "requests");
            Blocked = People(answer, "blocked");
            ReadDirect(answer);
            foreach (var gone in before.Where(f => Contact(f.Id) == null && Blocked.All(b => b.Id != f.Id)))
            {
                Chats.Remove(gone.Id);
                _store?.Delete(gone.Id);
            }
            _people = answer;
            _readAt = DateTime.UtcNow;
            return true;
        }

        private static async Task SyncAsync(ClientWebSocket socket)
        {
            var answer = await RequestAsync("sync");
            if (!ReadLists(answer))
            {
                socket.Abort();
                return;
            }
            Community = answer.TryGetValue("communityVersion", out var version) && Convert.ToInt32(version) > 0;
            AccountService.SavedNickname = Me.Nickname;
            var chats = ((object[])answer["chats"]).Cast<Dictionary<string, object>>().ToDictionary(row => (string)row["peer"]);
            var talking = new HashSet<string>(chats.Keys.Concat(((object[])answer["groups"]).Cast<Dictionary<string, object>>()
                .Where(row => row["last"] is Dictionary<string, object>).Select(row => (string)row["id"])));
            foreach (var pair in Chats)
            {
                pair.Value.Loaded = false;
                pair.Value.Unread = 0;
                if (talking.Contains(pair.Key))
                    pair.Value.Last = null;
            }
            FreshMembers.Clear();
            ReadGroups(answer);

            // A chat missing on the service counts as cleared when it had messages after KeptSince.
            long recent = KeptSince.ToUnixTimeMilliseconds();
            var cleared = Chats.Where(pair => !talking.Contains(pair.Key) && !FormerGroups.ContainsKey(pair.Key) && !pair.Value.Position.IsRejoined
                && Math.Max(pair.Value.Last?.Id ?? 0, pair.Value.Position.Head) > recent).Select(pair => pair.Key).ToList();
            foreach (string peer in cleared)
            {
                var chat = Chats[peer];
                chat.Reset(Enumerable.Empty<ChatMessage>());
                chat.Last = null;
                chat.Position = new ChatPosition();
                chat.MoreSaved = chat.Hole = false;
            }
            foreach (var row in chats)
            {
                var chat = ChatWith(row.Key);
                chat.Unread = Convert.ToInt32(row.Value["unread"]);
                chat.Last = ChatMessage.Parse(row.Value["last"]);
            }
            foreach (var chat in Chats.Values)
                chat.IsUnbroken = chat.Position.IsKnown && (chat.Last?.Id ?? 0) == chat.Position.Head;
            _ = SaveSyncAsync(cleared, new HashSet<string>(Groups.Select(g => g.Id).Concat(Contacts.Concat(Blocked).Select(f => f.Id))));

            // Announces the newest message that arrived while there was no connection.
            var missed = Contacts.Select(f => (f.Id, Name: f.Nickname, Chat: ChatWith(f.Id)))
                .Concat(Groups.Select(g => (g.Id, g.Name, Chat: ChatWith(g.Id))).Where(c => c.Chat.Mentioned || !FindGroup(c.Id).Silent))
                .Where(c => c.Chat.Unread > 0 && c.Chat.Last?.Mine == false && c.Chat.Last.Id > _newestSeen)
                .OrderByDescending(c => c.Chat.Last.Id)
                .ToList();
            _newestSeen = Chats.Values.Where(c => c.Last != null).Select(c => c.Last.Id).DefaultIfEmpty(_newestSeen).Max();
            State = FriendsState.Online;
            ReportWatch(true);
            UpdateInteractions(answer.TryGetValue("interactions", out var counts) ? counts as Dictionary<string, object> : null);
            Changed?.Invoke();
            foreach (string peer in Chats.Keys.ToList())
                ChatChanged?.Invoke(peer);
            if (missed.Count > 0 && !IsViewing(missed[0].Id))
            {
                var last = missed[0].Chat.Last;
                Announce(missed[0].Id, missed[0].Name, last.By == null ? last.Text : Preview(last, missed[0].Chat.Mentioned));
            }
            if (!_everSynced && Requests.Count > 0 && missed.Count == 0)
                Announce(null, Localization.Text.Get("Friends.Requests"), Localization.Text.Format("Friends.Notice.Request", Requests[0].Nickname));
            else if (!_everSynced && Invites.Count > 0 && missed.Count == 0)
                Announce(null, Localization.Text.Get("Groups.Invites"), Localization.Text.Format("Groups.Notice.Invite", Invites[0].Sender, Invites[0].Name));
            else if (!_everSynced && JoinRequests.Count > 0 && missed.Count == 0)
                Announce(null, Localization.Text.Get("Groups.JoinRequests"),
                    Localization.Text.Format("Groups.Notice.JoinRequest", JoinRequests[0].Person.Nickname, JoinRequests[0].GroupName));
            _everSynced = true;

            _reported = null;
            _gameTimer.Start();
            DetectGame();
        }

        /// <summary>Loads the friend list again.</summary>
        public static async Task RefreshAsync()
        {
            if (State != FriendsState.Online || !ReadLists(await RequestAsync("friends")))
                return;
            AccountService.SavedNickname = Me.Nickname;
            Changed?.Invoke();
        }

        /// <summary>When the friend list was last read from the service.</summary>
        private static DateTime _readAt;

        /// <summary>Keeps the friend list fresh while it is on screen in the active window.</summary>
        public static bool Watching
        {
            get => _refresh?.IsEnabled == true;
            set
            {
                if (_refresh == null || value == _refresh.IsEnabled)
                    return;
                _refresh.IsEnabled = value;
                if (!value)
                    return;
                Retry();
                if (DateTime.UtcNow - _readAt >= _refresh.Interval)
                    _ = RefreshAsync();
            }
        }

        // ======================== Relations ========================

        /// <summary>Looks for a user by account ID.</summary>
        public static async Task<(string Error, Person User, string Relation)> SearchAsync(string handle)
        {
            var answer = await RequestAsync("search", new Dictionary<string, object> { ["handle"] = handle });
            string error = ErrorOf(answer);
            return error != null ? (error, null, null) : (null, new Person((Dictionary<string, object>)answer["user"]), (string)answer["relation"]);
        }

        /// <summary>Keeps a chat at the top of the list, or lets it go; returns the error, or <c>null</c>.</summary>
        public static async Task<string> PinAsync(string peer, bool pinned)
        {
            if (FindGroup(peer) != null)
                return await GroupActAsync("pin", peer, "pinned", pinned);
            string error = ErrorOf(await RequestAsync("pin", new Dictionary<string, object> { ["user"] = peer, ["pinned"] = pinned }));
            await RefreshAsync();
            return error;
        }

        /// <summary>Runs "accept", "decline", "remove", "block" or "unblock"; returns the error, or <c>null</c>.</summary>
        public static async Task<string> ActAsync(string action, string user)
        {
            bool answering = action == "accept" || action == "decline";
            string error = answering
                ? await AnswerRequestAsync(action, user)
                : ErrorOf(await RequestAsync(action, new Dictionary<string, object> { ["user"] = user }));
            if (error == null && action == "remove")
                Forget(user);
            await RefreshAsync();
            // an accept that already took effect answers "request_gone"
            if (action == "accept" && error == "request_gone" && Friends.Any(friend => friend.Id == user))
                return null;
            return error;
        }

        /// <summary>Sends "accept" or "decline" over a checked connection, up to two times.</summary>
        private static async Task<string> AnswerRequestAsync(string action, string user)
        {
            string error = "network";
            for (int attempt = 0; attempt < 2 && error == "network"; attempt++)
            {
                if (!await ReconnectedAsync())
                    return "network";
                error = ErrorOf(await RequestAsync(action, new Dictionary<string, object> { ["user"] = user }));
            }
            return error;
        }

        /// <summary>Waits for a connection that answers, replacing one that does not.</summary>
        private static async Task<bool> ReconnectedAsync()
        {
            var old = _socket;
            if (old != null)
            {
                if (await AnswersAsync(old))
                    return true;
                old.Abort();
            }
            var until = DateTime.UtcNow + ReconnectTimeout;
            while (old != null && _socket == old && DateTime.UtcNow < until)
                await Task.Delay(PollInterval);
            await Task.Delay(PollInterval);
            Retry();
            while ((_socket == null || _socket == old) && DateTime.UtcNow < until)
                await Task.Delay(PollInterval);
            return _socket != null && _socket != old;
        }

        /// <summary>Pings a connection and tells whether anything came back.</summary>
        private static async Task<bool> AnswersAsync(ClientWebSocket socket)
        {
            var asked = DateTime.UtcNow;
            try
            {
                await SendAsync(socket, "ping");
            }
            catch (Exception ex) when (ex is WebSocketException || ex is OperationCanceledException || ex is ObjectDisposedException
                                       || ex is InvalidOperationException || ex is IOException)
            {
                return false;
            }
            while (DateTime.UtcNow - asked < ProbeTimeout)
            {
                if (_heard >= asked)
                    return _socket == socket;
                await Task.Delay(PollInterval);
            }
            return false;
        }

        /// <summary>Asks someone to become a friend; returns the error, or the new relation.</summary>
        public static async Task<(string Error, string Relation)> AddAsync(string user, string note)
        {
            var answer = await RequestAsync("request", new Dictionary<string, object> { ["user"] = user, ["note"] = note });
            string error = ErrorOf(answer);
            if (error != null)
                return (error, null);
            string relation = (string)answer["relation"];
            if (relation == "friend")
                await RefreshAsync();
            return (null, relation);
        }

        public static async Task<string> SetShareAsync(string share)
        {
            string error = ErrorOf(await RequestAsync("share", new Dictionary<string, object> { ["share"] = share }));
            if (error == null)
            {
                Share = share;
                _reported = null;
                DetectGame();
            }
            Changed?.Invoke();
            return error;
        }

        // ======================== Chats ========================

        private static void Forget(string peer)
        {
            _store?.Clear(peer);
            Chats[peer] = new Chat { Loaded = true, Restored = true };
            Changed?.Invoke();
            ChatChanged?.Invoke(peer);
        }

        private static void ReceiveMessage(Dictionary<string, object> body)
        {
            string peer = (string)body["peer"];
            if (Community && (Contact(peer) == null || _startingChat?.Id == peer)) _ = RefreshAsync();
            var message = ChatMessage.Parse(body["message"]);
            var chat = ChatWith(peer);
            Keep(peer, chat, message);
            chat.Unread = Convert.ToInt32(body["unread"]);
            _newestSeen = Math.Max(_newestSeen, message.Id);
            ChatChanged?.Invoke(peer);
            if (!message.Mine)
            {
                if (IsViewing(peer))
                    _ = ReadAsync(peer);
                else
                    Announce(peer, body.TryGetValue("nickname", out var nickname) ? nickname as string : Find(peer)?.Nickname, message.Text);
            }
            Changed?.Invoke();
        }

        /// <summary>
        /// Shows the saved messages, then loads what is new on the service; with <paramref name="older"/>, the messages before
        /// those already loaded.
        /// </summary>
        public static async Task<string> LoadAsync(string peer, bool older = false)
        {
            var chat = ChatWith(peer);
            bool former = FindGroup(peer)?.Former == true;
            if (!chat.Restored)
            {
                var page = _store == null ? null : await _store.ReadAsync(peer, through: former);
                if (ChatWith(peer) != chat)
                    return null;
                Restore(peer, chat, page);
            }
            if (former && !older)
            {
                chat.Loaded = true;
                return null;
            }
            return older ? await LoadOlderAsync(peer, chat) : State == FriendsState.Online && !chat.Loaded ? await LoadNewestAsync(peer, chat) : null;
        }

        private static List<ChatMessage> ParseMessages(Dictionary<string, object> answer, bool isGroup) =>
            ((object[])answer["messages"]).Select(isGroup ? ParseGroupMessage : (Func<object, ChatMessage>)ChatMessage.Parse).ToList();

        private static async Task<string> LoadNewestAsync(string peer, Chat chat)
        {
            bool isGroup = FindGroup(peer) != null;
            var fields = new Dictionary<string, object> { [isGroup ? "group" : "user"] = peer };
            var known = chat.Position;
            bool resume = known.IsKnown && known.Head > 0;
            if (resume)
                (fields["after"], fields["base"], fields["since"]) = (known.Head, known.Base, known.Since);
            var socket = _socket;
            var answer = await RequestAsync(isGroup ? "group.history" : "history", fields);
            string error = ErrorOf(answer);
            if (error != null || ChatWith(peer) != chat || _socket != socket)
                return error ?? "network";
            var fresh = ParseMessages(answer, isGroup);
            bool hasPosition = answer.TryGetValue("now", out var now) && answer["base"] is string;
            bool reset = resume && hasPosition && Is(answer, "reset"), more = Is(answer, "more");
            resume &= hasPosition && !reset && !Is(answer, "gap") && chat.Position == known;
            int waiting = chat.Pending.Count;
            long newest = fresh.Count == 0 ? 0 : fresh[fresh.Count - 1].Id;
            chat.Position = !hasPosition ? new ChatPosition() : new ChatPosition
            {
                Base = (string)answer["base"],
                Since = Convert.ToInt64(now),
                Head = chat.Arrived.Concat(new[] { resume ? known.Head : 0, newest }).Max(),
            };
            chat.IsUnbroken = hasPosition;
            chat.Loaded = true;
            if (resume)
            {
                _store?.Append(peer, fresh, chat.Position, known.Head);
                chat.Reset(Union(chat.Sent, fresh));
            }
            else
            {
                long first = fresh.Count == 0 ? long.MaxValue : fresh[0].Id;
                var (joined, older) = _store != null ? await _store.MergeAsync(peer, fresh, more, chat.Position, replace: reset)
                    : (chat.Sent.Any(m => m.Id < first) && chat.Sent.Any(m => m.Id >= first && m.Id <= newest), false);
                if (ChatWith(peer) != chat || _socket != socket)
                    return "network";
                bool whole = !reset && (joined || !more);
                var before = chat.Sent.Where(m => whole || (m.Id > newest && chat.Arrived.Contains(m.Id))).ToList();
                if (!whole || before.All(m => m.Id >= first))
                {
                    chat.Hole = more && !joined;
                    chat.MoreSaved = !chat.Hole && older;
                }
                chat.Reset(Union(before, fresh));
            }
            if (resume && answer.TryGetValue("changes", out var changes) && changes is object[] rows)
            {
                var list = rows.Cast<Dictionary<string, object>>().Select(row => (Id: Convert.ToInt64(row["message"]), Reactions: Reaction.Parse(row))).ToList();
                foreach (var change in list)
                {
                    var message = SentMessage(peer, change.Id);
                    if (message != null)
                        message.Reactions = change.Reactions;
                }
                _store?.SetReactions(peer, list);
            }
            if (chat.Pending.Count != waiting)
                _store?.SavePending(peer, chat.Pending);
            ChatChanged?.Invoke(peer);
            return null;
        }

        private static bool Is(Dictionary<string, object> answer, string name) => answer.TryGetValue(name, out var value) && true.Equals(value);

        /// <summary>Both lists in order; for a message in both, the one of <paramref name="second"/>.</summary>
        private static List<ChatMessage> Union(IEnumerable<ChatMessage> first, IReadOnlyCollection<ChatMessage> second)
        {
            var ids = new HashSet<long>(second.Select(m => m.Id));
            return first.Where(m => !ids.Contains(m.Id)).Concat(second).OrderBy(m => m.Id).ToList();
        }

        /// <summary>Loads the messages before the first loaded one, from this computer or, at a hole, from the service.</summary>
        private static async Task<string> LoadOlderAsync(string peer, Chat chat)
        {
            var first = chat.Sent.FirstOrDefault();
            var group = FindGroup(peer);
            bool former = group?.Former == true;
            List<ChatMessage> messages = null;
            while (first != null && chat.More && (messages == null || messages.Count == 0))
            {
                if ((!chat.Hole || former) && _store != null)
                {
                    var page = await _store.ReadAsync(peer, first.Id, former);
                    if (ChatWith(peer) != chat || chat.Sent.FirstOrDefault() != first)
                        return null;
                    messages = page.Messages;
                    chat.MoreSaved = page.More;
                    chat.Hole = page.Hole;
                    continue;
                }
                if (!chat.Loaded || former)
                    return null;
                var answer = await RequestAsync(group != null ? "group.history" : "history",
                    new Dictionary<string, object> { [group != null ? "group" : "user"] = peer, ["before"] = first.Id });
                string error = ErrorOf(answer);
                if (error != null || ChatWith(peer) != chat || chat.Sent.FirstOrDefault() != first)
                    return error;
                messages = ParseMessages(answer, group != null);
                bool more = Is(answer, "more") && messages.Count > 0;
                var (joined, older) = _store == null ? (false, false) : await _store.MergeAsync(peer, messages, more, chat.Position, first.Id);
                if (ChatWith(peer) != chat || chat.Sent.FirstOrDefault() != first)
                    return null;
                chat.Hole = more && !joined;
                chat.MoreSaved = !chat.Hole && older;
            }
            if (messages == null || messages.Count == 0)
                return null;
            chat.Reset(Union(messages, chat.Sent.ToList()));
            ChatChanged?.Invoke(peer);
            return null;
        }

        /// <summary>Marks a chat as read on every device.</summary>
        public static async Task ReadAsync(string peer)
        {
            var chat = ChatWith(peer);
            if (chat.Unread == 0)
                return;
            chat.Unread = 0;
            chat.Mentioned = false;
            var group = FindGroup(peer);
            bool isGroup = group != null;
            chat.Read = chat.Seq;
            Changed?.Invoke();
            if (group?.Former == true)
                return;
            if (isGroup)
                await RequestAsync("group.read", new Dictionary<string, object> { ["group"] = peer, ["seq"] = chat.Seq });
            else
                await RequestAsync("read", new Dictionary<string, object> { ["user"] = peer });
        }

        public static async Task<string> ClearAsync(string peer)
        {
            string error = ErrorOf(await RequestAsync("clear", new Dictionary<string, object> { ["user"] = peer }));
            if (error == null)
                Forget(peer);
            return error;
        }

        /// <summary>Sends a message, or sends a failed one again.</summary>
        public static async Task SendAsync(string peer, string text, ChatMessage again = null, ChatMessage reply = null)
        {
            var message = again ?? new ChatMessage { Reply = reply, Key = Guid.NewGuid().ToString("N"), Mine = true, Text = text };
            var chat = ChatWith(peer);
            message.Id = Math.Max(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), (chat.Last?.Id ?? 0) + 1);
            bool isGroup = FindGroup(peer) != null;
            if (isGroup)
                (message.By, message.Name) = (Me.Id, Me.Nickname);
            message.State = SendState.Sending;
            message.Error = null;
            message.Blocked = Array.Empty<string>();
            chat.Add(message);
            _store?.SavePending(peer, chat.Pending);
            ChatChanged?.Invoke(peer);
            var fields = new Dictionary<string, object> { [isGroup ? "group" : "user"] = peer, ["key"] = message.Key };
            if (message.Type == "room")
                fields["room"] = new Dictionary<string, object> { ["name"] = message.Text, ["code"] = message.Extra };
            else
                fields["text"] = message.Text;
            if (isGroup)
                fields["at"] = MentionedIn(peer, message.Text);
            if (isGroup && message.Reply != null) fields["replyTo"] = message.Reply.Id;
            var answer = await RequestAsync(isGroup ? "group.send" : "send", fields);
            message.Error = ErrorOf(answer);
            message.Blocked = BlockedWords.Of(answer);
            if (message.Error == null)
            {
                var sent = isGroup ? ParseGroupMessage(answer["message"]) : ChatMessage.Parse(answer["message"]);
                Keep(peer, chat, sent);
                if (!isGroup && _startingChat?.Id == peer) _ = RefreshAsync();
                chat.Seq = Math.Max(chat.Seq, sent.Seq);
                chat.Read = Math.Max(chat.Read, sent.Seq);
                if (again == null)
                    Stickers.CountUsed(message.Text);
                Changed?.Invoke();
            }
            else if (message.State == SendState.Sending)
            {
                message.State = SendState.Failed;
                _store?.SavePending(peer, chat.Pending);
            }
            ChatChanged?.Invoke(peer);
        }

        // ======================== Reactions ========================

        private static ChatMessage SentMessage(string peer, long id) =>
            ChatWith(peer).Messages.FirstOrDefault(m => m.Id == id && m.State == SendState.Sent);

        private static void SetReactions(string peer, long id, IReadOnlyList<Reaction> reactions)
        {
            var message = SentMessage(peer, id);
            if (message == null)
                return;
            message.Reactions = reactions;
            ChatChanged?.Invoke(peer);
        }

        private static void ReceiveReactions(string peer, Dictionary<string, object> body) =>
            KeepReactions(peer, Convert.ToInt64(body["message"]), Reaction.Parse(body));

        /// <summary>Shows the reactions confirmed by the service and saves them.</summary>
        private static void KeepReactions(string peer, long id, IReadOnlyList<Reaction> reactions)
        {
            SetReactions(peer, id, reactions);
            _store?.SetReactions(peer, new[] { (id, reactions) });
        }

        /// <summary>Reacts to a message with a sticker, or takes the same reaction back; returns the error, or <c>null</c>.</summary>
        public static async Task<string> ReactAsync(string peer, long id, string name)
        {
            var message = SentMessage(peer, id);
            if (message == null || Me == null)
                return null;
            var before = message.Reactions;
            bool own = before.Any(r => r.Name == name && r.Users.Contains(Me.Id));
            SetReactions(peer, id, Reaction.Toggle(before, Me.Id, name));
            bool isGroup = FindGroup(peer) != null;
            var answer = await RequestAsync(isGroup ? "group.react" : "react", new Dictionary<string, object>
            {
                [isGroup ? "group" : "user"] = peer,
                ["message"] = id,
                ["name"] = own ? "" : name,
            });
            string error = ErrorOf(answer);
            if (error == null)
                KeepReactions(peer, id, Reaction.Parse(answer));
            else
                SetReactions(peer, id, before);
            return error;
        }

        // ======================== Notifications ========================

        private static void Announce(string peer, string title, string text)
        {
            if (Notices)
                Noticed?.Invoke(new FriendNotice { Peer = peer, Title = title ?? "Campfire", Text = text.Replace('\n', ' ') });
        }

        private static void AnnounceChange(Dictionary<string, object> body)
        {
            if (!body.TryGetValue("kind", out var kind) || !body.TryGetValue("nickname", out var nickname))
                return;
            bool accepted = (string)kind == "accepted";
            Announce(accepted ? (string)body["user"] : null, Localization.Text.Get(accepted ? "Friends.Title" : "Friends.Requests"),
                Localization.Text.Format(accepted ? "Friends.Notice.Accepted" : "Friends.Notice.Request", nickname));
        }

        // ======================== Avatars ========================

        public static ImageSource Avatar(Person person) => person == null ? null : Avatar(person.Id, person.AvatarTag);

        /// <summary>The avatar of a user or group, or <c>null</c> while it is loading and for the default one.</summary>
        public static ImageSource Avatar(string id, string tag)
        {
            if (tag.Length == 0)
                return null;
            bool known = Avatars.TryGetValue(id, out var avatar);
            if (!known || avatar.Tag != tag)
            {
                WantedAvatars[id] = tag;
                _avatarTimer?.Start();
            }
            return avatar.Image;
        }

        private static async void LoadAvatars()
        {
            _avatarTimer.Stop();
            var wanted = WantedAvatars.Take(20).ToList();
            if (wanted.Count == 0)
                return;
            foreach (var pair in wanted)
                WantedAvatars.Remove(pair.Key);
            var answer = await RequestAsync("avatars", new Dictionary<string, object> { ["users"] = wanted.Select(pair => pair.Key).ToArray() });
            if (ErrorOf(answer) != null)
                return;
            // Users without an answer keep the default picture.
            foreach (var pair in wanted)
                Avatars[pair.Key] = (pair.Value, null);
            foreach (var row in ((object[])answer["avatars"]).Cast<Dictionary<string, object>>())
                Avatars[(string)row["id"]] = (row["tag"] as string, Decode(row["avatar"] as string));
            _store?.SaveAvatars(((object[])answer["avatars"]).Cast<Dictionary<string, object>>()
                .Select(row => ((string)row["id"], row["tag"] as string ?? "", row["avatar"] as string)).ToList());
            Changed?.Invoke();
            if (WantedAvatars.Count > 0)
                _avatarTimer.Start();
        }

        private static ImageSource Decode(string data)
        {
            if (string.IsNullOrEmpty(data))
                return null;
            try
            {
                using (var stream = new MemoryStream(Convert.FromBase64String(data)))
                {
                    var image = new BitmapImage();
                    image.BeginInit();
                    image.CacheOption = BitmapCacheOption.OnLoad;
                    image.StreamSource = stream;
                    image.DecodePixelWidth = 128;
                    image.EndInit();
                    image.Freeze();
                    return image;
                }
            }
            catch (Exception ex) when (ex is FormatException || ex is NotSupportedException || ex is IOException || ex is ArgumentException || ex is InvalidOperationException)
            {
                return null;
            }
        }

        // ======================== Own activity ========================

        private static (string Kind, string Detail) _room = ("", ""), _game = ("", "");
        private static string _reported;
        private static DateTime _reportedAt;
        private static bool _detecting;

        /// <summary>Sets the room the user is in: "host" or "guest" with its name, or an empty kind.</summary>
        public static void SetRoom(string kind, string name)
        {
            _room = (kind, name ?? "");
            _ = ReportAsync();
        }

        /// <summary>Looks for a running game and reports the result to the service.</summary>
        private static async void DetectGame()
        {
            if (_detecting)
                return;
            _detecting = true;
            try
            {
                string version = Share == "all" && LinkSettings.ReadGameAccount ? await Task.Run(() => FindGameVersion()) : null;
                _game = version == null ? ("", "") : ("game", version);
                await ReportAsync();
            }
            finally
            {
                _detecting = false;
            }
        }

        /// <summary>The Minecraft version of the running game, empty when it is unknown, or <c>null</c> without a game.</summary>
        private static string FindGameVersion()
        {
            foreach (var process in Process.GetProcesses())
            {
                using (process)
                {
                    if (!process.ProcessName.StartsWith("java", StringComparison.OrdinalIgnoreCase))
                        continue;
                    try
                    {
                        string line = GameAccount.ReadCommandLine(process.Id);
                        if (line == null || line.IndexOf("--username", StringComparison.Ordinal) < 0)
                            continue;
                        var arguments = GameAccount.Split(line);
                        int at = arguments.IndexOf("--version");
                        return at < 0 || at + 1 >= arguments.Count ? "" : Regex.Match(arguments[at + 1], @"\d{1,2}(\.\d{1,2}){1,2}").Value;
                    }
                    catch (Exception ex) when (ex is ArgumentException || ex is InvalidOperationException || ex is System.ComponentModel.Win32Exception)
                    {
                    }
                }
            }
            return null;
        }

        private static async Task ReportAsync()
        {
            if (State != FriendsState.Online)
                return;
            var (kind, detail) = Share != "all" ? ("", "") : _room.Kind.Length > 0 ? _room : _game;
            string report = kind + "\n" + detail;
            if (report == _reported && DateTime.UtcNow - _reportedAt < ActivityInterval)
                return;
            _reported = report;
            _reportedAt = DateTime.UtcNow;
            if (ErrorOf(await RequestAsync("activity", new Dictionary<string, object> { ["kind"] = kind, ["detail"] = detail })) != null)
                _reported = null;
        }
    }
}
