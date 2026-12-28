using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Campfire.Localization;

namespace Campfire.Online
{
    internal sealed class Interaction
    {
        public readonly long Id, Seq, Post, Comment;
        public readonly string Kind, Summary, Original, Title;
        public readonly DateTime Time;
        public readonly Person Actor;
        public bool Unread;
        public bool CanReply => Comment > 0 && (Kind == "reply" || Kind == "comment" || Kind == "mention");

        public Interaction(Dictionary<string, object> row)
        {
            Id = Convert.ToInt64(row["id"]);
            Seq = Convert.ToInt64(row["seq"]);
            Post = row.TryGetValue("post", out var post) ? Convert.ToInt64(post) : 0;
            Comment = row.TryGetValue("comment", out var comment) ? Convert.ToInt64(comment) : 0;
            Unread = true.Equals(row["unread"]);
            Time = DateTimeOffset.FromUnixTimeMilliseconds(Convert.ToInt64(row["at"])).LocalDateTime;
            Summary = row.TryGetValue("mutual", out var mutual) && true.Equals(mutual)
                ? Text.Get("Community.Mutual") : row.TryGetValue("summary", out var text) ? text as string : null;
            Original = row.TryGetValue("original", out var original) ? original as string : null;
            Kind = (string)row["kind"];
            string item = (string)row["object"];
            var people = ((object[])row["actors"]).Cast<Dictionary<string, object>>().Select(a => new Person(a)).ToArray();
            Actor = people.FirstOrDefault();
            int total = Convert.ToInt32(row["total"]);
            string who = people.Length < 2 ? Actor?.Nickname ?? Text.Get("Groups.DeletedUser")
                : Text.Format(total > 2 ? "Interactions.Many" : "Interactions.Pair", people[0].Nickname, people[1].Nickname, total);
            string key = Kind == "like" ? "liked_" + item : Kind == "comment" || Kind == "reply" || Kind == "follow" || Kind == "mention" ? Kind
                : Kind + (item == "post" ? "_post" : "_comment");
            Title = Text.Format("Interactions." + key, who);
        }
    }

    internal static partial class FriendService
    {
        public static int? InteractionCount { get; private set; }
        public static long InteractionRevision { get; private set; }
        private static long _latestRevision;
        private static long _announced = -1;
        private static int _noticeRun;
        private static DateTime _interactionAlertsAfter;
        public static event Action<Interaction> InteractionReceived;

        public static bool InteractionsMuted
        {
            get => AppSettings.Get("forum.muted") == "1";
            set
            {
                if (InteractionsMuted == value) return;
                AppSettings.Set("forum.muted", value ? "1" : null);
                _noticeRun++;
                if (_announced >= 0) _announced = _latestRevision;
                if (!value) _interactionAlertsAfter = DateTime.UtcNow;
            }
        }

        public static bool CommentNotices
        {
            get => AppSettings.Get("forum.comments") != "0";
            set => AppSettings.Set("forum.comments", value ? null : "0");
        }

        public static bool LikeNotices
        {
            get => AppSettings.Get("forum.likes") != "0";
            set => AppSettings.Set("forum.likes", value ? null : "0");
        }

        public static bool FollowNotices
        {
            get => AppSettings.Get("forum.follows") != "0";
            set => AppSettings.Set("forum.follows", value ? null : "0");
        }

        private static void ResetInteractions()
        {
            _noticeRun++;
            InteractionCount = null;
            _latestRevision = InteractionRevision = 0;
            _announced = -1;
        }

        private static void UpdateInteractions(Dictionary<string, object> row, bool localRead = false)
        {
            if (row == null) { ResetInteractions(); return; }
            long revision = Convert.ToInt64(row["revision"]);
            if (revision < _latestRevision || Me == null) return;
            if (!localRead && revision > _latestRevision) InteractionRevision = revision;
            _latestRevision = revision;
            InteractionCount = Convert.ToInt32(row["unread"]);
            if (_announced < 0 || InteractionCount == 0 || InteractionsMuted || !CommentNotices && !LikeNotices && !FollowNotices)
            {
                _announced = revision;
                _noticeRun++;
            }
            else if (revision > _announced)
                _ = AnnounceInteractionsAsync(++_noticeRun, revision);
        }

        private static async Task AnnounceInteractionsAsync(int run, long revision)
        {
            long before = 0;
            var pending = new List<Interaction>();
            do
            {
                var (error, rows, next) = await InteractionsAsync("all", before);
                if (run != _noticeRun || error != null || InteractionsMuted) return;
                pending.AddRange(rows.Where(m => m.Seq > _announced && m.Seq <= revision && m.Unread &&
                    m.Time.ToUniversalTime() > _interactionAlertsAfter &&
                    (m.Kind == "like" ? LikeNotices : m.Kind == "follow" ? FollowNotices : CommentNotices)));
                before = next;
            } while (before > _announced);
            _announced = revision;
            if (pending.Count > 0) InteractionReceived?.Invoke(pending[0]);
        }

        public static async Task<(string Error, List<Interaction> Rows, long Next)> InteractionsAsync(string filter, long before)
        {
            string owner = Me?.Id;
            var answer = await RequestAsync("forum.notifications", new Dictionary<string, object> { ["filter"] = filter, ["before"] = before });
            string error = owner == Me?.Id ? ErrorOf(answer) : "network";
            if (error != null) return (error, null, 0);
            return (null, Rows(answer, "messages").Select(r => new Interaction(r)).ToList(), Convert.ToInt64(answer["next"]));
        }

        public static async Task<string> ReadInteractionsAsync(List<Interaction> rows)
        {
            string owner = Me?.Id;
            var fields = new Dictionary<string, object>();
            if (rows == null)
            {
                if (_latestRevision == 0) return null;
                fields["all"] = true;
                fields["through"] = _latestRevision;
            }
            else
            {
                fields["ids"] = rows.Select(r => r.Id).ToArray();
                fields["through"] = rows.Max(r => r.Seq);
            }
            var answer = await RequestAsync("forum.read", fields);
            if (owner != Me?.Id) return "network";
            string error = ErrorOf(answer);
            if (error == null)
            {
                UpdateInteractions(answer, true);
                Changed?.Invoke();
            }
            return error;
        }

        public static async Task<(string Error, long Floor, List<ForumComment> Floors, List<ForumComment> Replies)> LocateAsync(long post, long comment)
        {
            var answer = await RequestAsync("forum.locate", new Dictionary<string, object> { ["post"] = post, ["comment"] = comment });
            string error = ErrorOf(answer);
            if (error != null) return (error, 0, null, null);
            var replies = answer.TryGetValue("replies", out var value) && value is Dictionary<string, object> page
                ? Rows(page, "comments").Select(c => new ForumComment(c)).ToList() : null;
            return (null, Convert.ToInt64(answer["floor"]), Rows(answer, "comments").Select(c => new ForumComment(c)).ToList(), replies);
        }
    }
}
