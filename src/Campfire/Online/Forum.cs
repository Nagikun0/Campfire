using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace Campfire.Online
{
    /// <summary>A post or comment in the community.</summary>
    internal abstract class ForumItem
    {
        public long Id { get; }
        /// <summary>Who wrote it; <c>null</c> when the account no longer exists.</summary>
        public Person Author { get; }
        public string Body { get; }
        /// <summary>Whether it waits for review and only its author sees it.</summary>
        public bool Held { get; }
        /// <summary>Whether an administrator removed it.</summary>
        public bool Removed { get; }
        public DateTime Time { get; }
        public int Likes { get; set; }
        public bool Liked { get; set; }

        /// <summary>Name of the request field that carries <see cref="Id"/>.</summary>
        public abstract string Kind { get; }

        public bool IsPublic => !Held && !Removed;
        public bool IsMine => Author != null && Author.Id == FriendService.Me?.Id;

        protected ForumItem(Dictionary<string, object> row)
        {
            Id = Convert.ToInt64(row["id"]);
            Author = row["author"] is Dictionary<string, object> author ? new Person(author) : null;
            Body = (string)row["body"];
            Held = true.Equals(row["held"]);
            Removed = true.Equals(row["removed"]);
            Time = DateTimeOffset.FromUnixTimeSeconds(Convert.ToInt64(row["at"])).LocalDateTime;
            Likes = Convert.ToInt32(row["likes"]);
            Liked = true.Equals(row["liked"]);
        }
    }

    internal sealed class ForumPost : ForumItem
    {
        public const int TitleLimit = 40;
        public const int BodyLimit = 2000;

        public string Board { get; set; }
        public string Title { get; }
        /// <summary>Format of the text.</summary>
        public string Style { get; }
        /// <summary>The attached group, or <c>null</c>.</summary>
        public Group Group { get; }
        /// <summary>Number of public comments.</summary>
        public int Comments { get; set; }
        /// <summary>Whether it is among the user's saved posts.</summary>
        public bool Saved { get; set; }
        /// <summary>Whether it stays at the top of the list.</summary>
        public bool Pinned { get; set; }
        /// <summary>Whether only moderators can comment.</summary>
        public bool Locked { get; set; }
        public long EditedAt { get; }

        public override string Kind => "post";

        public List<(string Id, int State)> Photos { get; } = new List<(string, int)>();
        public ForumPost(Dictionary<string, object> row) : base(row)
        {
            if (row.TryGetValue("photos", out var photos) && photos is object[] list)
                foreach (var item in list.OfType<Dictionary<string, object>>())
                    Photos.Add(((string)item["id"], Convert.ToInt32(item["state"])));
            Board = (string)row["board"];
            Title = (string)row["title"];
            Style = row.TryGetValue("style", out var style) ? style as string : null;
            Group = row.TryGetValue("group", out var group) && group is Dictionary<string, object> card ? new Group(card) : null;
            Comments = Convert.ToInt32(row["comments"]);
            Saved = row.TryGetValue("saved", out var saved) && true.Equals(saved);
            Pinned = row.TryGetValue("pinned", out var pinned) && true.Equals(pinned);
            EditedAt = row.TryGetValue("edited_at", out var edited) ? Convert.ToInt64(edited) : 0;
            Locked = row.TryGetValue("locked", out var locked) && true.Equals(locked);
        }
    }

    internal sealed class ForumComment : ForumItem
    {
        public const int BodyLimit = 500;

        /// <summary>The comment this one replies to; 0 for a floor.</summary>
        public long ReplyId { get; }
        /// <summary>Who wrote the comment this one replies to; <c>null</c> when that comment is gone.</summary>
        public Person ReplyTo { get; }
        /// <summary>The accounts the text mentions.</summary>
        public IReadOnlyList<Person> Mentions { get; }
        /// <summary>Number of replies on a floor.</summary>
        public int Replies { get; set; }
        /// <summary>Whether the floor was removed and only its replies are left.</summary>
        public bool Gone { get; }

        public override string Kind => "comment";

        public ForumComment(Dictionary<string, object> row) : base(row)
        {
            var reply = row["reply"] as Dictionary<string, object>;
            ReplyId = reply == null ? 0 : Convert.ToInt64(reply["id"]);
            ReplyTo = reply?["author"] is Dictionary<string, object> author ? new Person(author) : null;
            Replies = row.TryGetValue("replies", out var replies) ? Convert.ToInt32(replies) : 0;
            Gone = row.TryGetValue("gone", out var gone) && true.Equals(gone);
            Mentions = row.TryGetValue("at_users", out var users) && users is object[] list
                ? list.OfType<Dictionary<string, object>>().Select(user => new Person(user)).ToArray() : Array.Empty<Person>();
        }
    }

    /// <summary>The loaded part of the replies on one floor, oldest first.</summary>
    internal sealed class ForumReplies
    {
        public List<ForumComment> Comments { get; } = new List<ForumComment>();
        /// <summary>Where the next replies start; 0 when all are loaded.</summary>
        public long Next { get; set; }
        public bool Loaded { get; set; }
        public bool Loading { get; set; }
        public bool Open { get; set; }
    }

    /// <summary>The community, reached over the same connection as friends.</summary>
    internal static partial class FriendService
    {
        /// <summary>Reasons for reporting a post or comment.</summary>
        public static readonly IReadOnlyList<string> ForumReasons = new[] { "ad", "abuse", "adult", "fraud", "other" };

        /// <summary>Number of saved posts; <c>null</c> until it is known.</summary>
        public static int? SavedPosts { get; private set; }

        /// <summary>Raised when <see cref="SavedPosts"/> changes.</summary>
        public static event Action SavedPostsChanged;

        private static void CountSaved(int? count)
        {
            if (count == SavedPosts)
                return;
            SavedPosts = count;
            SavedPostsChanged?.Invoke();
        }

        private static IEnumerable<Dictionary<string, object>> Rows(Dictionary<string, object> answer, string name) =>
            ((object[])answer[name]).Cast<Dictionary<string, object>>();

        /// <summary>One page of posts, the newest first. An empty <paramref name="board"/> means all boards; Next is 0 on the last page. <paramref name="fresh"/> skips the short-lived copy of the service.</summary>
        public static Task<(string Error, List<ForumPost> Posts, long Next)> ForumPostsAsync(string board, long before, bool fresh = false) =>
            ReadPostsAsync("forum.feed", new Dictionary<string, object> { [board == ":hot" ? "sort" : "board"] = board == ":hot" ? "hot" : board, ["before"] = before, ["fresh"] = fresh });

        /// <summary>One page of the user's own posts, the newest first.</summary>
        public static Task<(string Error, List<ForumPost> Posts, long Next)> MyForumPostsAsync(long before) =>
            ReadPostsAsync("forum.mine", new Dictionary<string, object> { ["before"] = before });

        /// <summary>One page of the saved posts, the one saved last first. The first page also updates <see cref="SavedPosts"/>.</summary>
        public static Task<(string Error, List<ForumPost> Posts, long Next)> SavedForumPostsAsync(long before) =>
            ReadPostsAsync("forum.saved", new Dictionary<string, object> { ["before"] = before });

        private static async Task<(string Error, List<ForumPost> Posts, long Next)> ReadPostsAsync(string op, Dictionary<string, object> fields)
        {
            var answer = await RequestAsync(op, fields);
            if (op == "forum.feed" && ErrorOf(answer) == null)
            {
                PhotosEnabled = answer.TryGetValue("photosEnabled", out var enabled) && true.Equals(enabled);
                ReadBoards(answer);
            }
            string error = ErrorOf(answer);
            if (error == null && answer.TryGetValue("total", out var total))
            {
                if (op == "forum.saved") CountSaved(Convert.ToInt32(total));
                if (op == "forum.mine") MyPostCount = Convert.ToInt32(total);
            }
            return error != null
                ? (error, null, 0)
                : (null, Rows(answer, "posts").Select(row => new ForumPost(row)).ToList(), Convert.ToInt64(answer["next"]));
        }

        /// <summary>A post with its first floors.</summary>
        public static async Task<(string Error, ForumPost Post, List<ForumComment> Comments, long Next)> OpenForumPostAsync(long post)
        {
            var answer = await RequestAsync("forum.open", new Dictionary<string, object> { ["post"] = post, ["floor"] = 0 });
            string error = ErrorOf(answer);
            if (error != null)
                return (error, null, null, 0);
            var comments = Rows(answer, "comments").Select(row => new ForumComment(row)).ToList();
            return (null, new ForumPost((Dictionary<string, object>)answer["post"]), comments, Convert.ToInt64(answer["next"]));
        }

        /// <summary>
        /// The replies on <paramref name="floor"/> that follow the comment <paramref name="after"/>; with floor 0 the
        /// floors of the post.
        /// </summary>
        public static async Task<(string Error, List<ForumComment> Comments, long Next)> ForumCommentsAsync(long post, long floor, long after)
        {
            var answer = await RequestAsync("forum.comments", new Dictionary<string, object> { ["post"] = post, ["floor"] = floor, ["after"] = after });
            string error = ErrorOf(answer);
            return error != null
                ? (error, null, 0)
                : (null, Rows(answer, "comments").Select(row => new ForumComment(row)).ToList(), Convert.ToInt64(answer["next"]));
        }

        /// <summary>Publishes a post once per <paramref name="key"/>; returns the error with the refused parts of the text, or the number of the post. <paramref name="group"/> is the attached group, or empty.</summary>
        public static bool PhotosEnabled { get; private set; }
        public static async Task<(string Error, string Id)> UploadPhotoAsync(string full, string thumb)
        {
            var result = await RequestAsync("forum.photoUpload", new Dictionary<string, object> { ["full"] = full, ["thumb"] = thumb });
            return (ErrorOf(result), result.TryGetValue("photo", out var id) ? id as string : null);
        }

        public static async Task<string> ReadPhotoAsync(string photo, bool thumb)
        {
            var host = Relay.PhotoCacheHost;
            var args = new Dictionary<string, object> { ["photo"] = photo, ["thumb"] = thumb, ["cache"] = host != null };
            var result = await RequestAsync("forum.photoRead", args);
            if (result.TryGetValue("ticket", out var ticket))
            {
                var cached = await Relay.CachedPhotoAsync(host, photo, thumb, ticket as string);
                if (cached != null) return cached;
                result = await RequestAsync("forum.photoRead", new Dictionary<string, object> { ["photo"] = photo, ["thumb"] = thumb });
            }
            return result.TryGetValue("data", out var image) ? image as string : null;
        }

        public static async Task<string> ReportPhotoAsync(string photo) =>
            ErrorOf(await RequestAsync("forum.photoReport", new Dictionary<string, object> { ["photo"] = photo }));

        public static async Task<(string Error, IReadOnlyList<string> Blocked, long Id)> PublishForumPostAsync(string key, string board, string title, string body, string style, string group, string[] photos)
        {
            var answer = await RequestAsync("forum.publish",
                new Dictionary<string, object> { ["photos"] = photos, ["key"] = key, ["board"] = board, ["title"] = title, ["body"] = body, ["style"] = style, ["group"] = group });
            string error = ErrorOf(answer);
            if (error == null) ReadReward(answer);
            return error != null ? (error, BlockedWords.Of(answer), 0) : (null, null, Convert.ToInt64(answer["post"]));
        }

        /// <summary>Publishes a comment once per <paramref name="key"/>; <paramref name="reply"/> is the comment it answers, or 0.</summary>
        public static async Task<(string Error, IReadOnlyList<string> Blocked, long Id)> PublishForumCommentAsync(string key, long post, string body, long reply, IReadOnlyList<string> mentions)
        {
            var answer = await RequestAsync("forum.comment",
                new Dictionary<string, object> { ["key"] = key, ["post"] = post, ["body"] = body, ["reply"] = reply, ["at"] = mentions });
            string error = ErrorOf(answer);
            if (error == null) ReadReward(answer);
            return error != null ? (error, BlockedWords.Of(answer), 0) : (null, null, Convert.ToInt64(answer["comment"]));
        }

        /// <summary>Likes the item, or takes the like back; updates its counter and returns the error.</summary>
        public static async Task<string> LikeAsync(ForumItem item, bool on)
        {
            var answer = await RequestAsync("forum.like", new Dictionary<string, object> { [item.Kind] = item.Id, ["on"] = on });
            string error = ErrorOf(answer);
            if (error != null)
                return error;
            ReadReward(answer);
            item.Likes = Convert.ToInt32(answer["likes"]);
            item.Liked = true.Equals(answer["liked"]);
            return null;
        }

        /// <summary>Adds the post to the saved ones, or takes it out; returns the error.</summary>
        public static async Task<string> SaveForumPostAsync(ForumPost post, bool on)
        {
            var answer = await RequestAsync("forum.save", new Dictionary<string, object> { ["post"] = post.Id, ["on"] = on });
            string error = ErrorOf(answer);
            if (error != null)
                return error;
            if (post.Saved != on)
                CountSaved(SavedPosts + (on ? 1 : -1));
            post.Saved = on;
            return null;
        }

        public static async Task<string> DeleteForumItemAsync(ForumItem item) =>
            ErrorOf(await RequestAsync("forum.delete", new Dictionary<string, object> { [item.Kind] = item.Id }));

        public static async Task<string> ReportForumItemAsync(ForumItem item, string reason, string note) =>
            ErrorOf(await RequestAsync("forum.report",
                new Dictionary<string, object> { [item.Kind] = item.Id, ["reason"] = reason, ["note"] = note }));
    }
}
