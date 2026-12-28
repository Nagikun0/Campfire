using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace Campfire.Online
{
    /// <summary>Lists and chats saved on this computer, shown before the service answers and without a connection.</summary>
    internal static partial class FriendService
    {
        private static ChatStore _store;
        private static string _token;
        /// <summary>The last answers with the people and the groups.</summary>
        private static Dictionary<string, object> _people, _groups;

        /// <summary>Fills the lists with the saved ones.</summary>
        private static void Restore(SavedLists saved)
        {
            foreach (var (id, tag, image) in saved.Avatars)
                Avatars[id] = (tag, Decode(image));
            try
            {
                if (saved.Lists == null || !ReadLists((Dictionary<string, object>)saved.Lists["people"]))
                    return;
                if (saved.Lists.TryGetValue("former", out var former))
                {
                    foreach (var row in ((object[])former).Cast<Dictionary<string, object>>())
                        FormerGroups[(string)row["id"]] = row;
                }
                ReadGroups((Dictionary<string, object>)saved.Lists["groups"]);
                foreach (var row in ((object[])saved.Lists["chats"]).Cast<Dictionary<string, object>>())
                {
                    var chat = ChatWith((string)row["peer"]);
                    chat.Unread = Convert.ToInt32(row["unread"]);
                    chat.Seq = Convert.ToInt64(row["seq"]);
                    chat.Read = Convert.ToInt64(row["read"]);
                    chat.Mentioned = true.Equals(row["mentioned"]);
                    chat.Last = row["last"] is Dictionary<string, object> last ? ChatMessage.FromRow(last) : null;
                }
                foreach (var group in saved.Members.Where(entry => FindGroup(entry.Key)?.Official == false))
                    Members[group.Key] = group.Value.Select(row => new GroupMember((Dictionary<string, object>)row)).ToArray();
            }
            catch (Exception ex) when (ex is KeyNotFoundException || ex is InvalidCastException || ex is FormatException || ex is NullReferenceException)
            {
                // Lists in an unknown form are loaded from the service.
            }
            foreach (var position in saved.Positions)
                ChatWith(position.Key).Position = position.Value;
            Changed?.Invoke();
        }

        /// <summary>Puts the saved messages of a chat under the ones that arrived since the start.</summary>
        private static void Restore(string peer, Chat chat, SavedPage page)
        {
            chat.Restored = true;
            if (page == null || page.Messages.Count + page.Pending.Count == 0)
            {
                // Without a connection the message shown in the list is all there is.
                if (State != FriendsState.Online && chat.Messages.Count == 0 && chat.Last != null)
                {
                    chat.Reset(new[] { chat.Last });
                    ChatChanged?.Invoke(peer);
                }
                return;
            }
            var live = chat.Messages;
            var ids = new HashSet<long>(live.Where(m => m.State == SendState.Sent).Select(m => m.Id));
            var keys = new HashSet<string>(live.Select(m => m.Key));
            chat.MoreSaved = page.More;
            chat.Hole = page.Hole;
            foreach (var message in page.Pending.Where(m => !keys.Contains(m.Key)))
                chat.Messages.Add(message);
            chat.Reset(page.Messages.Where(m => !ids.Contains(m.Id)).Concat(live.Where(m => m.State == SendState.Sent)).OrderBy(m => m.Id).ToList());
            ChatChanged?.Invoke(peer);
        }

        /// <summary>Adds a message confirmed by the service and saves it.</summary>
        private static void Keep(string peer, Chat chat, ChatMessage message)
        {
            bool waited = message.Mine && chat.Messages.Any(m => m.State != SendState.Sent && m.Key == message.Key);
            bool hole = !chat.IsUnbroken && !chat.Loaded && chat.Arrived.Count == 0;
            chat.Add(message);
            chat.Arrived.Add(message.Id);
            if (chat.IsUnbroken)
                chat.Position.Head = Math.Max(chat.Position.Head, message.Id);
            _store?.Append(peer, new[] { message }, chat.Position, hole: hole);
            if (waited)
                _store?.SavePending(peer, chat.Pending);
        }

        /// <summary>Opens the file of the account when the session is new, then drops the chats that were cleared or no longer exist.</summary>
        private static async Task SaveSyncAsync(ICollection<string> cleared, ICollection<string> known)
        {
            if (_store == null && _token != null && Me != null)
            {
                string token = _token;
                var store = await ChatStore.OpenAsync(token, Me.Id);
                var saved = store == null ? null : await store.ReadListsAsync();
                if (saved == null || _token != token || State != FriendsState.Online)
                    return;
                _store = store;
                foreach (var pair in Chats.Where(pair => pair.Value.Loaded))
                {
                    _ = store.MergeAsync(pair.Key, pair.Value.Sent.ToList(), pair.Value.Hole, pair.Value.Position);
                    store.SavePending(pair.Key, pair.Value.Pending);
                }
                foreach (var position in saved.Positions.Where(p => known.Contains(p.Key)))
                {
                    var chat = ChatWith(position.Key);
                    if (!chat.Restored)
                        chat.Position = position.Value;
                }
                foreach (var (id, tag, image) in saved.Avatars.Where(a => !Avatars.ContainsKey(a.Id)))
                    Avatars[id] = (tag, Decode(image));
            }
            _store?.Keep(cleared, known);
            SaveLists();
        }

        private static object WithoutPresence(object rows) => ((object[])rows).Cast<Dictionary<string, object>>().Select(row =>
        {
            var copy = new Dictionary<string, object>(row) { ["online"] = false };
            copy.Remove("activity");
            return copy;
        }).ToArray();

        /// <summary>Deletes what this computer keeps for the account, then loads the lists again; returns whether it worked.</summary>
        public static async Task<bool> EraseSavedAsync()
        {
            var store = _store;
            string token = _token;
            _store = null;
            bool done = store == null || await store.EraseAsync();
            if (_token != token)
                return done;
            if (!done)
            {
                _store = store;
                return false;
            }
            var (seen, synced) = (_newestSeen, _everSynced);
            Restart();
            (_newestSeen, _everSynced) = (seen, synced);
            return true;
        }

        /// <summary>Saves the lists, the latest messages and the unread counts.</summary>
        private static void SaveLists()
        {
            _saveTimer?.Stop();
            if (_store == null || Me == null || _people == null || _groups == null)
                return;
            var known = new HashSet<string>(Contacts.Concat(Blocked).Select(f => f.Id).Concat(Groups.Select(g => g.Id)));
            _store.SaveLists(new Dictionary<string, object>
            {
                ["people"] = new Dictionary<string, object>
                {
                    ["me"] = _people["me"],
                    ["share"] = Share,
                    ["friends"] = WithoutPresence(_people["friends"]),
                    ["direct"] = _people.TryGetValue("direct", out var direct) ? WithoutPresence(direct) : Array.Empty<object>(),
                    ["requests"] = _people["requests"],
                    ["blocked"] = _people["blocked"],
                },
                ["groups"] = new Dictionary<string, object> { ["groups"] = _groups["groups"], ["invites"] = _groups["invites"] },
                ["former"] = FormerGroups.Values.ToArray(),
                ["chats"] = Chats.Where(pair => known.Contains(pair.Key)).Select(pair => new Dictionary<string, object>
                {
                    ["peer"] = pair.Key,
                    ["unread"] = pair.Value.Unread,
                    ["seq"] = pair.Value.Seq,
                    ["read"] = pair.Value.Read,
                    ["mentioned"] = pair.Value.Mentioned,
                    ["last"] = pair.Value.Last?.ToRow(),
                }).ToArray(),
            });
        }
    }
}
