using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;
using Group = Campfire.Online.Group;

namespace Campfire.Pages
{
    public partial class FriendsPage
    {
        private ChatMessage _reply;
        private IReadOnlyList<GroupMember> _roster;
        private readonly Dictionary<string, string> _names = new Dictionary<string, string>();
        private string _readKey;
        private long _readVersion;

        private void RefreshNames()
        {
            var roster = FriendService.MembersOf(_peer);
            if (_roster == roster) return;
            _roster = roster;
            _names.Clear();
            foreach (var m in roster) _names[m.Person.Id] = m.Person.Nickname;
            _rows.Clear();
            if (_reply != null) ReplyName.Text = DisplayNameOf(_reply);
        }

        private string DisplayNameOf(ChatMessage m) =>
            m.By != null && _names.TryGetValue(m.By, out string name) ? name : m.Name;

        private void HighlightMentions(TextBlock label, Run run)
        {
            int offset = 0;
            foreach (Match match in Regex.Matches(run.Text, @"[@＠][^@＠\s]{1,20}(?=\s|$)"))
            {
                if (!_names.ContainsValue(match.Value.Substring(1))) continue;
                label.Inlines.InsertBefore(run, new Run(run.Text.Substring(offset, match.Index - offset)));
                var tag = new Run(match.Value) { FontWeight = FontWeights.Bold };
                tag.SetResourceReference(TextElement.ForegroundProperty, "Brush3");
                label.Inlines.InsertBefore(run, tag);
                offset = match.Index + match.Length;
            }
            if (offset > 0) run.Text = run.Text.Substring(offset);
        }

        private static string FirstLine(string text) => string.IsNullOrEmpty(text) ? Text.Get("Social.unset") : text.Split('\r', '\n')[0];

        private void SetReply(ChatMessage message)
        {
            _reply = message;
            FriendsMotion.Spread(ReplyBar, message != null, !_instant);
            if (message == null) return;
            ReplyName.Text = DisplayNameOf(message);
            ReplyText.Text = FirstLine(message.Text);
            TxtMessage.Focus();
        }

        private void CancelReply(object sender, RoutedEventArgs e) => SetReply(null);

        private FrameworkElement WithQuote(FrameworkElement body, ChatMessage quote)
        {
            if (quote == null) return body;
            bool visible = quote.Id > DateTimeOffset.UtcNow.AddDays(-90).ToUnixTimeMilliseconds();
            var stack = new StackPanel();
            if (visible) stack.Children.Add(new TextBlock { Text = DisplayNameOf(quote), FontSize = 12, TextTrimming = TextTrimming.CharacterEllipsis });
            var summary = new TextBlock { Text = visible ? FirstLine(quote.Text) : Text.Get("Social.missing"), FontSize = 12, TextTrimming = TextTrimming.CharacterEllipsis };
            summary.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray4");
            stack.Children.Add(summary);
            var strip = new Border { BorderThickness = new Thickness(2,0,0,0), Padding = new Thickness(8,0,0,0), Margin = new Thickness(0,0,0,6), Child = stack };
            strip.SetResourceReference(Border.BorderBrushProperty, "Brush4");
            if (visible)
            {
                strip.Cursor = Cursors.Hand;
                strip.MouseLeftButtonUp += async (s,e) => await JumpAsync(quote.Id);
            }
            return new StackPanel { Children = { strip, body } };
        }

        private async Task JumpAsync(long id)
        {
            string peer = _peer;
            var chat = FriendService.ChatWith(peer);
            while (peer == _peer && chat.More && !chat.Messages.Any(m => m.Id == id))
            {
                int count = chat.Messages.Count;
                if (await FriendService.LoadAsync(peer, true) != null || count == chat.Messages.Count) break;
            }
            if (peer != _peer) return;
            RenderMessages();
            var view = _rows.Values.FirstOrDefault(r => r.Message.Id == id);
            if (view == null) { ShowProblem("message_gone"); return; }
            _atBottom = false;
            view.Row.BringIntoView();
            if (view.Content is Border bubble)
            {
                FriendsMotion.Paint(bubble, Border.BackgroundProperty, "Brush5");
                await Task.Delay(650);
                FriendsMotion.Paint(bubble, Border.BackgroundProperty, view.Message.Mine ? "Brush6" : "BrushSurface");
            }
        }

        private void RenderNotice(Group group)
        {
            if (group == null || group.Former || group.Announcement.Length == 0)
            {
                NoticeBar.Visibility = Visibility.Collapsed;
                return;
            }
            var id = FriendService.Me?.Id + "_" + group.Id + "_" + group.Joined;
            var key = Path.Combine(AppSettings.DataDirectory, "notice_" + Regex.Replace(id, "[^a-zA-Z0-9_-]", "_") + ".txt");
            if (_readKey != key)
            {
                _readKey = key;
                _readVersion = 0;
                try { if (File.Exists(key)) long.TryParse(File.ReadAllText(key), out _readVersion); }
                catch (Exception e) when (e is IOException || e is UnauthorizedAccessException) { }
            }
            NoticeSummary.Text = FirstLine(group.Announcement);
            NoticeBar.Visibility = ShownWhen(_readVersion < group.AnnouncementVersion);
        }

        private void DismissNotice(object sender, RoutedEventArgs e)
        {
            var group = FriendService.JoinedGroup(_peer);
            if (group == null || group.Announcement.Length == 0) return;
            RenderNotice(group);
            _readVersion = group.AnnouncementVersion;
            NoticeBar.Visibility = Visibility.Collapsed;
            try { File.WriteAllText(_readKey, _readVersion.ToString()); }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException) { }
        }

        private async void OpenNotice(object sender, RoutedEventArgs e)
        {
            var group = FriendService.JoinedGroup(_peer);
            if (group == null) return;
            DismissNotice(sender,e);
            bool admin = group.Role != GroupRole.Member;
            var request = new DialogRequest
            {
                Title = Text.Get("Social.notice"),
                Message = admin ? null : group.Announcement.Length > 0 ? group.Announcement : Text.Get("Social.unset"),
                InputHint = admin ? Text.Get("Social.notice") : null,
                Multiline = admin, InitialInput = group.Announcement, InputMaxLength = 500,
                PrimaryText = Text.Get(admin ? "Account.save" : "App.Close"),
                SecondaryText = admin ? Text.Get("Dialog.Cancel") : null,
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) == DialogChoice.Primary && admin && group.Id == _peer)
            {
                string error = await FriendService.GroupActAsync("announcement", group.Id, "text", (request.InputText ?? "").Trim());
                if (group.Id != _peer) return;
                if (_pane == PanGroup) ShowGroupProblem(error == null ? null : Problem(error), true);
                else ShowProblem(error);
            }
        }

        private async void EditAlias(object sender, RoutedEventArgs e)
        {
            var group = FriendService.JoinedGroup(_peer);
            if (group == null || group.Official) return;
            var request = new DialogRequest
            {
                Title = Text.Get("Social.alias"), InputHint = Text.Get("Social.nickname_hint"),
                InitialInput = group.Alias, InputMaxLength = 20, PrimaryText = Text.Get("Account.save"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) == DialogChoice.Primary && group.Id == _peer)
                await ActOnGroupAsync("nickname", "nickname", (request.InputText ?? "").Trim());
        }
    }
}
