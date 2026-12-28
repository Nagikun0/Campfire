using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace Campfire.Online
{
    internal enum GroupRole
    {
        Member,
        Admin,
        Owner,
    }

    /// <summary>A group chat the user belongs to, is invited to, or sees on a post.</summary>
    internal sealed class Group
    {
        public const int NameLimit = 20;

        public string Id { get; }
        public string Name { get; }
        /// <summary>Changes with the avatar; empty for the default one.</summary>
        public string AvatarTag { get; }
        public int Size { get; }
        public GroupRole Role { get; }
        /// <summary>Whether only mentions are announced.</summary>
        public bool Silent { get; }
        public DateTime MutedUntil { get; }
        /// <summary>Whether only the owner and the admins may write.</summary>
        public bool AllMuted { get; }
        /// <summary>Whether people who join from a post need approval.</summary>
        public bool Approval { get; }
        public bool Searchable { get; }
        /// <summary>The group number shown to members.</summary>
        public long Number { get; }
        /// <summary>Whether this is the official group, which everyone belongs to.</summary>
        public bool Official { get; }
        public bool Pinned { get; }
        /// <summary>When the user joined, in Unix milliseconds.</summary>
        public long Joined { get; }
        /// <summary>Whether the user is no longer in the group and only its saved chat remains.</summary>
        public bool Former { get; }
        /// <summary>Who sent the invite; <c>null</c> for groups the user belongs to.</summary>
        public string Sender { get; }

        public string Alias { get; }
        public string Announcement { get; }
        public long AnnouncementVersion { get; }
        public bool CanViewMembers => !Former && (!Official || Role != GroupRole.Member);
        public bool IsMuted => MutedUntil > DateTime.Now;
        /// <summary>Whether the mute of everyone applies to the user.</summary>
        public bool IsSilenced => AllMuted && Role == GroupRole.Member;

        public Group(Dictionary<string, object> row, bool former = false)
        {
            Former = former;
            Alias = row.TryGetValue("alias", out var alias) ? alias as string ?? "" : "";
            Announcement = row.TryGetValue("announcement", out var notice) ? notice as string ?? "" : "";
            AnnouncementVersion = row.TryGetValue("announcementVersion", out var version) ? Convert.ToInt64(version) : 0;
            Id = (string)row["id"];
            Name = (string)row["name"];
            AvatarTag = row["avatar"] as string ?? "";
            Size = Convert.ToInt32(row["size"]);
            Official = row.TryGetValue("official", out var official) && true.Equals(official);
            Sender = row.TryGetValue("sender", out var sender) ? sender as string : null;
            Number = row.TryGetValue("number", out var number) ? Convert.ToInt64(number) : 0;
            Searchable = !row.TryGetValue("searchable", out var searchable) || true.Equals(searchable);
            Approval = !row.TryGetValue("approval", out var approval) || true.Equals(approval);
            if (!row.ContainsKey("role"))
                return;
            Role = former ? GroupRole.Member : (GroupRole)Convert.ToInt32(row["role"]);
            Silent = true.Equals(row["silent"]);
            MutedUntil = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["muted"])).LocalDateTime;
            Joined = Convert.ToInt64(row["joined"]) * 1000;
            AllMuted = row.TryGetValue("all_muted", out var all) && true.Equals(all);
            Pinned = row.TryGetValue("pinned", out var pinned) && true.Equals(pinned);
        }
    }

    /// <summary>Someone who asks to join a group the user manages.</summary>
    internal sealed class JoinRequest
    {
        public string Group { get; }
        public string GroupName { get; }
        public Person Person { get; }
        public string Key => Group + Person.Id;

        public JoinRequest(Dictionary<string, object> row)
        {
            Group = (string)row["group"];
            GroupName = (string)row["name"];
            Person = new Person((Dictionary<string, object>)row["user"]);
        }
    }

    internal sealed class GroupMember
    {
        public Person Person { get; }
        public GroupRole Role { get; }
        public bool IsMuted { get; }

        public GroupMember(Dictionary<string, object> row)
        {
            Person = new Person(row);
            Role = (GroupRole)Convert.ToInt32(row["role"]);
            IsMuted = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["muted"])) > DateTimeOffset.Now;
        }
    }

    internal static partial class FriendService
    {
        private static readonly Dictionary<string, IReadOnlyList<GroupMember>> Members = new Dictionary<string, IReadOnlyList<GroupMember>>();
        private static readonly HashSet<string> FreshMembers = new HashSet<string>();

        /// <summary>The groups of the user, then those the user is no longer in.</summary>
        public static IReadOnlyList<Group> Groups { get; private set; } = Array.Empty<Group>();
        /// <summary>The last known rows of the groups the user is no longer in.</summary>
        private static readonly Dictionary<string, Dictionary<string, object>> FormerGroups = new Dictionary<string, Dictionary<string, object>>();
        /// <summary>The groups the user left or disbanded.</summary>
        private static readonly HashSet<string> LeftGroups = new HashSet<string>();
        /// <summary>Groups the user is invited to.</summary>
        public static IReadOnlyList<Group> Invites { get; private set; } = Array.Empty<Group>();

        /// <summary>Groups the user may attach to a post.</summary>
        public static IEnumerable<Group> AttachableGroups => Groups.Where(g => !g.Official && !g.Former);

        /// <summary>Requests to join the groups the user manages.</summary>
        public static IReadOnlyList<JoinRequest> JoinRequests { get; private set; } = Array.Empty<JoinRequest>();
        /// <summary>The ids of the groups the user asked to join.</summary>
        public static ISet<string> Applied { get; private set; } = new HashSet<string>();
        /// <summary>Number of requests and invites that wait for an answer.</summary>
        public static int PendingRequests => Requests.Count + Invites.Count + JoinRequests.Count;

        public static Group FindGroup(string id) => Groups.FirstOrDefault(g => g.Id == id);

        /// <summary>The group with this id when the user is in it, otherwise <c>null</c>.</summary>
        public static Group JoinedGroup(string id) => Groups.FirstOrDefault(g => g.Id == id && !g.Former);

        /// <summary>The known members of a group, the owner first.</summary>
        public static IReadOnlyList<GroupMember> MembersOf(string group) =>
            Members.TryGetValue(group, out var members) ? members : Array.Empty<GroupMember>();

        // ======================== Lists ========================

        private static void ReadGroups(Dictionary<string, object> answer)
        {
            var rows = ((object[])answer["groups"]).Cast<Dictionary<string, object>>().ToList();
            var current = rows.Select(row => new Group(row)).ToList();
            var ids = new HashSet<string>(current.Select(g => g.Id));
            foreach (var gone in Groups.Where(g => !ids.Contains(g.Id)))
            {
                if (LeftGroups.Remove(gone.Id))
                {
                    FormerGroups.Remove(gone.Id);
                    Remove(gone.Id);
                }
                else if (!gone.Former)
                {
                    FormerGroups[gone.Id] = ((object[])_groups["groups"]).Cast<Dictionary<string, object>>().First(row => (string)row["id"] == gone.Id);
                }
            }
            foreach (var group in current)
            {
                if (group.Official && FindGroup(group.Id)?.Role != group.Role)
                {
                    FreshMembers.Remove(group.Id);
                    Members.Remove(group.Id);
                }
                if (FormerGroups.Remove(group.Id) || FindGroup(group.Id) is Group was && was.Joined != group.Joined)
                    Rejoin(group.Id);
            }
            Groups = current.Concat(FormerGroups.Values.Select(row => new Group(row, true))).ToArray();
            Invites = ((object[])answer["invites"]).Select(row => new Group((Dictionary<string, object>)row)).ToArray();
            JoinRequests = answer.TryGetValue("joins", out var joins)
                ? ((object[])joins).Select(row => new JoinRequest((Dictionary<string, object>)row)).ToArray()
                : Array.Empty<JoinRequest>();
            Applied = answer.TryGetValue("applied", out var applied) ? new HashSet<string>(((object[])applied).Cast<string>()) : new HashSet<string>();
            _groups = answer;
            foreach (var row in rows)
            {
                var chat = ChatWith((string)row["id"]);
                long read = Convert.ToInt64(row["read"]);
                if (read >= chat.Read)
                    chat.Mentioned = true.Equals(row["mentioned"]);
                chat.Read = Math.Max(chat.Read, read);
                chat.Seq = Math.Max(chat.Seq, Convert.ToInt64(row["seq"]));
                chat.CountUnread();
                if (row["last"] is Dictionary<string, object> last && (chat.Last == null || Convert.ToInt64(last["id"]) > chat.Last.Id))
                    chat.Last = ParseGroupMessage(last);
            }
        }

        private static void Remove(string group)
        {
            Chats.Remove(group);
            Members.Remove(group);
            _store?.Delete(group);
        }

        /// <summary>Keeps the messages from before the user came back; the service only knows the ones after that.</summary>
        private static void Rejoin(string group)
        {
            var chat = ChatWith(group);
            chat.Reset(Enumerable.Empty<ChatMessage>());
            chat.Position = new ChatPosition { Base = "" };
            chat.Restored = chat.Loaded = chat.IsUnbroken = chat.MoreSaved = chat.Hole = false;
            _store?.SavePosition(group, chat.Position);
        }

        /// <summary>Removes a group the user is no longer in, with its chat.</summary>
        public static void DeleteFormerGroup(string group)
        {
            if (!FormerGroups.Remove(group))
                return;
            Groups = Groups.Where(g => g.Id != group).ToArray();
            Remove(group);
            Changed?.Invoke();
        }

        private static ChatMessage ParseGroupMessage(object value)
        {
            var row = (Dictionary<string, object>)value;
            string by = (string)row["by"];
            return new ChatMessage
            {
                Id = Convert.ToInt64(row["id"]),
                Seq = Convert.ToInt64(row["seq"]),
                Key = (string)row["key"],
                Mine = by == Me?.Id,
                Reply = ChatMessage.ReadReply(row),
                By = by,
                Name = row["name"] is string name && name.Length > 0 ? name : Localization.Text.Get("Groups.DeletedUser"),
                Type = (string)row["type"],
                Text = (string)row["text"],
                Extra = (string)row["extra"],
                Reactions = Reaction.Parse(row),
            };
        }

        /// <summary>Loads the groups and invites again.</summary>
        public static async Task RefreshGroupsAsync()
        {
            var answer = await RequestAsync("groups");
            if (ErrorOf(answer) != null)
                return;
            ReadGroups(answer);
            Changed?.Invoke();
        }

        /// <summary>Loads the members of a group when they are not up to date.</summary>
        public static async Task LoadMembersAsync(string group)
        {
            if (State != FriendsState.Online || !FreshMembers.Add(group))
                return;
            var access = FindGroup(group)?.CanViewMembers;
            var answer = await RequestAsync("group.members", new Dictionary<string, object> { ["group"] = group });
            if (FindGroup(group)?.CanViewMembers != access)
                return;
            if (ErrorOf(answer) != null)
            {
                FreshMembers.Remove(group);
                return;
            }
            if (FindGroup(group)?.Official == false)
                _store?.SaveMembers(group, (object[])answer["members"]);
            Members[group] = ((object[])answer["members"]).Select(row => new GroupMember((Dictionary<string, object>)row)).ToArray();
            Changed?.Invoke();
        }

        // ======================== Events ========================

        private static void ReceiveGroupMessage(Dictionary<string, object> body)
        {
            string group = (string)body["group"];
            var message = ParseGroupMessage(body["message"]);
            var chat = ChatWith(group);
            Keep(group, chat, message);
            chat.Seq = Math.Max(chat.Seq, message.Seq);
            _newestSeen = Math.Max(_newestSeen, message.Id);
            if (message.IsNote)
            {
                FreshMembers.Remove(group);
                _ = RefreshGroupsAsync();
            }
            else if (message.Mine)
            {
                chat.Read = Math.Max(chat.Read, message.Seq);
                chat.Mentioned = false;
            }
            else
            {
                bool mentioned = ((object[])body["at"]).Contains(Me?.Id);
                chat.Mentioned |= mentioned;
                if (!IsViewing(group) && (mentioned || FindGroup(group)?.Silent != true))
                    Announce(group, (string)body["name"], Preview(message, mentioned));
            }
            chat.CountUnread();
            ChatChanged?.Invoke(group);
            if (IsViewing(group))
                _ = ReadAsync(group);
            Changed?.Invoke();
        }

        private static void ReceiveGroupChange(Dictionary<string, object> body)
        {
            FreshMembers.Remove((string)body["group"]);
            if (body.TryGetValue("kind", out var left) && left as string == "left")
                LeftGroups.Add((string)body["group"]);
            _ = RefreshGroupsAsync();
            string name = body.TryGetValue("name", out var value) ? value as string : null;
            switch (body.TryGetValue("kind", out var kind) ? kind as string : null)
            {
                case "invite":
                    Announce(null, Localization.Text.Get("Groups.Invites"), Localization.Text.Format("Groups.Notice.Invite", body["nickname"], name));
                    break;
                case "request":
                    Announce(null, Localization.Text.Get("Groups.JoinRequests"), Localization.Text.Format("Groups.Notice.JoinRequest", body["nickname"], name));
                    break;
                case "joined":
                    Announce((string)body["group"], Localization.Text.Get("Friends.Title"), Localization.Text.Format("Groups.Notice.Joined", name));
                    break;
                case "removed":
                    Announce("", Localization.Text.Get("Friends.Title"), Localization.Text.Format("Groups.Notice.Removed", name));
                    break;
                case "disbanded":
                    Announce("", Localization.Text.Get("Friends.Title"), Localization.Text.Format("Groups.Notice.Disbanded", name));
                    break;
                case "closed":
                    Announce("", Localization.Text.Get("Friends.Title"), Localization.Text.Format("Groups.Notice.Closed", name));
                    break;
            }
        }

        private static void ReceiveGroupRead(Dictionary<string, object> body)
        {
            var chat = ChatWith((string)body["group"]);
            chat.Read = Math.Max(chat.Read, Convert.ToInt64(body["read"]));
            chat.CountUnread();
            Changed?.Invoke();
        }

        private static void ForgetGroup(string group)
        {
            var old = ChatWith(group);
            _store?.Clear(group);
            Chats[group] = new Chat { Loaded = true, Restored = true, Seq = old.Seq, Read = old.Seq };
            Changed?.Invoke();
            ChatChanged?.Invoke(group);
        }

        /// <summary>A group message in one line, with its sender.</summary>
        public static string Preview(ChatMessage message, bool mentioned = false)
        {
            string text = message.Type == "room" ? Localization.Text.Format("Groups.RoomLine", RoomTitle(message)) : message.Text.Replace('\n', ' ');
            if (!message.Mine)
                text = Localization.Text.Format("Groups.Says", message.Name, text);
            return mentioned ? "[" + Localization.Text.Get("Groups.Mentioned") + "] " + text : text;
        }

        /// <summary>The name of a shared room.</summary>
        public static string RoomTitle(ChatMessage message) =>
            message.Text.Length > 0 ? message.Text : Localization.Text.Format("Groups.RoomOf", message.Name);

        // ======================== Actions ========================

        /// <summary>Creates a group and invites friends; returns the error, or the id of the group.</summary>
        public static async Task<(string Error, string Group)> CreateGroupAsync(string name, IEnumerable<string> users)
        {
            var answer = await RequestAsync("group.create", new Dictionary<string, object> { ["name"] = name, ["users"] = users.ToArray() });
            string error = ErrorOf(answer);
            if (error != null)
                return (error, null);
            await RefreshGroupsAsync();
            return (null, (string)answer["group"]);
        }

        /// <summary>
        /// Runs "invite", "accept", "decline", "join", "approve", "refuse", "approval", "rename", "avatar", "role", "owner", "kick", "mute", "muteall", "silent", "pin", "clear",
        /// "leave" or "disband"; returns the error, or <c>null</c>.
        /// </summary>
        public static async Task<string> GroupActAsync(string action, string group, string field = null, object value = null, string user = null)
        {
            var fields = new Dictionary<string, object> { ["group"] = group };
            if (field != null)
                fields[field] = value;
            if (user != null)
                fields["user"] = user;
            string error = ErrorOf(await RequestAsync("group." + action, fields));
            if (error == null && action == "clear")
                ForgetGroup(group);
            if (error == null && (action == "leave" || action == "disband"))
                LeftGroups.Add(group);
            FreshMembers.Remove(group);
            await RefreshGroupsAsync();
            return error;
        }

        public static async Task<string> ReportMessageAsync(string peer, bool group, long message, string reason, string note) =>
            ErrorOf(await RequestAsync(group ? "group.messageReport" : "message.report", new Dictionary<string, object>
            {
                [group ? "group" : "user"] = peer, ["message"] = message, ["reason"] = reason, ["note"] = note
            }));

        public static async Task<(int Count, List<Person> People)?> OnlineMembersAsync(string group, bool full)
        {
            var answer = await RequestAsync("group.online", new Dictionary<string, object> { ["group"] = group, ["countOnly"] = !full });
            if (ErrorOf(answer) != null || !answer.TryGetValue("total", out var total)) return null;
            var people = answer.TryGetValue("online", out var rows) && rows is object[] page
                ? page.Select(row => new Person((Dictionary<string, object>)row)).ToList() : new List<Person>();
            return (Convert.ToInt32(total), people);
        }

        /// <summary>Reports a group with its latest messages; returns the error, or <c>null</c>.</summary>
        public static async Task<string> ReportGroupAsync(string group, string reason, string note) =>
            ErrorOf(await RequestAsync("group.report", new Dictionary<string, object> { ["group"] = group, ["reason"] = reason, ["note"] = note }));

        /// <summary>The members named after an @ sign in <paramref name="text"/>.</summary>
        private static string[] MentionedIn(string group, string text) => MembersOf(group)
            .Where(m => m.Person.Id != Me?.Id && Mentions(text, m.Person.Nickname))
            .Select(m => m.Person.Id)
            .ToArray();

        /// <summary>Whether <paramref name="text"/> has an @ sign of either width, the name, and then a space or its end.</summary>
        private static bool Mentions(string text, string nickname)
        {
            for (int at = text.IndexOf(nickname, StringComparison.Ordinal); at >= 0; at = text.IndexOf(nickname, at + 1, StringComparison.Ordinal))
            {
                int end = at + nickname.Length;
                if (at > 0 && (text[at - 1] == '@' || text[at - 1] == '＠') && (end == text.Length || char.IsWhiteSpace(text[end]) || text[end] == '['))
                    return true;
            }
            return false;
        }

        /// <summary>Sends the room the user hosts to a group.</summary>
        public static Task SendRoomAsync(string group, string name, string code) =>
            SendAsync(group, name, new ChatMessage { Key = Guid.NewGuid().ToString("N"), Mine = true, Type = "room", Text = name, Extra = code });
    }
}
