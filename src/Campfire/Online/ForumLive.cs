using System;
using System.Collections.Generic;
using System.Linq;

namespace Campfire.Online
{
    /// <summary>A post or comment another user just published.</summary>
    internal sealed class ForumNews
    {
        public long Post { get; set; }
        /// <summary>The board of a new post; <c>null</c> for a comment.</summary>
        public string Board { get; set; }
        /// <summary>The number of a new comment, and the floor it replies on, 0 for a floor of its own.</summary>
        public long Comment { get; set; }
        public long Floor { get; set; }
    }

    /// <summary>News of the community page that is on the screen.</summary>
    internal static partial class FriendService
    {
        private static object _watcher;
        private static long? _watched, _reportedWatch;

        /// <summary>Raised when something was published on the page being watched.</summary>
        public static event Action<ForumNews> ForumMoved;

        /// <summary>
        /// Says what <paramref name="page"/> shows: a post, the list of posts (0), or nothing (<c>null</c>).
        /// </summary>
        public static void WatchForum(object page, long? post)
        {
            if (post == null && _watcher != page)
                return;
            _watcher = post == null ? null : page;
            _watched = post;
            ReportWatch(false);
        }

        /// <summary>Sends the watched page to the service; <paramref name="fresh"/> for a connection that does not know it yet.</summary>
        private static void ReportWatch(bool fresh)
        {
            if (fresh)
                _reportedWatch = null;
            if (State != FriendsState.Online || _watched == _reportedWatch)
                return;
            _reportedWatch = _watched;
            var fields = new Dictionary<string, object>();
            if (_watched != null)
                fields["post"] = _watched.Value;
            _ = RequestAsync("forum.watch", fields);
        }

        private static void ReceiveForumNews(Dictionary<string, object> body)
        {
            string author = body["author"] as string;
            if (author == Me?.Id || Blocked.Any(person => person.Id == author))
                return;
            ForumMoved?.Invoke(new ForumNews
            {
                Post = Convert.ToInt64(body["post"]),
                Board = body.TryGetValue("board", out var board) ? board as string : null,
                Comment = body.TryGetValue("comment", out var comment) ? Convert.ToInt64(comment) : 0,
                Floor = body.TryGetValue("floor", out var floor) ? Convert.ToInt64(floor) : 0,
            });
        }
    }
}
