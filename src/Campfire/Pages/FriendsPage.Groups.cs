using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Localization;
using Campfire.Online;
using Microsoft.Win32;
using Group = Campfire.Online.Group;

namespace Campfire.Pages
{
    /// <summary>Group chats: creating and inviting, the info pane, mentions and shared rooms.</summary>
    public partial class FriendsPage
    {
        private static readonly Regex MentionStart = new Regex(@"[@＠]([^@＠\s\[\]]{0,20})$", RegexOptions.CultureInvariant);
        private static readonly int[] MuteMinutes = { 10, 60, 1440, 10080 };
        private static readonly string[] ReportReasons = { "ad", "abuse", "adult", "fraud", "other" };
        private readonly HashSet<string> _picked = new HashSet<string>();
        private string _inviting;
        private string _infoShown;
        private readonly Dictionary<string, (PersonView View, Button More)> _memberRows = new Dictionary<string, (PersonView, Button)>();
        private int _mention;

        /// <summary>The room the user hosts, with its name, or <c>null</c>.</summary>
        internal Func<(string Name, RoomCode Code)?> HostedRoom { get; set; } = () => null;
        /// <summary>Whether a code belongs to the active room.</summary>
        internal Func<RoomCode, bool> IsCurrentRoom { get; set; } = code => false;
        /// <summary>Asks before the active room is left for another one.</summary>
        internal Func<Task<bool>> ConfirmSwitch { get; set; } = () => Task.FromResult(true);
        internal event EventHandler CurrentRoomRequested;
        internal event EventHandler<RoomCode> JoinRequested;

        private static string GroupLabel(string key) => Text.Get("Groups." + key);

        private static string RoleText(GroupRole role) => role == GroupRole.Owner ? GroupLabel("Owner") : role == GroupRole.Admin ? GroupLabel("Admin") : "";

        /// <summary>The state of the active room changed.</summary>
        internal void RoomChanged()
        {
            FriendsMotion.Spread(BtnRoom, _peer != null && FriendService.JoinedGroup(_peer) != null && HostedRoom() != null, !_instant);
        }

        // ======================== List and header ========================

        private ListRow GroupRow(Group group)
        {
            var chat = FriendService.ChatWith(group.Id);
            string detail = chat.Last != null ? FriendService.Preview(chat.Last, chat.Mentioned)
                : group.Former ? GroupLabel("Former")
                : group.CanViewMembers ? Text.Format("Groups.Size", group.Size) : "";
            string peer = group.Id;
            var row = Row(peer, () => new AvatarView(group, 36), new RowLook
            {
                Title = group.Name,
                Detail = detail,
                DetailBrush = chat.Mentioned ? "BrushRed" : "BrushGray4",
                Time = chat.Last == null ? null : ShortTime(chat.Last.Time),
                Unread = chat.Unread,
                Selected = _peer == peer && (_pane == PanChat || _pane == PanGroup),
                Quiet = group.Silent && !chat.Mentioned,
                Suffix = group.CanViewMembers ? "(" + group.Size + ")" : null,
                Official = group.Official,
                Pinned = group.Pinned,
                Tip = NameWithSize(group),
            }, made =>
            {
                made.Button.Click += (sender, e) => OpenChat(peer);
                made.Button.MouseRightButtonUp += (sender, e) =>
                {
                    e.Handled = true;
                    if (FriendService.FindGroup(peer) is Group former && former.Former)
                        ShowFormerMenu(made.Button, PlacementMode.MousePoint, former);
                    else
                        ShowPinMenu(made, peer);
                };
            });
            row.Avatar.Update(group);
            return row;
        }

        /// <summary>The name of a group followed by its number of members.</summary>
        private static string NameWithSize(Group group) => group.CanViewMembers ? group.Name + " (" + group.Size + ")" : group.Name;

        /// <summary>The menu of a group the user is no longer in.</summary>
        private void ShowFormerMenu(FrameworkElement target, PlacementMode placement, Group group) =>
            ShowMenu(target, placement, new List<(string, bool, Action)>
            {
                (GroupLabel("DeleteChat"), true, async () =>
                {
                    if (await ConfirmGroupAsync("DeleteChat", group.Name))
                        FriendService.DeleteFormerGroup(group.Id);
                }),
            });

        private readonly System.Windows.Threading.DispatcherTimer _onlineTimer =
            new System.Windows.Threading.DispatcherTimer { Interval = TimeSpan.FromSeconds(30) };
        private string _onlineGroup;
        private int _onlineRequest;

        private async void RefreshOnline(bool force = false, bool open = false)
        {
            var id = _peer != null && IsViewing(_peer) && FriendService.State == FriendsState.Online
                ? FriendService.JoinedGroup(_peer)?.Id : null;
            if (_onlineGroup != id)
            {
                _onlineRequest++;
                _onlineGroup = id;
                _onlineTimer.Stop();
                PopOnline.IsOpen = false;
                OnlineNames.Text = "";
                BtnOnline.Visibility = Visibility.Collapsed;
                if (id == null) return;
                _onlineTimer.Start();
            }
            else if (!force || id == null) return;
            int request = ++_onlineRequest;
            var data = await FriendService.OnlineMembersAsync(id, open || PopOnline.IsOpen);
            if (request != _onlineRequest) return;
            if (data == null || !IsViewing(id))
            {
                BtnOnline.Visibility = Visibility.Collapsed;
                PopOnline.IsOpen = false;
                OnlineNames.Text = "";
                return;
            }
            var (count, people) = data.Value;
            LabOnline.Text = Text.Format("Groups.OnlineCount", count);
            OnlineDot.Fill = count > 0 ? Brushes.DodgerBlue : Brushes.Gray;
            BtnOnline.Visibility = Visibility.Visible;
            OnlineNames.Text = count == 0 ? LabOnline.Text : string.Join(Environment.NewLine, people.Select(person => person.Nickname));
            if (open) PopOnline.IsOpen = true;
        }

        private void BtnOnline_Click(object sender, RoutedEventArgs e) => RefreshOnline(true, true);

        private void RenderGroupHeader(Group group)
        {
            SetText(LabPeer, NameWithSize(group));
            LabPeerState.Visibility = Visibility.Collapsed;
            if (!group.Former)
                _ = FriendService.LoadMembersAsync(group.Id);
        }

        /// <summary>Allows or refuses writing, depending on whether the user or everyone is muted.</summary>
        private void RenderMuted(Group group)
        {
            bool muted = group != null && (group.Former || group.IsMuted || group.IsSilenced);
            if (muted)
                ShowStickers(false);
            TxtMessage.IsEnabled = !muted;
            FriendsMotion.Enable(BtnStickers, !muted);
            FriendsMotion.Enable(BtnRoom, !muted);
            SetText(LabInputHint, !muted ? Label("InputHint")
                : group.Former ? GroupLabel("Former")
                : !group.IsMuted ? GroupLabel("AllMuted")
                : Text.Format("Groups.MutedUntil", group.MutedUntil.ToString(group.MutedUntil.Date == DateTime.Today ? "HH:mm" : "MM-dd HH:mm")));
            RenderInput();
        }

        // ======================== Messages ========================

        /// <summary>The user who sent a message, as far as known.</summary>
        private Person SenderOf(string by, string name)
        {
            if (by == null)
                return FriendService.Contact(_peer);
            return FriendService.MembersOf(_peer).FirstOrDefault(m => m.Person.Id == by)?.Person ?? FriendService.Find(by) ?? new Person(by, name);
        }

        private static FrameworkElement NoteRow(ChatMessage message)
        {
            string key = "Groups.Note." + message.Type;
            var label = new TextBlock
            {
                Text = Text.Has(key) ? Text.Format(key, message.Name, message.Text) : message.Text,
                FontSize = 11,
                Margin = new Thickness(24, 6, 24, 6),
                TextWrapping = TextWrapping.Wrap,
                TextAlignment = TextAlignment.Center,
                HorizontalAlignment = HorizontalAlignment.Center,
            };
            label.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray5");
            return label;
        }

        /// <summary>A shared room with the button to join it.</summary>
        private FrameworkElement RoomCard(ChatMessage message)
        {
            var title = new TextBlock { Text = FriendService.RoomTitle(message), FontSize = 13, FontWeight = FontWeights.Bold, TextTrimming = TextTrimming.CharacterEllipsis };
            title.SetResourceReference(TextBlock.ForegroundProperty, "Brush1");
            var panel = new StackPanel { Width = 210 };
            panel.Children.Add(new TextBlock { Text = GroupLabel("Room"), Style = (Style)FindResource("Quiet") });
            title.Margin = new Thickness(0, 3, 0, 0);
            panel.Children.Add(title);
            var code = RoomCode.Find(message.Extra);
            if (!message.Mine && code != null)
            {
                var join = new Button { Margin = new Thickness(0, 10, 0, 1), Height = 30, FontWeight = FontWeights.Bold, Style = (Style)FindResource("PclButtonHighlight"), Content = GroupLabel("JoinRoom") };
                join.Click += async (sender, e) =>
                {
                    if (IsCurrentRoom(code))
                        CurrentRoomRequested?.Invoke(this, EventArgs.Empty);
                    else if (await ConfirmSwitch())
                        JoinRequested?.Invoke(this, code);
                };
                panel.Children.Add(join);
            }
            var card = new Border { Padding = new Thickness(13, 10, 13, 11), CornerRadius = new CornerRadius(8), BorderThickness = new Thickness(1), Child = panel };
            card.SetResourceReference(Border.BackgroundProperty, "BrushSurface");
            card.SetResourceReference(Border.BorderBrushProperty, "Brush6");
            return card;
        }

        private async void BtnRoom_Click(object sender, RoutedEventArgs e)
        {
            var group = _peer == null ? null : FriendService.FindGroup(_peer);
            var room = HostedRoom();
            if (group == null || room == null)
                return;
            if (!await Dialogs.Of(this).ConfirmAsync(GroupLabel("ShareRoom"), Text.Format("Groups.Confirm.Room", group.Name), Label("Send")))
                return;
            _atBottom = true;
            _ = FriendService.SendRoomAsync(group.Id, room.Value.Name, room.Value.Code.Code);
        }

        // ======================== Mentions ========================

        private void Mention(string nickname)
        {
            if (!TxtMessage.IsEnabled || _peer == null || FriendService.FindGroup(_peer)?.CanViewMembers != true)
                return;
            Insert(new[] { ("@" + nickname + " ", (string)null) });
            TxtMessage.Focus();
        }

        /// <summary>The @ sign right before the cursor, with the start of a name.</summary>
        private Match TypedMention() => MentionStart.Match(TextBetween(TxtMessage.Document.ContentStart, TxtMessage.CaretPosition));

        /// <summary>Shows the members that fit what was typed after an @ sign.</summary>
        private void UpdateMentions()
        {
            var match = _peer != null && FriendService.FindGroup(_peer)?.CanViewMembers == true ? TypedMention() : Match.Empty;
            var rows = new List<FrameworkElement>();
            if (match.Success)
            {
                string query = match.Groups[1].Value;
                rows.AddRange(FriendService.MembersOf(_peer)
                    .Where(member => member.Person.Id != FriendService.Me?.Id && member.Person.Nickname.IndexOf(query, StringComparison.CurrentCultureIgnoreCase) >= 0)
                    .Select(member => MentionRow(member.Person)));
            }
            if (rows.Count == 0)
            {
                // The list keeps its rows while the popup fades out.
                PopMentions.IsOpen = false;
                return;
            }
            FriendsMotion.Reorder(ListMentions, rows);
            if (!TxtMessage.IsKeyboardFocused)
                PopMentions.IsOpen = false;
            else if (!PopMentions.IsOpen)
                OpenPopup(PopMentions);
            SelectMention(0);
        }

        /// <summary>The line of a member; a line that is already in the list is used again.</summary>
        private Button MentionRow(Person person)
        {
            string key = person.Id + person.AvatarTag + person.Nickname;
            var row = ListMentions.Children.Cast<Button>().FirstOrDefault(shown => key.Equals(ListMotion.GetKey(shown)));
            if (row != null)
                return row;
            var line = new DockPanel();
            line.Children.Add(new AvatarView(person, 24) { VerticalAlignment = VerticalAlignment.Center });
            line.Children.Add(new TextBlock { Text = person.Nickname, FontSize = 13, Margin = new Thickness(8, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis });
            row = new Button { Style = (Style)FindResource("PclEntry"), Padding = new Thickness(8, 5, 8, 5), Focusable = false, Content = line, Tag = person.Nickname };
            row.Click += (sender, e) => PickMention((string)((Button)sender).Tag);
            ListMotion.SetKey(row, key);
            return row;
        }

        private void SelectMention(int index)
        {
            int count = ListMentions.Children.Count;
            if (count == 0)
                return;
            _mention = (index + count) % count;
            for (int i = 0; i < count; i++)
            {
                var row = (Button)ListMentions.Children[i];
                FriendsMotion.Paint(row, BackgroundProperty, i == _mention ? "Brush7" : null);
                if (i == _mention)
                    row.BringIntoView();
            }
        }

        private void PickMention(string nickname)
        {
            PopMentions.IsOpen = false;
            var match = TypedMention();
            var start = TxtMessage.CaretPosition;
            for (int i = match.Success ? new StringInfo(match.Value).LengthInTextElements : 0; i > 0 && start != null; i--)
                start = start.GetNextInsertionPosition(LogicalDirection.Backward);
            if (start != null)
                TxtMessage.Selection.Select(start, TxtMessage.CaretPosition);
            Mention(nickname);
        }

        /// <summary>Handles the keys of the open member list; returns whether the key was used.</summary>
        private bool MentionKey(Key key)
        {
            if (!PopMentions.IsOpen)
                return false;
            if (key == Key.Up || key == Key.Down)
                SelectMention(_mention + (key == Key.Up ? -1 : 1));
            else if (key == Key.Enter || key == Key.Tab)
                PickMention((string)((Button)ListMentions.Children[_mention]).Tag);
            else if (key == Key.Escape)
                PopMentions.IsOpen = false;
            else
                return false;
            return true;
        }

        // ======================== Creating and inviting ========================

        /// <summary>Opens the pane that creates a group, or invites friends to <paramref name="group"/>.</summary>
        private void ShowInvite(string group)
        {
            if (_pane == PanInvite && _inviting != group)
                Motion.Exchange(PanInvite, () => FillInvite(group));
            else
                FillInvite(group);
            ShowPane(PanInvite);
            if (group == null)
                TxtGroupName.Focus();
        }

        private void FillInvite(string group)
        {
            _inviting = group;
            _picked.Clear();
            LabInvite.Text = GroupLabel(group == null ? "New" : "Choose");
            BtnInviteBack.Visibility = group == null ? Visibility.Collapsed : Visibility.Visible;
            TxtGroupName.Visibility = LabChoose.Visibility = group == null ? Visibility.Visible : Visibility.Collapsed;
            BtnInvite.Content = GroupLabel(group == null ? "Create" : "InviteButton");
            TxtGroupName.Clear();
            ShowInviteProblem(null);
            ListPick.Children.Clear();
            foreach (var friend in FriendService.Friends
                         .Where(f => group == null || FriendService.MembersOf(group).All(m => m.Person.Id != f.Id))
                         .OrderBy(f => f.Nickname, StringComparer.CurrentCultureIgnoreCase))
                ListPick.Children.Add(PickRow(friend));
            LabNoPick.Visibility = ListPick.Children.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
            RenderInvite();
        }

        private Button PickRow(Person friend)
        {
            var check = new CheckBox { Style = (Style)FindResource("PclCheckBox"), IsHitTestVisible = false, Focusable = false, VerticalAlignment = VerticalAlignment.Center };
            var line = new DockPanel();
            line.Children.Add(check);
            line.Children.Add(new AvatarView(friend, 30) { VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(8, 0, 0, 0) });
            line.Children.Add(new TextBlock { Text = friend.Nickname, FontSize = 13, Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis });
            var row = new Button { Style = (Style)FindResource("PclEntry"), Padding = new Thickness(8, 6, 8, 6), Content = line };
            row.Click += (sender, e) =>
            {
                check.IsChecked = check.IsChecked != true;
                if (!_picked.Remove(friend.Id))
                    _picked.Add(friend.Id);
                RenderInvite();
            };
            return row;
        }

        private void RenderInvite()
        {
            if (BtnInvite != null)
                FriendsMotion.Enable(BtnInvite, _inviting == null ? TxtGroupName.Text.Trim().Length > 0 : _picked.Count > 0);
        }

        private void ShowInviteProblem(string error)
        {
            Motion.ShowMessage(LabInviteProblem, error == null ? "" : Problem(error));
        }

        private void TxtGroupName_TextChanged(object sender, TextChangedEventArgs e)
        {
            RenderInvite();
        }

        private void BtnInviteBack_Click(object sender, RoutedEventArgs e)
        {
            ShowPane(PanGroup);
        }

        private async void BtnInvite_Click(object sender, RoutedEventArgs e)
        {
            string group = _inviting, error;
            FriendsMotion.Enable(BtnInvite, false);
            ShowInviteProblem(null);
            if (group == null)
            {
                string created;
                (error, created) = await FriendService.CreateGroupAsync(TxtGroupName.Text.Trim(), _picked);
                if (error == null && _pane == PanInvite)
                    OpenChat(created);
            }
            else
            {
                error = await FriendService.GroupActAsync("invite", group, "users", _picked.ToArray());
                if (error == null && _pane == PanInvite)
                {
                    ShowPane(PanGroup);
                    ShowGroupProblem(GroupLabel("Invited"), false);
                }
            }
            ShowInviteProblem(error);
            RenderInvite();
        }

        // ======================== Group info ========================

        private void ShowGroupInfo()
        {
            // The pane is filled before it comes in.
            AtOnce(() =>
            {
                ShowGroupProblem(null, false);
                _infoShown = null;
                RenderGroupInfo(true);
            });
            ShowPane(PanGroup);
        }

        private void ShowGroupProblem(string text, bool isError)
        {
            Note(LabGroupProblem, text, isError ? "BrushRed" : "BrushGreen");
        }

        /// <param name="opening">Whether the pane is filled for the group that is about to be shown.</param>
        private void RenderGroupInfo(bool opening = false)
        {
            var group = _peer == null ? null : FriendService.FindGroup(_peer);
            if (group == null || (_pane != PanGroup && !opening))
                return;
            if (group.CanViewMembers)
                _ = FriendService.LoadMembersAsync(group.Id);
            var members = group.CanViewMembers ? FriendService.MembersOf(group.Id) : Array.Empty<GroupMember>();

            // The rows are built again only when something in them changed.
            string shown = string.Join("\n", members.Select(m => m.Person.Id + m.Person.Nickname + m.Role + m.IsMuted + FriendService.Avatar(m.Person)?.GetHashCode()
                               + (FriendService.Find(m.Person.Id) != null)))
                           + group.Id + group.Alias + group.AnnouncementVersion + group.Name + group.Size + group.Role + group.Silent + group.Pinned + group.AllMuted + group.Approval + group.Searchable + FriendService.Community + FriendService.Avatar(group.Id, group.AvatarTag)?.GetHashCode();
            if (shown == _infoShown)
                return;
            _infoShown = shown;

            bool admin = group.Role != GroupRole.Member;
            if (opening || !(GroupAvatar.Content is AvatarView picture))
                GroupAvatar.Content = new AvatarView(group, 48);
            else
                picture.Update(group);
            AliasSetting.Visibility = ShownWhen(!group.Official);
            GroupAlias.Text = group.Alias.Length == 0 ? Text.Get("Social.unset") : group.Alias;
            GroupNotice.Text = FirstLine(group.Announcement);
            SetText(LabGroupName, group.Name);
            LabGroupSize.Visibility = ShownWhen(group.CanViewMembers);
            SetText(LabGroupSize, group.CanViewMembers ? Text.Format("Groups.Size", group.Size) : "");
            PanMemberHeading.Visibility = BoxMembers.Visibility = ShownWhen(group.CanViewMembers);
            LabGroupNumber.Text = Text.Format("Groups.Number", group.Number);
            FriendsMotion.ChangeContent(BtnCopyNumber, Label("Copy"), !_instant);
            Unfold(PanGroupNumber, group.Number > 0);
            FriendsMotion.Spread(BtnRename, admin, !_instant);
            FriendsMotion.Spread(BtnGroupAvatar, admin, !_instant);
            FriendsMotion.Spread(BtnGroupAvatarDefault, admin && group.AvatarTag.Length > 0, !_instant);
            ChkSilent.IsChecked = group.Silent;
            ChkPinned.IsChecked = group.Pinned;
            TagGroupOfficial.Visibility = ShownWhen(group.Official);
            BtnMembersInvite.Visibility = ShownWhen(!group.Official);
            Unfold(PanMuteAll, admin && !group.Official);
            ChkMuteAll.IsChecked = group.AllMuted;
            ChkApproval.IsChecked = group.Approval;
            ChkSearchable.Visibility = ShownWhen(FriendService.Community && group.Role == GroupRole.Owner && !group.Official);
            ChkSearchable.IsChecked = group.Searchable;
            FriendsMotion.Spread(BtnReport, group.Role != GroupRole.Owner && !group.Official, !_instant);
            BtnLeave.Visibility = ShownWhen(!group.Official);
            FriendsMotion.ChangeContent(BtnLeave, GroupLabel(group.Role == GroupRole.Owner ? "Disband" : "Leave"), !_instant);
            if (group.CanViewMembers)
                ShowMembers(group, members);
            else
            {
                _memberRows.Clear();
                ListMembers.Children.Clear();
            }
        }

        /// <summary>Fills the member list. The row of a member who stays is used again.</summary>
        private void ShowMembers(Group group, IReadOnlyList<GroupMember> members)
        {
            foreach (string gone in _memberRows.Keys.Where(key => members.All(m => group.Id + m.Person.Id != key)).ToList())
                _memberRows.Remove(gone);
            var rows = new List<FrameworkElement>();
            foreach (var member in members)
            {
                string key = group.Id + member.Person.Id, user = member.Person.Id;
                string detail = string.Join(" · ", new[] { RoleText(member.Role), member.IsMuted ? GroupLabel("MutedMark") : "" }.Where(s => s.Length > 0));
                if (!_memberRows.TryGetValue(key, out var row))
                {
                    var more = new Button { Style = (Style)FindResource("IconButton"), ToolTip = Label("More"), Content = MoreGlyph() };
                    more.Click += (sender, e) =>
                    {
                        var current = FriendService.FindGroup(group.Id);
                        var person = FriendService.MembersOf(group.Id).FirstOrDefault(m => m.Person.Id == user);
                        if (current != null && person != null)
                            ShowMenu(more, PlacementMode.Bottom, MemberActions(current, person));
                    };
                    _memberRows[key] = row = (PersonRow(member.Person, detail, more), more);
                    ((DockPanel)row.View.Row).Background = Brushes.Transparent;
                    BindMember(row.View.Row, group.Id, member.Person);
                    ListMotion.SetKey(row.View.Row, key);
                }
                row.More.Visibility = ShownWhen(user != FriendService.Me?.Id);
                row.View.Avatar.Update(member.Person);
                row.View.Show(member.Person.Nickname, detail, !_instant);
                rows.Add(row.View.Row);
            }
            if (_instant)
                FriendsMotion.Reorder(ListMembers, rows, false);
            else
                BoxMembers.Change(() => FriendsMotion.Reorder(ListMembers, rows, true, false));
        }

        private void BindMember(FrameworkElement target, string groupId, Person user)
        {
            CommunityDrawer.Bind(target, user, () =>
            {
                var group = FriendService.FindGroup(groupId);
                var member = FriendService.MembersOf(groupId).FirstOrDefault(m => m.Person.Id == user.Id);
                return group == null || member == null || _peer != groupId ? null : MemberActions(group, member).Skip(1);
            });
        }

        private System.Windows.Shapes.Path MoreGlyph() => new System.Windows.Shapes.Path
        {
            Style = (Style)FindResource("Glyph"),
            StrokeThickness = 2.6,
            Data = Geometry.Parse("M3,8 L3.01,8 M8,8 L8.01,8 M13,8 L13.01,8"),
        };

        /// <summary>What the user can do with a member.</summary>
        private List<(string Label, bool Danger, Action Run)> MemberActions(Group group, GroupMember member)
        {
            var actions = new List<(string, bool, Action)>();
            var person = member.Person;
            if (person.Id == FriendService.Me?.Id)
                return actions;
            if (FriendService.Find(person.Id) != null)
                actions.Add((Label("Chat"), false, () => OpenChat(person.Id)));
            else
                actions.Add((Label("AddButton"), false, () => _ = AddMemberAsync(person)));
            if (group.Role == GroupRole.Owner)
            {
                bool isAdmin = member.Role == GroupRole.Admin;
                actions.Add((GroupLabel(isAdmin ? "Demote" : "Promote"), false, () => _ = ActOnGroupAsync("role", "admin", !isAdmin, person.Id)));
                actions.Add((GroupLabel("Transfer"), false, async () =>
                {
                    if (await ConfirmGroupAsync("Transfer", person.Nickname))
                        await ActOnGroupAsync("owner", null, null, person.Id);
                }));
            }
            if (group.Role > member.Role && !group.Official)
            {
                if (member.IsMuted)
                    actions.Add((GroupLabel("Unmute"), false, () => _ = ActOnGroupAsync("mute", "minutes", 0, person.Id)));
                else
                    actions.Add((GroupLabel("Mute"), false, () => _ = MuteAsync(person)));
                actions.Add((GroupLabel("Kick"), true, async () =>
                {
                    if (await ConfirmGroupAsync("Kick", person.Nickname))
                        await ActOnGroupAsync("kick", null, null, person.Id);
                }));
            }
            return actions;
        }

        private Task<bool> ConfirmGroupAsync(string action, string name) =>
            Dialogs.Of(this).ConfirmAsync(GroupLabel(action), Text.Format("Groups.Confirm." + action, name), GroupLabel(action + ".Button"));

        private async Task<bool> ActOnGroupAsync(string action, string field = null, object value = null, string user = null)
        {
            string group = _peer;
            string error = await FriendService.GroupActAsync(action, group, field, value, user);
            if (group == _peer)
                ShowGroupProblem(error == null ? null : Problem(error), true);
            return error == null;
        }

        private async Task AddMemberAsync(Person person)
        {
            var (error, relation) = await FriendService.AddAsync(person.Id, "");
            ShowGroupProblem(error != null ? Problem(error) : Label("Found." + relation), error != null);
        }

        private async Task MuteAsync(Person person)
        {
            var request = new DialogRequest
            {
                Title = GroupLabel("Mute"),
                Message = Text.Format("Groups.Confirm.Mute", person.Nickname),
                Options = MuteMinutes.Select(minutes => GroupLabel("Mute." + minutes)).ToArray(),
                PrimaryText = GroupLabel("Mute"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) == DialogChoice.Primary)
                await ActOnGroupAsync("mute", "minutes", MuteMinutes[Math.Max(0, request.SelectedOption)], person.Id);
        }

        private void BtnGroupBack_Click(object sender, RoutedEventArgs e)
        {
            ShowPane(PanChat);
            ShowChat();
        }

        private void BtnMembersInvite_Click(object sender, RoutedEventArgs e)
        {
            ShowInvite(_peer);
        }

        private async void BtnRename_Click(object sender, RoutedEventArgs e)
        {
            var request = new DialogRequest
            {
                Title = GroupLabel("Rename"),
                InputHint = GroupLabel("NameHint"),
                InputMaxLength = Group.NameLimit,
                PrimaryText = Text.Get("Account.save"),
                SecondaryText = Text.Get("Dialog.Cancel"),
                FocusPrimary = true,
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) == DialogChoice.Primary)
                await ActOnGroupAsync("rename", "name", (request.InputText ?? "").Trim());
        }

        private async void BtnGroupAvatar_Click(object sender, RoutedEventArgs e)
        {
            string avatar = "";
            if (sender == BtnGroupAvatar)
            {
                var picker = new OpenFileDialog { Filter = "PNG / JPEG|*.png;*.jpg;*.jpeg" };
                if (picker.ShowDialog() != true)
                    return;
                try
                {
                    using (var input = picker.OpenFile())
                        avatar = AccountPage.EncodeAvatar(AccountPage.LoadAvatar(input));
                }
                catch (Exception ex) when (ex is IOException || ex is NotSupportedException || ex is ArgumentException || ex is InvalidOperationException
                                           || ex is FormatException || ex is UnauthorizedAccessException || ex is OutOfMemoryException
                                           || ex is System.Runtime.InteropServices.COMException)
                {
                    avatar = null;
                }
                if (avatar == null)
                {
                    ShowGroupProblem(Problem("avatar"), true);
                    return;
                }
            }
            await ActOnGroupAsync("avatar", "avatar", avatar);
        }

        private void BtnCopyNumber_Click(object sender, RoutedEventArgs e)
        {
            var group = FriendService.FindGroup(_peer);
            if (group != null && CopyText(group.Number.ToString()))
                FriendsMotion.ChangeContent(BtnCopyNumber, Label("Copied"));
        }

        private async void ChkSilent_Click(object sender, RoutedEventArgs e)
        {
            await ActOnGroupAsync("silent", "silent", ChkSilent.IsChecked == true);
            _infoShown = null;
            RenderGroupInfo();
        }

        private async void ChkSearchable_Click(object sender, RoutedEventArgs e)
        {
            ChkSearchable.IsEnabled = false;
            await ActOnGroupAsync("searchable", "on", ChkSearchable.IsChecked == true);
            ChkSearchable.IsEnabled = true;
            ChkSearchable.IsChecked = FriendService.FindGroup(_peer)?.Searchable == true;
        }

        private async void ChkApproval_Click(object sender, RoutedEventArgs e)
        {
            await ActOnGroupAsync("approval", "needed", ChkApproval.IsChecked == true);
            ChkApproval.IsChecked = FriendService.FindGroup(_peer)?.Approval;
        }

        private async void ChkMuteAll_Click(object sender, RoutedEventArgs e)
        {
            await ActOnGroupAsync("muteall", "muted", ChkMuteAll.IsChecked == true);
            _infoShown = null;
            RenderGroupInfo();
        }

        private async void BtnGroupClear_Click(object sender, RoutedEventArgs e)
        {
            var group = FriendService.FindGroup(_peer);
            if (group != null && await Dialogs.Of(this).ConfirmAsync(Label("Clear"), Text.Format("Groups.Confirm.Clear", group.Name), Label("Clear.Button")))
                await ActOnGroupAsync("clear");
        }

        private void BtnReport_Click(object sender, RoutedEventArgs e) => ReportContent(null);

        private async void ReportContent(ChatMessage message)
        {
            var peer = _peer;
            var group = FriendService.FindGroup(peer);
            if (group == null && message == null) return;
            var request = new DialogRequest
            {
                Title = GroupLabel(message == null ? "Report" : "MessageReport"),
                Message = message == null ? Text.Format("Groups.Report.Message", group.Name) : GroupLabel("MessageEvidence"),
                Options = ReportReasons.Select(reason => GroupLabel("Report." + reason)).ToArray(),
                InputHint = GroupLabel("Report.Note"),
                InputMaxLength = 200,
                PrimaryText = GroupLabel("Report.Button"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) != DialogChoice.Primary)
                return;
            string reason = ReportReasons[Math.Max(0, request.SelectedOption)];
            string note = (request.InputText ?? "").Trim();
            string error = message == null
                ? await FriendService.ReportGroupAsync(peer, reason, note)
                : await FriendService.ReportMessageAsync(peer, group != null, message.Id, reason, note);
            if (peer == _peer && message != null)
                Note(LabProblem, error == null ? GroupLabel("Reported") : Problem(error), error == null ? "BrushGreen" : "BrushRed");
            else if (peer == _peer)
                ShowGroupProblem(error == null ? GroupLabel("Reported") : Problem(error), error != null);
        }

        private async void ChkPinned_Click(object sender, RoutedEventArgs e) => await ActOnGroupAsync("pin", "pinned", ChkPinned.IsChecked == true);

        private async void BtnLeave_Click(object sender, RoutedEventArgs e)
        {
            var group = FriendService.FindGroup(_peer);
            if (group == null)
                return;
            bool owner = group.Role == GroupRole.Owner;
            if (await ConfirmGroupAsync(owner ? "Disband" : "Leave", group.Name))
                await ActOnGroupAsync(owner ? "disband" : "leave");
        }

        // ======================== Invites received ========================

        private Button InviteButton(string label, string style, string action, Group invite)
        {
            var button = new Button { Style = (Style)FindResource(style), Content = label, Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            if (style == "PclButtonHighlight")
            {
                button.Height = 28;
                button.MinWidth = 64;
            }
            button.Click += async (sender, e) =>
            {
                FriendsMotion.Enable(button, false);
                string error = await FriendService.GroupActAsync(action, invite.Id);
                FriendsMotion.Enable(button, true);
                Note(LabInvitesProblem, error == null ? null : Problem(error), "BrushRed");
                if (error == null && action == "accept" && _pane == PanRequests && FriendService.FindGroup(invite.Id) != null)
                    OpenChat(invite.Id);
            };
            return button;
        }

        /// <summary>Shows the requests to join; new rows open and answered ones close.</summary>
        private void RenderJoinRequests()
        {
            var requests = FriendService.JoinRequests;
            _joinRows.Show(requests, request => request.Key, request => PersonRow(request.Person, Text.Format("Groups.JoinRequest", request.GroupName),
                AnswerButton(Label("Decline"), "PclTextButton", "refuse", request),
                AnswerButton(Label("Accept"), "PclButtonHighlight", "approve", request)), (view, request) =>
                {
                    view.Avatar.Update(request.Person);
                    view.Show(request.Person.Nickname, Text.Format("Groups.JoinRequest", request.GroupName), !_instant);
                }, !_instant);
            FoldJoinRequests.Set(requests.Count > 0, !_instant);
        }

        private Button AnswerButton(string label, string style, string action, JoinRequest request)
        {
            var button = new Button { Style = (Style)FindResource(style), Content = label, Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            if (style == "PclButtonHighlight")
            {
                button.Height = 28;
                button.MinWidth = 64;
            }
            button.Click += async (sender, e) =>
            {
                FriendsMotion.Enable(button, false);
                string error = await FriendService.GroupActAsync(action, request.Group, user: request.Person.Id);
                FriendsMotion.Enable(button, true);
                Note(LabInvitesProblem, error == null ? null : Problem(error), "BrushRed");
            };
            return button;
        }

        private void RenderInvites()
        {
            var invites = FriendService.Invites;
            string Detail(Group invite) => Text.Format("Groups.InviteFrom", invite.Sender) + " · " + Text.Format("Groups.Size", invite.Size);
            _inviteRows.Show(invites, invite => invite.Id, invite => PersonRow(new AvatarView(invite, 36), invite.Name, Detail(invite),
                InviteButton(Label("Decline"), "PclTextButton", "decline", invite),
                InviteButton(GroupLabel("Join"), "PclButtonHighlight", "accept", invite)), (view, invite) =>
                {
                    view.Avatar.Update(invite);
                    view.Show(invite.Name, Detail(invite), !_instant);
                }, !_instant);
            FoldInvites.Set(invites.Count > 0, !_instant);
        }

        // ======================== Menus ========================

        /// <summary>Opens a small menu next to <paramref name="target"/>, with <paramref name="top"/> above the entries; returns it.</summary>
        internal static Popup ShowMenu(FrameworkElement target, PlacementMode placement, IEnumerable<(string Label, bool Danger, Action Run)> actions,
            FrameworkElement top = null)
        {
            var list = new StackPanel();
            if (top != null)
                list.Children.Add(top);
            var border = new Border { MinWidth = 130, Margin = new Thickness(6), Padding = new Thickness(4), CornerRadius = new CornerRadius(6), BorderThickness = new Thickness(1), Child = list };
            border.SetResourceReference(Border.BackgroundProperty, "BrushSurface");
            border.SetResourceReference(Border.BorderBrushProperty, "Brush6");
            var popup = new Popup { PlacementTarget = target, Placement = placement, StaysOpen = false, AllowsTransparency = true, Child = new Grid { Children = { border } } };
            foreach (var (label, danger, run) in actions)
            {
                var entry = new Button { Padding = new Thickness(10, 7, 10, 7), FontSize = 13, Style = (Style)target.FindResource("PclEntry"), Content = label };
                if (danger)
                    entry.SetResourceReference(ForegroundProperty, "BrushRed");
                entry.Click += (sender, e) =>
                {
                    popup.IsOpen = false;
                    run();
                };
                list.Children.Add(entry);
            }
            OpenPopup(popup);
            return popup;
        }
    }
}
