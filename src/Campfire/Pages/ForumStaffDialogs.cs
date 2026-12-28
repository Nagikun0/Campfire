using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>The questions a moderator answers before an action. Each method returns whether it was done, and the error.</summary>
    internal static class ForumStaffDialogs
    {
        public static async Task<(bool Done, string Error)> RemoveAsync(DependencyObject owner, string kind, long id)
        {
            var request = new DialogRequest
            {
                Title = Text.Get("Forum.Staff.Remove." + kind),
                Message = Text.Get("Forum.Staff.Remove.Message"),
                Options = FriendService.ForumReasons.Select(reason => Text.Get("Groups.Report." + reason)).ToArray(),
                InputHint = Text.Get("Groups.Report.Note"),
                InputMaxLength = 160,
                PrimaryText = Text.Get("Forum.Staff.Remove"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(owner).ShowDialogAsync(request) != DialogChoice.Primary)
                return (false, null);
            string error = await FriendService.RemoveForumItemAsync(kind, id, FriendService.ForumReasons[System.Math.Max(0, request.SelectedOption)], (request.InputText ?? "").Trim());
            return (error == null, error);
        }

        public static async Task<(bool Done, string Error)> BanAsync(DependencyObject owner, Person user)
        {
            var request = new DialogRequest
            {
                Title = Text.Get("Forum.Staff.Ban"),
                Message = Text.Format("Forum.Staff.Ban.Message", user.Nickname),
                Options = FriendService.ForumBanDays.Select(days => Text.Get("Forum.Staff.Ban." + days)).ToArray(),
                SelectedOption = 1,
                InputHint = Text.Get("Groups.Report.Note"),
                InputMaxLength = 160,
                PrimaryText = Text.Get("Forum.Staff.Ban.Button"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(owner).ShowDialogAsync(request) != DialogChoice.Primary)
                return (false, null);
            string error = await FriendService.BanFromForumAsync(user.Id, FriendService.ForumBanDays[System.Math.Max(0, request.SelectedOption)], (request.InputText ?? "").Trim());
            return (error == null, error);
        }

        public static async Task<(bool Done, string Error)> MoveAsync(DependencyObject owner, ForumPost post)
        {
            var boards = FriendService.Boards;
            if (boards.Count == 0) return (false, "board_denied");
            int current = boards.ToList().IndexOf(post.Board);
            var request = new DialogRequest
            {
                Title = Text.Get("Forum.Staff.Move"),
                Message = Text.Get("Forum.Staff.Move.Message"),
                Options = boards.Select(FriendService.BoardTitle).ToArray(),
                SelectedOption = current,
                PrimaryText = Text.Get("Forum.Staff.Move.Button"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(owner).ShowDialogAsync(request) != DialogChoice.Primary || request.SelectedOption == current || request.SelectedOption < 0)
                return (false, null);
            string error = await FriendService.MoveForumPostAsync(post, boards[request.SelectedOption]);
            return (error == null, error);
        }
    }
}
