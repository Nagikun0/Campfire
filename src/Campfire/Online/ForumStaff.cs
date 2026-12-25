using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace Campfire.Online
{
    /// <summary>A post or comment that waits for review, was reported or was removed.</summary>
    internal sealed class ForumCase
    {
        /// <summary>"post" or "comment".</summary>
        public string Kind { get; }
        public long Id { get; }
        /// <summary>The post it belongs to; 0 when it was deleted.</summary>
        public long Post { get; }
        /// <summary>Title of the post; empty for a report.</summary>
        public string Title { get; }
        public string Body { get; }
        public Person Author { get; }
        public DateTime Time { get; }
        public bool Held { get; }
        public bool Removed { get; }
        /// <summary>Whether the content no longer exists.</summary>
        public bool Gone { get; }
        /// <summary>How many users reported it.</summary>
        public int Reports { get; }
        public IReadOnlyList<string> Reasons { get; }
        public string Notes { get; }
        /// <summary>What the automatic review says about it.</summary>
        public string Hint { get; }

        public ForumCase(Dictionary<string, object> row)
        {
            Kind = (string)row["kind"];
            Id = Convert.ToInt64(row["id"]);
            Post = Convert.ToInt64(row["post"]);
            Title = (string)row["title"];
            Body = (string)row["body"];
            Author = row["author"] is Dictionary<string, object> author ? new Person(author) : null;
            Time = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["at"])).LocalDateTime;
            Held = true.Equals(row["held"]);
            Removed = true.Equals(row["removed"]);
            Gone = true.Equals(row["gone"]);
            Reports = Convert.ToInt32(row["reports"]);
            Reasons = ((object[])row["reasons"]).OfType<string>().ToArray();
            Notes = (string)row["notes"];
            Hint = (string)row["hint"];
        }
    }

    /// <summary>A user who cannot post in the community.</summary>
    internal sealed class ForumBan
    {
        /// <summary>The user; <c>null</c> when the account no longer exists.</summary>
        public Person User { get; }
        public string Reason { get; }
        public DateTime Time { get; }
        /// <summary>When the ban ends; <c>null</c> for a permanent one.</summary>
        public DateTime? Until { get; }
        /// <summary>Whether the signed-in user may lift it.</summary>
        public bool CanLift { get; }

        public ForumBan(Dictionary<string, object> row)
        {
            User = row["user"] is Dictionary<string, object> user ? new Person(user) : null;
            Reason = (string)row["reason"];
            Time = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["at"])).LocalDateTime;
            long until = Convert.ToInt64(row["until"]);
            Until = until == 0 ? (DateTime?)null : DateTimeOffset.FromUnixTimeSeconds(until).LocalDateTime;
            CanLift = true.Equals(row["lift"]);
        }
    }

    /// <summary>One page of a moderation list.</summary>
    internal sealed class ForumCases
    {
        public string Error { get; set; }
        public List<ForumCase> Items { get; } = new List<ForumCase>();
        public List<ForumBan> Bans { get; } = new List<ForumBan>();
        /// <summary>Number of the next page; 0 on the last one.</summary>
        public int Next { get; set; }
        /// <summary>How many entries wait in the lists; <c>null</c> when the answer does not tell.</summary>
        public int? Held { get; set; }
        public int? Reports { get; set; }
    }

    /// <summary>Moderation of the community by its owner and moderators.</summary>
    internal static partial class FriendService
    {
        /// <summary>Lengths of a ban in days; 0 is permanent.</summary>
        public static readonly IReadOnlyList<int> ForumBanDays = new[] { 1, 3, 7, 30, 0 };

        /// <summary>Whether the signed-in user is the owner of the community or a moderator.</summary>
        public static bool IsForumStaff => Me?.Role > 0;

        /// <summary>Whether the signed-in user may remove what <paramref name="author"/> wrote.</summary>
        public static bool CanManage(Person author) => Me != null && (Me.Role == 2 || Me.Role == 1 && (author?.Role ?? 0) == 0);

        /// <summary>One page of the list "held", "reports", "removed" or "bans".</summary>
        public static async Task<ForumCases> ForumCasesAsync(string view, int page)
        {
            var answer = await RequestAsync("forum.queue", new Dictionary<string, object> { ["view"] = view, ["page"] = page });
            var cases = new ForumCases { Error = ErrorOf(answer) };
            if (cases.Error != null)
                return cases;
            if (view == "bans")
                cases.Bans.AddRange(Rows(answer, "bans").Select(row => new ForumBan(row)));
            else
            {
                cases.Items.AddRange(Rows(answer, "items").Select(row => new ForumCase(row)));
                cases.Held = Convert.ToInt32(answer["held"]);
                cases.Reports = Convert.ToInt32(answer["reports"]);
            }
            cases.Next = Convert.ToInt32(answer["next"]);
            return cases;
        }

        /// <summary>Makes a post or comment public again and closes its reports; returns the error.</summary>
        public static Task<string> ApproveForumItemAsync(string kind, long id) =>
            ManageAsync("approve", new Dictionary<string, object> { [kind] = id });

        public static Task<string> RemoveForumItemAsync(string kind, long id, string reason, string note) =>
            ManageAsync("remove", new Dictionary<string, object> { [kind] = id, ["reason"] = reason, ["note"] = note });

        public static async Task<string> PinForumPostAsync(ForumPost post, bool on)
        {
            string error = await ManageAsync("pin", new Dictionary<string, object> { ["post"] = post.Id, ["on"] = on });
            if (error == null)
                post.Pinned = on;
            return error;
        }

        /// <summary>Stops new comments on a post, or allows them again; returns the error.</summary>
        public static async Task<string> LockForumPostAsync(ForumPost post, bool on)
        {
            string error = await ManageAsync("lock", new Dictionary<string, object> { ["post"] = post.Id, ["on"] = on });
            if (error == null)
                post.Locked = on;
            return error;
        }

        public static async Task<string> MoveForumPostAsync(ForumPost post, string board)
        {
            string error = await ManageAsync("move", new Dictionary<string, object> { ["post"] = post.Id, ["board"] = board });
            if (error == null)
                post.Board = board;
            return error;
        }

        /// <summary>Stops a user from posting for some days, or for good with 0; returns the error.</summary>
        public static Task<string> BanFromForumAsync(string user, int days, string note) =>
            ManageAsync("ban", new Dictionary<string, object> { ["user"] = user, ["days"] = days, ["note"] = note });

        public static Task<string> LiftForumBanAsync(string user) =>
            ManageAsync("unban", new Dictionary<string, object> { ["user"] = user });

        private static async Task<string> ManageAsync(string action, Dictionary<string, object> fields)
        {
            fields["action"] = action;
            return ErrorOf(await RequestAsync("forum.manage", fields));
        }
    }
}
