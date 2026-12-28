using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace Campfire.Online
{
    internal sealed class Profile
    {
        internal Person Person;
        internal string Handle, Relation;
        internal DateTime Joined;
        internal int Posts;
        internal long Points;
        internal bool ForumOpen, CanChat;
        internal FollowStats Social;
    }

    internal sealed class FollowStats
    {
        internal int? Followers, Following;
        internal bool Follows, Mutual, ShowFollowers, ShowFollowing;

        internal static FollowStats Read(Dictionary<string, object> reply)
        {
            if (!reply.TryGetValue("social", out var value) || !(value is Dictionary<string, object> row)) return null;
            return new FollowStats
            {
                Followers = row.TryGetValue("followers", out var fans) && fans != null ? Convert.ToInt32(fans) : (int?)null,
                Following = row.TryGetValue("following", out var count) && count != null ? Convert.ToInt32(count) : (int?)null,
                Follows = row.TryGetValue("follows", out var follows) && true.Equals(follows),
                Mutual = row.TryGetValue("mutual", out var mutual) && true.Equals(mutual),
                ShowFollowers = row.TryGetValue("showFollowers", out var showFans) && true.Equals(showFans),
                ShowFollowing = row.TryGetValue("showFollowing", out var showFollowing) && true.Equals(showFollowing)
            };
        }
    }

    internal sealed class LevelProgress
    {
        internal int Level, Start, Next, Streak;
        internal long Points;
        internal bool Checked;
    }

    internal static partial class FriendService
    {
        public static bool Community { get; private set; }
        public static bool AllowDirect { get; private set; }
        public static int? MyPostCount { get; private set; }
        public static LevelProgress Progress { get; private set; }
        public static event Action<int, int> PointsChanged;
        private static Person[] _direct = Array.Empty<Person>();
        private static Person _startingChat;
        public static IEnumerable<Person> Contacts => Friends.Concat(_direct);
        public static Person Contact(string id) => Find(id) ?? _direct.FirstOrDefault(p => p.Id == id) ??
            (_startingChat?.Id == id ? _startingChat : null);

        internal static void StartChat(Person user)
        {
            if (Contact(user.Id) != null) return;
            _startingChat = user;
            Changed?.Invoke();
        }

        private static void ResetCommunity()
        {
            Community = AllowDirect = false;
            _direct = Array.Empty<Person>();
            _startingChat = null;
            MyPostCount = null;
            Progress = null;
        }

        private static void ReadDirect(Dictionary<string, object> answer)
        {
            AllowDirect = answer.TryGetValue("allowDirect", out var allowed) && true.Equals(allowed);
            _direct = answer.ContainsKey("direct") ? People(answer, "direct") : Array.Empty<Person>();
            if (_startingChat != null && (_direct.Any(p => p.Id == _startingChat.Id) ||
                Blocked.Any(p => p.Id == _startingChat.Id) || Friends.Any(p => p.Id == _startingChat.Id)))
                _startingChat = null;
        }

        public static async Task<string> SetDirectAsync(bool allow)
        {
            var answer = await RequestAsync("direct.setting", new Dictionary<string, object> { ["allow"] = allow });
            if (ErrorOf(answer) != null) return ErrorOf(answer);
            if (!answer.TryGetValue("allowDirect", out var value)) return "unavailable";
            AllowDirect = true.Equals(value);
            Changed?.Invoke();
            return null;
        }

        public static async Task<(string Error, Profile User)> ProfileAsync(string user)
        {
            var reply = await RequestAsync("profile", new Dictionary<string, object> { ["user"] = user });
            if (ErrorOf(reply) != null) return (ErrorOf(reply), null);
            if (reply.TryGetValue("deleted", out var deleted) && true.Equals(deleted)) return ("deleted", null);
            if (!reply.TryGetValue("user", out var value) || !(value is Dictionary<string, object> row) || (string)row["id"] != user)
                return ("unavailable", null);
            return (null, new Profile
            {
                Person = new Person(row), Handle = (string)row["handle"], Relation = (string)reply["relation"],
                Joined = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["joined"])).LocalDateTime,
                Posts = row.TryGetValue("posts", out var count) ? Convert.ToInt32(count) : 0,
                Points = row.TryGetValue("points", out var points) ? Convert.ToInt64(points) : 0,
                ForumOpen = true.Equals(reply["forumOpen"]), CanChat = true.Equals(reply["canChat"]),
                Social = FollowStats.Read(reply)
            });
        }

        public static Task<(string Error, FollowStats Stats)> FollowAsync(string user, bool follow) =>
            ChangeFollowsAsync("follow.set", new Dictionary<string, object> { ["user"] = user, ["follow"] = follow });

        public static Task<(string Error, FollowStats Stats)> ShowListAsync(bool followers, bool allow) =>
            ChangeFollowsAsync("follow.setting", new Dictionary<string, object>
            {
                ["kind"] = followers ? "followers" : "following", ["allow"] = allow
            });

        private static async Task<(string Error, FollowStats Stats)> ChangeFollowsAsync(string op, Dictionary<string, object> data)
        {
            var reply = await RequestAsync(op, data);
            if (ErrorOf(reply) != null) return (ErrorOf(reply), null);
            var stats = FollowStats.Read(reply);
            return (stats == null ? "unavailable" : null, stats);
        }

        public static async Task<(string Error, Person[] Users, long Next)> FollowListAsync(string user, bool followers, long before)
        {
            var reply = await RequestAsync("follow.list", new Dictionary<string, object>
            {
                ["user"] = user, ["kind"] = followers ? "followers" : "following", ["before"] = before
            });
            if (ErrorOf(reply) != null) return (ErrorOf(reply), null, 0);
            if (!reply.ContainsKey("users") || !reply.ContainsKey("next")) return ("unavailable", null, 0);
            return (null, People(reply, "users"), Convert.ToInt64(reply["next"]));
        }

        public static Task<(string Error, List<ForumPost> Posts, long Next)> AuthorPostsAsync(string user, long before) =>
            ReadPostsAsync("forum.author", new Dictionary<string, object> { ["user"] = user, ["before"] = before });

        public static async Task<string> ReportUserAsync(string user, string reason, string note) =>
            ErrorOf(await RequestAsync("profile.report", new Dictionary<string, object> { ["user"] = user, ["reason"] = reason, ["note"] = note }));

        public static async Task<(string Error, Group Group, bool Joined)> SearchGroupAsync(string number)
        {
            var reply = await RequestAsync("group.search", new Dictionary<string, object> { ["number"] = number });
            if (ErrorOf(reply) != null) return (ErrorOf(reply), null, false);
            if (!reply.TryGetValue("group", out var group) || !(group is Dictionary<string, object> row))
                return ("unavailable", null, false);
            return (null, new Group(row), true.Equals(row["joined"]));
        }

        public static async Task<(string Error, IReadOnlyList<string> Blocked, long Id)> EditPostAsync(
            ForumPost post, string title, string body, string style, string group)
        {
            var reply = await RequestAsync("forum.edit", new Dictionary<string, object>
            {
                ["post"] = post.Id, ["edited_at"] = post.EditedAt, ["title"] = title, ["body"] = body,
                ["style"] = style, ["group"] = group
            });
            var error = ErrorOf(reply);
            return error != null ? (error, BlockedWords.Of(reply), 0) : (null, null, post.Id);
        }

        public static async Task<string> CheckInAsync(bool claim)
        {
            string account = Me?.Id;
            var reply = await RequestAsync(claim ? "points.checkin" : "points.status");
            if (account != Me?.Id || account == null) return "network";
            if (ErrorOf(reply) != null) return ErrorOf(reply);
            if (!reply.ContainsKey("checked")) return "unavailable";
            ReadProgress(reply);
            return null;
        }

        private static void ReadReward(Dictionary<string, object> answer)
        {
            if (answer.TryGetValue("reward", out var reward) && reward is Dictionary<string, object> row)
                ReadProgress(row);
        }

        private static void ReadProgress(Dictionary<string, object> row)
        {
            int level = Convert.ToInt32(row["level"]);
            if (row.ContainsKey("checked") || Progress != null)
                Progress = new LevelProgress
                {
                    Level = level, Points = Convert.ToInt64(row["points"]), Start = Convert.ToInt32(row["start"]),
                    Next = Convert.ToInt32(row["next"]),
                    Checked = row.TryGetValue("checked", out var done) ? true.Equals(done) : Progress.Checked,
                    Streak = row.TryGetValue("streak", out var streak) ? Convert.ToInt32(streak) : Progress.Streak
                };
            PointsChanged?.Invoke(Convert.ToInt32(row["earned"]), true.Equals(row["levelUp"]) ? level : 0);
        }
    }
}
