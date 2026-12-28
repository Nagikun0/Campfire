using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>
    /// Friends and groups: the list on the left, and on the right the chat, the search for new friends, the requests, the
    /// options or a group's settings.
    /// </summary>
    public partial class FriendsPage : UserControl
    {
        private const int MessageLimit = 500;
        private static readonly TimeSpan TimeGap = TimeSpan.FromMinutes(5);
        /// <summary>How long after opening a chat its messages count as the first ones.</summary>
        private static readonly TimeSpan OpeningTime = TimeSpan.FromMilliseconds(250);

        private readonly Dictionary<string, MessageView> _rows = new Dictionary<string, MessageView>();
        private readonly Dictionary<string, FrameworkElement> _times = new Dictionary<string, FrameworkElement>();
        private readonly Dictionary<string, ListRow> _listRows = new Dictionary<string, ListRow>();
        private readonly FoldList _requestRows, _blockedRows, _inviteRows, _joinRows;
        private readonly Dictionary<string, List<(string Text, string Sticker)>> _drafts = new Dictionary<string, List<(string, string)>>();
        private string _peer;
        private FrameworkElement _pane;
        private string _listed;
        private bool _atBottom = true;
        private bool _loading;
        /// <summary>Whether the page has given way to the note about the missing connection.</summary>
        private bool _away;
        /// <summary>Whether changes are drawn without animations.</summary>
        private bool _instant;
        /// <summary>Whether the newest messages of the open chat have been drawn.</summary>
        private bool _filled;
        private bool _stickersOpen, _offlineShown, _foundShown;
        private DateTime _openedAt;
        private readonly DispatcherTimer _offline = new DispatcherTimer { Interval = TimeSpan.FromSeconds(6) };
        private Person _found;
        private string _foundRelation;

        public FriendsPage()
        {
            InitializeComponent();
            _requestRows = new FoldList(ListRequests);
            _blockedRows = new FoldList(ListBlocked);
            _inviteRows = new FoldList(ListInvites);
            _joinRows = new FoldList(ListJoinRequests);
            _pane = PanEmpty;
            ResetInput();
            _onlineTimer.Tick += (sender, e) => RefreshOnline(true);
            _offline.Tick += (sender, e) =>
            {
                _offline.Stop();
                _offlineShown = true;
                Motion.Unfold(LabOffline, true);
            };
            FriendService.Changed += Render;
            FriendService.ChatChanged += peer =>
            {
                if (peer == _peer)
                    ShowChat();
            };
            FriendService.IsViewing = IsViewing;
            Text.LanguageChanged += (sender, e) =>
            {
                _listed = _infoShown = null;
                _rows.Clear();
                _times.Clear();
                ListMessages.Children.Clear();
                _listRows.Clear();
                ListFriends.Children.Clear();
                _memberRows.Clear();
                foreach (var list in new[] { _requestRows, _blockedRows, _inviteRows, _joinRows })
                    list.Clear();
                AtOnce(() =>
                {
                    Render();
                    RenderMessages();
                    RenderFound();
                });
            };
            IsVisibleChanged += (sender, e) =>
            {
                Watch();
                // The warm-up drawing at start does not load anything.
                if (!IsVisible || !IsHitTestVisible)
                    return;
                AtOnce(() =>
                {
                    Render();
                    ShowChat();
                });
            };
            Loaded += (sender, e) =>
            {
                var window = Window.GetWindow(this);
                if (window == null)
                    return;
                window.Activated += (s, args) =>
                {
                    Watch();
                    ShowChat();
                };
                window.Deactivated += (s, args) => Watch();
            };
            Render();
        }

        /// <summary>Keeps the friend list fresh while this page is shown in the active window.</summary>
        private void Watch()
        {
            FriendService.Watching = IsVisible && IsHitTestVisible && Window.GetWindow(this)?.IsActive == true;
            RefreshOnline();
        }

        /// <summary>Raised when the user wants to sign in.</summary>
        internal event EventHandler SignInRequested;

        /// <summary>Opens the chat with a friend or group; <c>null</c> opens the requests.</summary>
        internal void Open(string peer)
        {
            if (peer == null)
                ShowPane(PanRequests);
            else if (IsKnown(peer))
                OpenChat(peer);
        }

        private static bool IsKnown(string peer) => FriendService.Contact(peer) != null || FriendService.FindGroup(peer) != null;

        private bool IsViewing(string peer)
        {
            var window = Window.GetWindow(this);
            return peer == _peer && _pane == PanChat && IsVisible && IsHitTestVisible && window != null && window.IsActive
                   && window.WindowState != WindowState.Minimized;
        }

        private static string Label(string key) => Text.Get("Friends." + key);

        private static string Problem(string error) => error == "nickname" || error == "nickname_blocked" ? Text.Get("Social.invalid_name") :
            error == "message_gone" ? Text.Get("Social.missing") : Text.Get(Text.Has("Friends.Error." + error) ? "Friends.Error." + error : "Friends.Error.unavailable");

        // ======================== Page ========================

        /// <summary>Whether the lists of the account have arrived.</summary>
        private static bool HasLists => FriendService.Me != null;

        private static Visibility ShownWhen(bool condition) => condition ? Visibility.Visible : Visibility.Collapsed;

        /// <summary>Runs a change without animations.</summary>
        private void AtOnce(Action change)
        {
            bool before = _instant;
            _instant = true;
            try
            {
                change();
            }
            finally
            {
                _instant = before;
            }
        }

        private void SetText(TextBlock label, string text)
        {
            if (_instant)
                label.Text = text;
            else
                Motion.ChangeText(label, text);
        }

        private void Unfold(FrameworkElement element, bool shown) => FriendsMotion.Unfold(element, shown, !_instant);

        private void Note(TextBlock label, string text, string brush) => FriendsMotion.Note(label, text, brush, !_instant);

        private void Render()
        {
            var state = FriendService.State;
            bool away = state == FriendsState.SignedOut || state == FriendsState.Banned || state == FriendsState.Unsupported;
            RefreshOnline();
            if (away)
            {
                SetText(LabAway, Label(state == FriendsState.Banned ? "Banned" : state == FriendsState.Unsupported ? "Unsupported" : "SignedOut"));
                Unfold(BtnSignIn, state == FriendsState.SignedOut);
            }
            if (away != _away)
            {
                _away = away;
                Motion.SwitchPane(away ? PanMain : PanAway, away ? PanAway : PanMain, away ? -1 : 1, IsVisible && !_instant);
            }
            if (away)
            {
                if (state == FriendsState.SignedOut)
                {
                    _drafts.Clear();
                    _rows.Clear();
                    _peer = null;
                    ShowPane(PanEmpty);
                }
                return;
            }

            Unfold(PanConnecting, state != FriendsState.Online && !HasLists);
            RenderOffline(state != FriendsState.Online && HasLists);
            FriendsMotion.Enable(BtnAdd, HasLists);
            if (HasLists && _peer != null && !IsKnown(_peer))
            {
                // The chat keeps its last look while its pane leaves.
                _peer = null;
                _rows.Clear();
                ResetInput();
                if (_pane == PanChat || _pane == PanGroup || (_pane == PanInvite && _inviting != null))
                    ShowPane(PanEmpty);
            }
            if (_peer != null && FriendService.FindGroup(_peer)?.Former == true && (_pane == PanGroup || (_pane == PanInvite && _inviting != null)))
                ShowPane(PanChat);
            RenderFriends();
            RenderPeer();
            RenderRequests();
            RenderInvites();
            RenderJoinRequests();
            RenderGroupInfo();
            ShowOptions();
            LabHandle.Text = Text.Format("Friends.MyHandle", FriendService.Handle);
            LabHandle.Visibility = BtnCopyHandle.Visibility = ShownWhen(HasLists);
            if (!HasLists)
                return;
            if (_peer != null && _pane == PanChat && _roster != FriendService.MembersOf(_peer)) RenderMessages();
            foreach (var row in _rows)
                row.Value.Avatar?.Update(row.Key[0] == '1' ? FriendService.Me : SenderOf(row.Value.Message.By, row.Value.Message.Name));
        }

        /// <summary>Shows a small line under the list once the connection has been missing for a moment.</summary>
        private void RenderOffline(bool offline)
        {
            if (!offline)
            {
                _offline.Stop();
                _offlineShown = false;
                Unfold(LabOffline, false);
            }
            else if (!_offlineShown && !_offline.IsEnabled)
            {
                _offline.Start();
            }
        }

        private void ShowPane(FrameworkElement pane)
        {
            PopMore.IsOpen = false;
            if (pane == _pane)
                return;
            var before = _pane;
            _pane = pane;
            RefreshOnline();
            Motion.SwitchPane(before, pane, DepthOf(pane) >= DepthOf(before) ? 1 : -1, IsVisible && !_instant);
            _listed = null;
            RenderFriends();
        }

        /// <summary>How far a pane is from the empty one; deeper panes come in from the right.</summary>
        private int DepthOf(FrameworkElement pane) =>
            pane == PanEmpty ? 0 : pane == PanGroup ? 2 : pane == PanInvite && _inviting != null ? 3 : 1;

        private void BtnSignIn_Click(object sender, RoutedEventArgs e)
        {
            SignInRequested?.Invoke(this, EventArgs.Empty);
        }

        // ======================== Friend list ========================

        /// <summary>What a friend is doing, in one line.</summary>
        private static string StateText(Person friend)
        {
            if (!friend.Online)
                return Label("Offline");
            string key = friend.Activity == "game" ? "Playing" : friend.Activity == "host" ? "Hosting" : friend.Activity == "guest" ? "InRoom" : null;
            if (key == null)
                return Label("Online");
            return friend.ActivityDetail.Length > 0 ? Text.Format("Friends." + key, friend.ActivityDetail) : Label(key + "Plain");
        }

        internal static string ShortTime(DateTime time)
        {
            if (time.Date == DateTime.Today)
                return time.ToString("HH:mm");
            if (time.Date == DateTime.Today.AddDays(-1))
                return Label("Yesterday");
            return time.ToString(time.Year == DateTime.Today.Year ? "MM-dd" : "yyyy-MM-dd");
        }

        private void RenderFriends()
        {
            string query = TxtFilter.Text.Trim();
            var friends = FriendService.Contacts
                .Where(f => query.Length == 0 || f.Nickname.IndexOf(query, StringComparison.OrdinalIgnoreCase) >= 0)
                .OrderByDescending(f => f.Online)
                .ThenBy(f => f.Nickname, StringComparer.CurrentCultureIgnoreCase)
                .ToList();
            var groups = FriendService.Groups.Where(g => query.Length == 0 || g.Name.IndexOf(query, StringComparison.OrdinalIgnoreCase) >= 0).ToList();

            // The rows are built again only when something in them changed.
            var content = new StringBuilder().Append(FriendService.PendingRequests).Append(_pane.Name).Append(_peer);
            foreach (var friend in friends)
            {
                var chat = FriendService.ChatWith(friend.Id);
                content.Append('\n').Append(friend.Id).Append(friend.Nickname).Append(friend.Pinned).Append(friend.Online).Append(friend.Activity).Append(friend.ActivityDetail)
                    .Append(chat.Unread).Append(chat.Last?.Id).Append(FriendService.Avatar(friend)?.GetHashCode());
            }
            foreach (var group in groups)
            {
                var chat = FriendService.ChatWith(group.Id);
                content.Append('\n').Append(group.Id).Append(group.Name).Append(group.Size).Append(group.Role).Append(group.Silent).Append(group.Former).Append(group.Pinned).Append(group.Official).Append(chat.Unread).Append(chat.Mentioned)
                    .Append(chat.Last?.Id).Append(FriendService.Avatar(group.Id, group.AvatarTag)?.GetHashCode());
            }
            string listed = content.ToString();
            Note(LabNoFriends, HasLists && friends.Count + groups.Count == 0 ? Label(query.Length > 0 ? "NoMatch" : "NoFriends") : null, "BrushGray4");
            if (listed == _listed)
                return;
            _listed = listed;

            var rows = groups.Select(g => (g.Pinned, Time: FriendService.ChatWith(g.Id).Last?.Id ?? g.Joined, Row: GroupRow(g)))
                .Concat(friends.Select(f => (f.Pinned, Time: FriendService.ChatWith(f.Id).Last?.Id ?? 0, Row: FriendRow(f))))
                .OrderByDescending(r => r.Pinned).ThenByDescending(r => r.Time).Select(r => r.Row).ToList();
            if (FriendService.PendingRequests > 0)
                rows.Insert(0, RequestsRow());
            foreach (string key in _listRows.Keys.Where(key => !rows.Contains(_listRows[key])).ToList())
                _listRows.Remove(key);
            FriendsMotion.Reorder(ListFriends, rows.Select(row => (FrameworkElement)row.Button).ToList(), !_instant);
        }

        /// <summary>The counter for unread messages, red or, when <paramref name="quiet"/>, gray.</summary>
        internal static Border Badge(int count, bool quiet = false)
        {
            var text = new LiveText(BadgeText(count), null, label =>
            {
                label.FontSize = 11;
                label.FontWeight = FontWeights.Bold;
                label.HorizontalAlignment = HorizontalAlignment.Center;
                label.VerticalAlignment = VerticalAlignment.Center;
                label.Margin = new Thickness(0, -1, 0, 0);
                label.Foreground = Brushes.White;
            });
            return new Border
            {
                MinWidth = 18,
                Height = 18,
                Padding = new Thickness(5, 0, 5, 0),
                CornerRadius = new CornerRadius(9),
                Background = new SolidColorBrush(BadgeColor(quiet)),
                VerticalAlignment = VerticalAlignment.Center,
                Child = text,
            };
        }

        private static string BadgeText(int count) => count > 99 ? "99+" : count.ToString();

        private static Color BadgeColor(bool quiet) => quiet ? Color.FromRgb(0xA7, 0xAD, 0xB5) : Color.FromRgb(0xE5, 0x48, 0x4D);

        /// <summary>Shows another count on a badge made by <see cref="Badge"/>: the number rolls, and more than before lets the badge spring.</summary>
        internal static void SetBadge(Border badge, int count, bool more, bool quiet = false)
        {
            var text = (LiveText)badge.Child;
            var back = (SolidColorBrush)badge.Background;
            var color = BadgeColor(quiet);
            bool plays = Motion.Enabled && badge.IsVisible;
            if (text.Text != BadgeText(count))
            {
                double width = badge.ActualWidth;
                text.Set(BadgeText(count), null, more ? 9 : -9);
                FriendsMotion.GlideWidth(badge, width);
                if (plays && more)
                    Motion.Pop(badge, 0.8);
            }
            if (plays && back.Color != color)
                back.BeginAnimation(SolidColorBrush.ColorProperty, new ColorAnimation(color, TimeSpan.FromMilliseconds(180)));
            else if (!plays)
                badge.Background = new SolidColorBrush(color);
        }

        /// <summary>What a row of the list shows.</summary>
        private sealed class RowLook
        {
            public string Title, Detail, DetailBrush = "BrushGray4", Time, Suffix, Tip;
            public int Unread;
            public bool Selected, Quiet, Official, Pinned;
        }

        /// <summary>A row of the list. Its parts stay while what they show changes.</summary>
        private sealed class ListRow
        {
            public Button Button;
            public AvatarView Avatar;
            public LiveText Title, Detail, Time, Suffix;
            public Border Tag, Badge;
            public RowLook Look;
        }

        /// <summary>The row with this key, made on first use, showing <paramref name="look"/>.</summary>
        private ListRow Row(string key, Func<FrameworkElement> icon, RowLook look, Action<ListRow> made)
        {
            if (!_listRows.TryGetValue(key, out var row))
            {
                _listRows[key] = row = NewRow(key, icon(), look);
                made(row);
            }
            bool plays = !_instant && row.Look != null;
            var before = row.Look;
            row.Look = look;
            row.Title.Set(look.Title, null);
            row.Detail.Set(look.Detail, look.DetailBrush);
            if (row.Detail.Parent is DockPanel detailLine)
                detailLine.Visibility = ShownWhen(!look.Official || look.Unread > 0 || !string.IsNullOrEmpty(look.Detail));
            foreach (var (part, text, brush) in new[] { (row.Time, look.Time, "BrushGray5"), (row.Suffix, look.Suffix, (string)null) })
            {
                if (text != null)
                    part.Set(text, brush);
                part.Visibility = ShownWhen(text != null);
            }
            row.Tag.Visibility = ShownWhen(look.Official);
            if (look.Unread > 0)
                SetBadge(row.Badge, look.Unread, look.Unread > (before?.Unread ?? 0), look.Quiet);
            if (plays)
                Motion.PopIn(row.Badge, look.Unread > 0);
            else
                row.Badge.Visibility = ShownWhen(look.Unread > 0);
            FriendsMotion.Paint(row.Button, BackgroundProperty, look.Selected ? "Brush7" : look.Pinned ? "BrushTile" : null, plays);
            if (look.Tip != null)
                row.Button.ToolTip = look.Tip;
            return row;
        }

        private ListRow NewRow(string key, FrameworkElement icon, RowLook look)
        {
            var row = new ListRow { Avatar = icon as AvatarView };
            row.Title = new LiveText(look.Title, null, label =>
            {
                label.FontSize = 13;
                label.TextTrimming = TextTrimming.CharacterEllipsis;
            });
            row.Detail = new LiveText(look.Detail, look.DetailBrush, label =>
            {
                label.FontSize = 12;
                label.VerticalAlignment = VerticalAlignment.Center;
                label.TextTrimming = TextTrimming.CharacterEllipsis;
            });

            // The time shares the line of the name, the counter the line below.
            var top = new DockPanel();
            row.Time = new LiveText(look.Time, "BrushGray5", label => label.FontSize = 11) { Margin = new Thickness(6, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            DockPanel.SetDock(row.Time, Dock.Right);
            top.Children.Add(row.Time);
            // The suffix stays visible when a long name is cut off.
            var heading = new DockPanel { HorizontalAlignment = HorizontalAlignment.Left };
            row.Tag = OfficialTag();
            DockPanel.SetDock(row.Tag, Dock.Right);
            heading.Children.Add(row.Tag);
            row.Suffix = new LiveText(look.Suffix, null, label => label.FontSize = 13) { Margin = new Thickness(4, 0, 0, 0) };
            DockPanel.SetDock(row.Suffix, Dock.Right);
            heading.Children.Add(row.Suffix);
            heading.Children.Add(row.Title);
            top.Children.Add(heading);
            var bottom = new DockPanel { Height = 18, Margin = new Thickness(0, 2, 0, 0) };
            row.Badge = Badge(look.Unread, look.Quiet);
            row.Badge.Margin = new Thickness(6, 0, 0, 0);
            row.Badge.Visibility = Visibility.Collapsed;
            DockPanel.SetDock(row.Badge, Dock.Right);
            bottom.Children.Add(row.Badge);
            bottom.Children.Add(row.Detail);
            var text = new StackPanel { Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            text.Children.Add(top);
            text.Children.Add(bottom);
            icon.VerticalAlignment = VerticalAlignment.Center;
            var grid = new DockPanel();
            grid.Children.Add(icon);
            grid.Children.Add(text);

            row.Button = new Button { Style = (Style)FindResource("PclEntry"), Padding = new Thickness(8, 8, 8, 8), Margin = new Thickness(0, 0, 0, 2), Content = grid };
            ListMotion.SetKey(row.Button, key);
            return row;
        }

        /// <summary>The tag after the name of the official group.</summary>
        private static Border OfficialTag()
        {
            var text = new TextBlock { Text = GroupLabel("Official"), FontSize = 9.5, FontWeight = FontWeights.Bold, Foreground = Brushes.White };
            var tag = new Border
            {
                Padding = new Thickness(3, 0, 3, 1),
                Margin = new Thickness(4, 0, 0, 0),
                CornerRadius = new CornerRadius(3),
                VerticalAlignment = VerticalAlignment.Center,
                Child = text,
            };
            tag.SetResourceReference(Border.BackgroundProperty, "Brush3");
            return tag;
        }

        /// <summary>Shows the menu that pins or unpins a chat.</summary>
        private void ShowPinMenu(ListRow row, string peer)
        {
            bool pinned = row.Look.Pinned;
            ShowMenu(row.Button, PlacementMode.MousePoint, new List<(string, bool, Action)>
            {
                (Label(pinned ? "Unpin" : "Pin"), false, () => _ = PinAsync(peer, !pinned)),
            });
        }

        private async Task PinAsync(string peer, bool pinned)
        {
            string error = await FriendService.PinAsync(peer, pinned);
            if (error != null && peer == _peer)
                ShowProblem(error);
        }

        private ListRow RequestsRow()
        {
            int count = FriendService.PendingRequests;
            return Row("requests", RequestsIcon, new RowLook
            {
                Title = GroupLabel("Pending"),
                Detail = Text.Format("Friends.RequestsCount", count),
                Unread = count,
                Selected = _pane == PanRequests,
            }, row => row.Button.Click += (sender, e) => ShowPane(PanRequests));
        }

        private static FrameworkElement RequestsIcon()
        {
            var circle = new Border { Width = 36, Height = 36, CornerRadius = new CornerRadius(18) };
            circle.SetResourceReference(Border.BackgroundProperty, "Brush7");
            var plus = new System.Windows.Shapes.Path
            {
                Width = 16,
                Height = 16,
                Data = Geometry.Parse("M3.4,5.2 A2.8,2.8 0 1 1 9,5.2 A2.8,2.8 0 1 1 3.4,5.2 Z M1.2,14 C1.2,11.4 3.4,9.9 6.2,9.9 C7.2,9.9 8.1,10.1 8.9,10.5 M12.2,8.6 L12.2,14 M9.5,11.3 L14.9,11.3"),
                StrokeThickness = 1.6,
                StrokeStartLineCap = PenLineCap.Round,
                StrokeEndLineCap = PenLineCap.Round,
            };
            plus.SetResourceReference(System.Windows.Shapes.Shape.StrokeProperty, "Brush3");
            circle.Child = plus;
            return circle;
        }

        private ListRow FriendRow(Person friend)
        {
            var chat = FriendService.ChatWith(friend.Id);
            bool active = friend.Online && friend.Activity.Length > 0;
            bool message = chat.Last != null && (chat.Unread > 0 || !active);
            string peer = friend.Id;
            var row = Row(peer, () => new AvatarView(friend, 36, friend.Online), new RowLook
            {
                Title = friend.Nickname,
                Detail = message ? chat.Last.Text.Replace('\n', ' ') : StateText(friend),
                DetailBrush = !message && active ? "BrushGreen" : "BrushGray4",
                Time = chat.Last == null ? null : ShortTime(chat.Last.Time),
                Unread = chat.Unread,
                Selected = _pane == PanChat && peer == _peer,
                Pinned = friend.Pinned,
                Tip = friend.Nickname + "\n" + StateText(friend),
            }, made =>
            {
                made.Button.Tag = peer;
                made.Button.Click += (sender, e) => OpenChat(peer);
                made.Button.MouseRightButtonUp += (sender, e) =>
                {
                    e.Handled = true;
                    if (FriendService.Find(peer) != null) ShowPinMenu(made, peer);
                    else ((MainWindow)Window.GetWindow(this)).Drawer.Open(FriendService.Contact(peer), false);
                };
            });
            row.Avatar.Update(friend);
            row.Avatar.SetOnline(friend.Online);
            return row;
        }

        private void TxtFilter_TextChanged(object sender, TextChangedEventArgs e)
        {
            RenderFriends();
        }

        private void BtnAdd_Click(object sender, RoutedEventArgs e)
        {
            var items = new List<(string, bool, Action)>
            {
                (Label("Add"), false, () =>
                {
                    ShowPane(PanAdd);
                    TxtHandle.Focus();
                }),
                (GroupLabel("New"), false, () => ShowInvite(null)),
            };
            if (FriendService.Community)
                items.Insert(1, (Text.Get("Community.Search"), false, () => ((MainWindow)Window.GetWindow(this)).Drawer.Search()));
            ShowMenu(BtnAdd, PlacementMode.Bottom, items);
        }

        private void BtnOptions_Click(object sender, RoutedEventArgs e)
        {
            ShowSaved(Label("SavedNote"), false);
            ShowPane(PanOptions);
        }

        // ======================== Chat ========================

        private void OpenChat(string peer)
        {
            // Within the open pane the header and the messages change; another pane gives way as a whole.
            bool stays = _pane == PanChat && _peer != null;
            bool other = peer != _peer;
            if (other)
            {
                if (_peer != null)
                    _drafts[_peer] = Stickers.Split(MessageText());
                SetReply(null);
                _peer = peer;
                var picture = stays ? Ghost.Capture(ScrollChat) : null;
                _rows.Clear();
                _times.Clear();
                ListMessages.Children.Clear();
                Ghost.Leave(ScrollChat, picture, new Rect(ScrollChat.RenderSize), 140);
                _atBottom = true;
                _filled = false;
                _openedAt = DateTime.UtcNow;
                ShowProblem(null);
                ResetInput();
                if (_drafts.TryGetValue(peer, out var draft))
                    Insert(draft);
                if (stays)
                    FriendsMotion.Exchange(PanPeer, () => AtOnce(RenderPeer), PanHeader);
                else
                    AtOnce(RenderPeer);
            }
            ShowPane(PanChat);
            _listed = null;
            Render();
            if (stays)
                ShowChat();
            else
                AtOnce(ShowChat);
            TxtMessage.Focus();
        }

        private void RenderPeer()
        {
            var group = _peer == null ? null : FriendService.FindGroup(_peer);
            RenderMuted(group);
            RenderNotice(group);
            RoomChanged();
            BtnMore.ToolTip = group == null || group.Former ? Label("More") : GroupLabel("Info");
            if (_peer == null)
                return;
            TagOfficial.Visibility = ShownWhen(group?.Official == true);
            if (group != null)
            {
                RenderGroupHeader(group);
                return;
            }
            var friend = _peer == null ? null : FriendService.Contact(_peer);
            if (friend == null)
                return;
            SetText(LabPeer, friend.Nickname);
            BtnPin.Content = Label(friend.Pinned ? "Unpin" : "Pin");
            BtnPin.Visibility = BtnRemoveFriend.Visibility = ShownWhen(FriendService.Find(_peer) != null);
            SetText(LabPeerState, FriendService.Find(_peer) == null ? Text.Get("Community.Stranger") : StateText(friend));
            LabPeerState.Visibility = Visibility.Visible;
            FriendsMotion.Paint(LabPeerState, TextBlock.ForegroundProperty, friend.Online ? "BrushGreen" : "BrushGray4", !_instant);
        }

        /// <summary>Draws the open chat, loads it when needed and marks it as read.</summary>
        private void ShowChat()
        {
            if (_peer == null || _pane != PanChat || !IsVisible || !IsHitTestVisible)
                return;
            RenderMessages();
            var chat = FriendService.ChatWith(_peer);
            bool online = FriendService.State == FriendsState.Online;
            if (!chat.Restored || (online && !chat.Loaded))
                _ = LoadAsync(false);
            else if (online && IsViewing(_peer))
                _ = FriendService.ReadAsync(_peer);
        }

        private async Task LoadAsync(bool older)
        {
            if (_loading)
                return;
            _loading = true;
            string peer = _peer, error;
            try
            {
                error = await FriendService.LoadAsync(peer, older);
            }
            finally
            {
                _loading = false;
            }
            if (peer != _peer)
            {
                ShowChat();
                return;
            }
            if (error == null && !older)
                ShowChat();
        }

        private void RenderMessages()
        {
            if (_peer == null)
                return;
            var chat = FriendService.ChatWith(_peer);
            var wanted = new List<FrameworkElement>();
            var changed = new List<Action<bool>>();
            var times = new Dictionary<string, FrameworkElement>();
            DateTime last = DateTime.MinValue;
            RefreshNames();
            foreach (var message in chat.Messages)
            {
                if (message.Time - last > TimeGap)
                {
                    string time = TimeText(message.Time);
                    if (!_times.TryGetValue(time, out var label) || times.ContainsKey(time))
                        label = TimeRow(time);
                    times[time] = label;
                    wanted.Add(label);
                }
                last = message.Time;
                string id = (message.Mine ? "1" : "0") + message.Key;
                if (!_rows.TryGetValue(id, out var row) || row.Text != message.Text || row.Extra != message.Extra || row.Message.Reply != message.Reply)
                    _rows[id] = row = message.IsNote ? new MessageView(message) { Row = NoteRow(message) } : MessageRow(message);
                row.Message = message;
                if (!row.IsDrawn)
                    changed.Add(animate => DrawMessage(row, animate));
                wanted.Add(row.Row);
            }
            _times.Clear();
            foreach (var pair in times)
                _times[pair.Key] = pair.Value;

            var shown = ListMessages.Children;
            bool first = !_filled && shown.Count == 0;
            _filled |= chat.Loaded;
            if (changed.Count == 0 && shown.Count == wanted.Count && wanted.Select((row, i) => shown[i] == row).All(same => same))
                return;
            void Change(bool animate)
            {
                foreach (var draw in changed)
                    draw(animate);
                FriendsMotion.Arrange(ListMessages, wanted);
            }
            if (!_instant && !first && Motion.Enabled && ListMessages.IsVisible && DateTime.UtcNow - _openedAt > OpeningTime)
            {
                GlideMessages(wanted, Change);
                return;
            }
            var anchor = Anchor(wanted);
            Change(false);
            HoldView(anchor);
            if (first && !_instant)
                FriendsMotion.Appear(ListMessages, 200);
        }

        /// <summary>
        /// Runs a change of the chat. The view keeps its place first; then the rows on screen glide from where they were, new
        /// rows rise in and rows that are gone fade out.
        /// </summary>
        private void GlideMessages(List<FrameworkElement> wanted, Action<bool> change)
        {
            double height = ScrollChat.ViewportHeight, offset = ScrollChat.VerticalOffset;
            var before = ListMessages.Children.Cast<FrameworkElement>().ToDictionary(row => row, row => TopOf(row) + row.RenderTransform.Value.OffsetY - offset);
            bool Seen(FrameworkElement row, double top) => top < height && top + row.ActualHeight > 0;
            var gone = before.Where(pair => Seen(pair.Key, pair.Value) && !wanted.Contains(pair.Key)).Select(pair => pair.Key).ToList();
            var picture = gone.Count == 0 ? null : Ghost.Capture(ScrollChat);
            var pictures = new List<KeyValuePair<ImageSource, Rect>>();
            foreach (var row in gone.Where(row => picture != null))
            {
                var place = Rect.Intersect(new Rect(row.TranslatePoint(new Point(), ScrollChat), row.RenderSize), new Rect(ScrollChat.RenderSize));
                if (!place.IsEmpty && FriendsMotion.Cut(picture, place, ScrollChat.RenderSize) is ImageSource part)
                    pictures.Add(new KeyValuePair<ImageSource, Rect>(part, place));
            }

            var anchor = Anchor(wanted);
            change(true);
            HoldView(anchor);
            Ghost.Leave(ScrollChat, pictures, 150);

            offset = ScrollChat.VerticalOffset;
            double way = 0;
            foreach (var row in wanted)
            {
                double top = TopOf(row) - offset;
                if (before.TryGetValue(row, out double old))
                {
                    way = Math.Abs(old - top) < height ? old - top : 0;
                    FriendsMotion.GlideFrom(row, Seen(row, top) || Seen(row, old) ? way : 0);
                }
                else if (Seen(row, top))
                {
                    FriendsMotion.GlideFrom(row, Math.Abs(way) < 0.5 ? 14 : way);
                    FriendsMotion.Appear(row, 220);
                }
            }
        }

        /// <summary>The distance of a message row from the start of the chat.</summary>
        private double TopOf(FrameworkElement row) => VisualTreeHelper.GetOffset(row).Y + ListMessages.Margin.Top;

        /// <summary>The first row on screen that stays, with its place; no row while the view follows the newest message.</summary>
        private (FrameworkElement Row, double Top) Anchor(ICollection<FrameworkElement> wanted)
        {
            double offset = ScrollChat.VerticalOffset;
            var row = _atBottom ? null : ListMessages.Children.Cast<FrameworkElement>()
                .FirstOrDefault(r => TopOf(r) + r.ActualHeight > offset && wanted.Contains(r));
            return (row, row == null ? 0 : TopOf(row) - offset);
        }

        /// <summary>Scrolls to the newest message, or brings the anchor back to its place.</summary>
        private void HoldView((FrameworkElement Row, double Top) anchor)
        {
            bool newest = _atBottom;
            ScrollChat.UpdateLayout();
            if (newest)
                ScrollChat.ScrollToEnd();
            else if (anchor.Row != null)
                ScrollChat.ScrollToVerticalOffset(TopOf(anchor.Row) - anchor.Top);
            ScrollChat.UpdateLayout();
        }

        private static string TimeText(DateTime time) => time.Date == DateTime.Today ? time.ToString("HH:mm") : ShortTime(time) + " " + time.ToString("HH:mm");

        private static FrameworkElement TimeRow(string text)
        {
            var label = new TextBlock { Text = text, FontSize = 11, Margin = new Thickness(0, 10, 0, 6), HorizontalAlignment = HorizontalAlignment.Center };
            label.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray5");
            return label;
        }

        private static Image StickerImage(string name, double size)
        {
            var image = new Image { Source = Stickers.Image(name), Width = size, Height = size, Tag = name };
            RenderOptions.SetBitmapScalingMode(image, BitmapScalingMode.HighQuality);
            return image;
        }

        /// <summary>A message on screen. Its row stays while the state and the reactions change.</summary>
        private sealed class MessageView
        {
            private SendState _state;
            private string _error;
            private IReadOnlyList<Reaction> _reactions = Array.Empty<Reaction>();

            public MessageView(ChatMessage message)
            {
                Message = message;
                Text = message.Text;
                Extra = message.Extra;
            }

            public string Text { get; }
            public string Extra { get; }
            /// <summary>The newest version of the message.</summary>
            public ChatMessage Message { get; set; }
            public FrameworkElement Row { get; set; }
            public AvatarView Avatar { get; set; }
            /// <summary>The name, the bubble, the reactions and the reason of a failure.</summary>
            public StackPanel Column { get; set; }
            public FrameworkElement Content { get; set; }
            /// <summary>The text of the bubble, and whether parts of it are underlined.</summary>
            public TextBlock Label { get; set; }
            public bool Marked { get; set; }
            public WavyUnderline.Layer Lines { get; set; }
            public WrapPanel Reactions { get; set; }
            public Dictionary<string, ReactionChip> Chips { get; } = new Dictionary<string, ReactionChip>();
            public FrameworkElement Problem { get; set; }

            /// <summary>Whether the row shows the present state of the message.</summary>
            public bool IsDrawn => _state == Message.State && _error == Message.Error && _reactions == Message.Reactions;

            public void SetDrawn() => (_state, _error, _reactions) = (Message.State, Message.Error, Message.Reactions);
        }

        /// <summary>One message: the avatar, then the bubble; a message made of a single sticker is drawn large.</summary>
        private MessageView MessageRow(ChatMessage message)
        {
            var view = new MessageView(message);
            var parts = Stickers.Split(message.Text);
            FrameworkElement content;
            if (message.Type == "room")
            {
                content = RoomCard(message);
            }
            else if (message.Reply == null && parts.Count == 1 && parts[0].Sticker != null)
            {
                content = StickerImage(parts[0].Sticker, 72);
                content.ToolTip = parts[0].Sticker;
            }
            else
            {
                var text = new TextBlock { FontSize = 13, TextWrapping = TextWrapping.Wrap, LineHeight = 20 };
                view.Label = text;
                FillText(view);
                if (parts.Any(part => part.Sticker != null))
                    text.LineHeight = 26;
                text.SetResourceReference(TextBlock.ForegroundProperty, "Brush1");
                var bubble = new Border { Padding = new Thickness(11, 7, 11, 7), CornerRadius = new CornerRadius(8), Child = WithQuote(text, message.Reply) };
                bubble.SetResourceReference(Border.BackgroundProperty, message.Mine ? "Brush6" : "BrushSurface");
                content = bubble;
            }
            content.MaxWidth = 330;
            content.MouseRightButtonUp += (sender, e) => ShowMessageMenu(view.Message);
            DispatcherTimer hold = null;
            void StopHold()
            {
                hold?.Stop();
                hold = null;
            }
            content.PreviewMouseLeftButtonDown += (sender, e) =>
            {
                StopHold();
                hold = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(550) };
                hold.Tick += (s, args) =>
                {
                    StopHold();
                    if (content.IsMouseOver && Mouse.LeftButton == MouseButtonState.Pressed && IsViewing(_peer))
                        ShowMessageMenu(view.Message);
                };
                hold.Start();
            };
            content.PreviewMouseLeftButtonUp += (sender, e) => StopHold();
            content.MouseLeave += (sender, e) => StopHold();
            content.Unloaded += (sender, e) => StopHold();

            bool named = message.By != null && !message.Mine;
            var senderPerson = message.Mine ? FriendService.Me : SenderOf(message.By, DisplayNameOf(message));
            var avatar = new AvatarView(senderPerson, 32);
            if (FriendService.Community && FriendService.FindGroup(_peer) != null)
                BindMember(avatar, _peer, senderPerson);
            else if (FriendService.Community && !message.Mine)
                CommunityDrawer.Bind(avatar, senderPerson);
            if (named)
            {
                avatar.Cursor = Cursors.Hand;
                avatar.ToolTip = "@" + DisplayNameOf(message);
                if (!FriendService.Community)
                    avatar.MouseLeftButtonUp += (sender, e) => Mention(DisplayNameOf(message));
                avatar.MouseRightButtonUp += (sender, e) => Mention(DisplayNameOf(message));
            }
            var column = new StackPanel { Margin = new Thickness(8, 0, 8, 0) };
            var side = message.Mine ? HorizontalAlignment.Right : HorizontalAlignment.Left;
            content.HorizontalAlignment = side;
            if (named)
            {
                var name = new TextBlock { Text = DisplayNameOf(message), FontSize = 11, Margin = new Thickness(1, 0, 0, 3) };
                name.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray4");
                name.Cursor = Cursors.Hand;
                name.MouseLeftButtonUp += (sender, e) => Mention(DisplayNameOf(message));
                column.Children.Add(name);
            }
            column.Children.Add(content);

            var row = new DockPanel { Margin = new Thickness(0, 5, 0, 5), HorizontalAlignment = side };
            DockPanel.SetDock(avatar, message.Mine ? Dock.Right : Dock.Left);
            row.Children.Add(avatar);
            row.Children.Add(column);
            (view.Row, view.Avatar, view.Column, view.Content) = (row, avatar, column, content);
            return view;
        }

        /// <summary>Writes a message into its bubble and underlines the refused parts.</summary>
        private void FillText(MessageView view)
        {
            var places = BlockedWords.Find(view.Text, view.Message.Blocked);
            view.Marked = places.Count > 0;
            view.Label.Inlines.Clear();
            var marked = new List<Run>();
            int start = 0;
            foreach (var part in Stickers.Split(view.Text))
            {
                if (part.Sticker != null)
                {
                    view.Label.Inlines.Add(new InlineUIContainer(new Border { Padding = new Thickness(1, 0, 1, 0), Child = StickerImage(part.Sticker, 24) }) { BaselineAlignment = BaselineAlignment.Center });
                    start += part.Sticker.Length + 2;
                    continue;
                }
                int at = 0;
                foreach (var (from, length) in BlockedWords.Within(places, start, part.Text.Length))
                {
                    if (from > at)
                        view.Label.Inlines.Add(new Run(part.Text.Substring(at, from - at)));
                    marked.Add(new Run(part.Text.Substring(from, length)));
                    view.Label.Inlines.Add(marked[marked.Count - 1]);
                    at = from + length;
                }
                if (at < part.Text.Length)
                    view.Label.Inlines.Add(new Run(part.Text.Substring(at)));
                start += part.Text.Length;
            }
            if (!view.Message.Mine && view.Text.Contains("@"))
                foreach (Run run in view.Label.Inlines.OfType<Run>().Where(r => r.Text.Contains("@")).ToList())
                    HighlightMentions(view.Label, run);
            if (view.Marked && view.Lines == null && view.Content is Border bubble)
            {
                if (bubble.Child is StackPanel children) children.Children.Remove(view.Label);
                bubble.Child = null;
                bubble.Child = WithQuote(new Grid { Children = { view.Label, (view.Lines = new WavyUnderline.Layer()) } }, view.Message.Reply);
                if (Motion.Enabled)
                {
                    view.Lines.Opacity = 0;
                    Motion.Fade(view.Lines, 1, 200);
                }
            }
            view.Lines?.Show(marked);
        }

        /// <summary>Shows the state, the reactions and the failure of a message in its row.</summary>
        private void DrawMessage(MessageView view, bool animate)
        {
            view.SetDrawn();
            if (view.Content == null)
                return;
            var message = view.Message;
            if (view.Label != null && (view.Marked || message.Blocked.Count > 0))
                FillText(view);
            double opacity = message.State == SendState.Sending ? 0.6 : 1;
            if (animate)
                FriendsMotion.Fade(view.Content, opacity);
            else
                view.Content.Opacity = opacity;
            DrawReactions(view, animate);

            if (view.Problem != null)
            {
                if (animate)
                    FriendsMotion.Remove(view.Column, view.Problem, view.Avatar);
                else
                    view.Column.Children.Remove(view.Problem);
                view.Problem = null;
            }
            if (message.State != SendState.Failed)
                return;
            var problem = new StackPanel { Margin = new Thickness(0, 4, 0, 0), Orientation = Orientation.Horizontal, HorizontalAlignment = view.Content.HorizontalAlignment };
            var reason = new TextBlock { Text = Problem(view.Marked ? "text_marked" : message.Error), FontSize = 11, MaxWidth = 250, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };
            reason.SetResourceReference(TextBlock.ForegroundProperty, "BrushRed");
            problem.Children.Add(reason);
            if (message.Error == "network" || message.Error == "limited" || message.Error == "unavailable")
            {
                var again = new Button { Margin = new Thickness(6, 0, 0, 0), Style = (Style)FindResource("PclTextButton"), Content = Label("Again") };
                again.Click += (sender, e) => _ = FriendService.SendAsync(_peer, message.Text, message);
                problem.Children.Add(again);
            }
            view.Column.Children.Add(problem);
            view.Problem = problem;
            if (animate)
                FriendsMotion.Appear(problem, 240);
        }

        private void ScrollChat_ScrollChanged(object sender, ScrollChangedEventArgs e)
        {
            if (e.ExtentHeightChange != 0 || e.ViewportHeightChange != 0)
            {
                if (_atBottom)
                    ScrollChat.ScrollToEnd();
                return;
            }
            _atBottom = ScrollChat.VerticalOffset >= ScrollChat.ScrollableHeight - 24;
            if (_peer != null && e.VerticalChange < 0 && ScrollChat.VerticalOffset < 60 && FriendService.ChatWith(_peer).More)
                _ = LoadAsync(true);
        }


        private static bool CopyText(string text)
        {
            try
            {
                Clipboard.SetDataObject(text, true);
                return true;
            }
            catch (ExternalException)
            {
                // Another program holds the clipboard.
                return false;
            }
        }

        private void ShowProblem(string error)
        {
            Note(LabProblem, error == null ? null : Problem(error), "BrushRed");
        }

        private void BtnMore_Click(object sender, RoutedEventArgs e)
        {
            var group = _peer == null ? null : FriendService.FindGroup(_peer);
            if (group?.Former == true)
                ShowFormerMenu(BtnMore, PlacementMode.Bottom, group);
            else if (group != null)
                ShowGroupInfo();
            else
                OpenPopup(PopMore);
        }

        /// <summary>Opens a popup, which fades in while animations are on.</summary>
        private static void OpenPopup(Popup popup)
        {
            popup.PopupAnimation = Motion.Enabled ? PopupAnimation.Fade : PopupAnimation.None;
            popup.IsOpen = true;
        }

        private async void MoreAction_Click(object sender, RoutedEventArgs e)
        {
            PopMore.IsOpen = false;
            string action = (string)((Button)sender).Tag, peer = _peer;
            var friend = peer == null ? null : FriendService.Contact(peer);
            if (friend == null)
                return;
            if (action == "pin")
            {
                await PinAsync(peer, !friend.Pinned);
                RenderPeer();
                return;
            }
            string name = action == "clear" ? "Clear" : action == "block" ? "Block" : "Remove";
            if (!await Dialogs.Of(this).ConfirmAsync(Label(name), Text.Format("Friends.Confirm." + name, friend.Nickname), Label(name + ".Button")))
                return;
            string error = action == "clear" ? await FriendService.ClearAsync(peer) : await FriendService.ActAsync(action, peer);
            if (peer == _peer)
                ShowProblem(error);
        }

        // ======================== Message box ========================

        private void ResetInput()
        {
            TxtMessage.Document = new FlowDocument(new Paragraph { Margin = new Thickness(0) })
            {
                PagePadding = new Thickness(0),
                FontFamily = TxtMessage.FontFamily,
                FontSize = 13,
            };
            RenderInput();
        }

        /// <summary>The text between two positions, with stickers written as their names in brackets.</summary>
        private static string TextBetween(TextPointer start, TextPointer end)
        {
            var text = new StringBuilder();
            for (var at = start; at != null && at.CompareTo(end) < 0; at = at.GetNextContextPosition(LogicalDirection.Forward))
            {
                switch (at.GetPointerContext(LogicalDirection.Forward))
                {
                    case TextPointerContext.Text:
                        string run = at.GetTextInRun(LogicalDirection.Forward);
                        int left = at.GetOffsetToPosition(end);
                        text.Append(left < run.Length ? run.Substring(0, left) : run);
                        break;
                    case TextPointerContext.EmbeddedElement:
                        if (at.GetAdjacentElement(LogicalDirection.Forward) is FrameworkElement element && element.Tag is string name)
                            text.Append('[').Append(name).Append(']');
                        break;
                    case TextPointerContext.ElementStart:
                        if (at.GetAdjacentElement(LogicalDirection.Forward) is LineBreak)
                            text.Append('\n');
                        break;
                    case TextPointerContext.ElementEnd:
                        if (at.Parent is Paragraph)
                            text.Append('\n');
                        break;
                }
            }
            return text.ToString();
        }

        private string MessageText() => TextBetween(TxtMessage.Document.ContentStart, TxtMessage.Document.ContentEnd).Trim();

        /// <summary>Puts text and stickers at the cursor, replacing the selection.</summary>
        private void Insert(IEnumerable<(string Text, string Sticker)> parts)
        {
            TxtMessage.BeginChange();
            try
            {
                TxtMessage.Selection.Text = "";
                var at = TxtMessage.CaretPosition.GetInsertionPosition(LogicalDirection.Forward);
                foreach (var part in parts)
                {
                    if (part.Sticker != null)
                    {
                        at = new InlineUIContainer(StickerImage(part.Sticker, 20), at) { BaselineAlignment = BaselineAlignment.Center }.ElementEnd;
                        continue;
                    }
                    string[] lines = part.Text.Replace("\r\n", "\n").Split('\n');
                    for (int i = 0; i < lines.Length; i++)
                    {
                        if (i > 0)
                            at = new LineBreak(at).ElementEnd;
                        if (lines[i].Length > 0)
                            at = new Run(lines[i], at).ElementEnd;
                    }
                }
                TxtMessage.CaretPosition = at;
            }
            finally
            {
                TxtMessage.EndChange();
            }
        }

        private void RenderInput()
        {
            // During initialization the parts of the page do not exist yet.
            if (LabInputHint == null || BtnSend == null)
                return;
            string text = MessageText();
            bool blank = text.Length == 0 && TxtMessage.Document.Blocks.Count <= 1
                         && (TxtMessage.Document.Blocks.FirstBlock as Paragraph)?.Inlines.All(i => i is Run run && run.Text.Length == 0) != false;
            if (blank != (LabInputHint.Visibility == Visibility.Visible))
            {
                LabInputHint.Visibility = ShownWhen(blank);
                FriendsMotion.Appear(LabInputHint);
            }
            FriendsMotion.Enable(BtnSend, text.Length > 0 && TxtMessage.IsEnabled);
            if (!_instant)
                BoxInput.Glide();
        }

        private void TxtMessage_TextChanged(object sender, TextChangedEventArgs e)
        {
            RenderInput();
            if (PopMentions != null)
                UpdateMentions();
        }

        private void TxtMessage_PreviewKeyDown(object sender, KeyEventArgs e)
        {
            var modifiers = Keyboard.Modifiers;
            if (MentionKey(e.Key))
            {
                e.Handled = true;
            }
            else if (e.Key == Key.Enter && (modifiers & (ModifierKeys.Shift | ModifierKeys.Control)) == 0)
            {
                e.Handled = true;
                Send();
            }
            else if (e.Key == Key.Enter)
            {
                e.Handled = true;
                Insert(new[] { ("\n", (string)null) });
            }
            else if (modifiers == ModifierKeys.Control && (e.Key == Key.B || e.Key == Key.I || e.Key == Key.U))
            {
                // Messages have no text formatting.
                e.Handled = true;
            }
            else if (e.Key == Key.Escape && _stickersOpen)
            {
                e.Handled = true;
                ShowStickers(false);
            }
        }

        private void TxtMessage_Pasting(object sender, DataObjectPastingEventArgs e)
        {
            e.CancelCommand();
            if (e.DataObject.GetData(DataFormats.UnicodeText, true) is string text && text.Length > 0)
                Insert(Stickers.Split(text.Length > MessageLimit * 2 ? text.Substring(0, MessageLimit * 2) : text));
        }

        private void TxtMessage_Copying(object sender, DataObjectCopyingEventArgs e)
        {
            string text = TextBetween(TxtMessage.Selection.Start, TxtMessage.Selection.End);
            e.DataObject.SetData(DataFormats.UnicodeText, text);
            e.DataObject.SetData(DataFormats.Text, text);
        }

        private void BtnSend_Click(object sender, RoutedEventArgs e)
        {
            Send();
            TxtMessage.Focus();
        }

        private void Send()
        {
            string text = MessageText();
            if (_peer == null || text.Length == 0 || !TxtMessage.IsEnabled)
                return;
            if (text.Count(ch => !char.IsLowSurrogate(ch)) > MessageLimit)
            {
                ShowProblem("long");
                return;
            }
            ShowProblem(null);
            ResetInput();
            _drafts.Remove(_peer);
            _atBottom = true;
            _ = FriendService.SendAsync(_peer, text, reply: _reply);
            SetReply(null);
        }

        // ======================== Stickers ========================

        private void BtnStickers_Click(object sender, RoutedEventArgs e)
        {
            bool open = !_stickersOpen;
            if (open)
            {
                ListUsed.Children.Clear();
                foreach (string name in Stickers.Used)
                    ListUsed.Children.Add(StickerButton(name, InsertSticker));
                LabUsed.Visibility = ListUsed.Visibility = ListUsed.Children.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
                ScrollStickers.ScrollToTop();
                if (ListStickers.Children.Count == 0)
                    AddStickers(ListStickers, Stickers.Names, InsertSticker);
            }
            ShowStickers(open);
            TxtMessage.Focus();
        }

        private void ShowStickers(bool open)
        {
            _stickersOpen = open;
            Unfold(PanStickers, open);
        }

        private void InsertSticker(string name) => Insert(new[] { ((string)null, name) });

        /// <summary>Fills a sticker list a few rows at a time.</summary>
        private void AddStickers(Panel list, IReadOnlyList<string> names, Action<string> pick)
        {
            foreach (string name in names.Take(40))
                list.Children.Add(StickerButton(name, pick));
            if (names.Count > 40)
                Dispatcher.BeginInvoke(DispatcherPriority.Background, new Action(() => AddStickers(list, names.Skip(40).ToArray(), pick)));
        }

        private Button StickerButton(string name, Action<string> pick)
        {
            var button = new Button
            {
                Width = 40,
                Height = 40,
                Focusable = false,
                Style = (Style)FindResource("IconButton"),
                Content = StickerImage(name, 28),
                ToolTip = name,
            };
            button.Click += (sender, e) => pick(name);
            return button;
        }

        // ======================== Adding friends ========================

        private void ShowAdd(string text, bool isError)
        {
            Note(LabAdd, text, isError ? "BrushRed" : "BrushGray4");
        }

        private void TxtHandle_KeyDown(object sender, KeyEventArgs e)
        {
            if (e.Key == Key.Enter && BtnSearch.IsEnabled)
                BtnSearch_Click(sender, e);
        }

        private async void BtnSearch_Click(object sender, RoutedEventArgs e)
        {
            string handle = TxtHandle.Text.Trim().TrimStart('@');
            if (handle.Length == 0)
                return;
            _found = null;
            RenderFound();
            if (!Regex.IsMatch(handle, "^[a-zA-Z][a-zA-Z0-9_]{3,19}$"))
            {
                ShowAdd(Problem("handle"), true);
                return;
            }
            FriendsMotion.Enable(BtnSearch, false);
            ShowAdd(Label("Searching"), false);
            var (error, user, relation) = await FriendService.SearchAsync(handle);
            FriendsMotion.Enable(BtnSearch, true);
            ShowAdd(error == null ? null : Problem(error), true);
            _found = user;
            _foundRelation = relation;
            TxtNote.Clear();
            RenderFound();
        }

        private void RenderFound()
        {
            // The parts change one by one only while the card stays open.
            bool animate = _foundShown && !_instant;
            _foundShown = _found != null;
            if (_found == null)
            {
                Unfold(PanFound, false);
                return;
            }
            if (animate)
                SetText(LabFound, _found.Nickname);
            else
                LabFound.Text = _found.Nickname;
            if (!animate || !(FoundAvatar.Content is AvatarView))
                FoundAvatar.Content = new AvatarView(_found, 40);
            string state = Label("Found." + _foundRelation);
            FriendsMotion.Note(LabFoundState, state.Length > 0 && _foundRelation != "none" ? state : null, "BrushGray4", animate);
            FriendsMotion.Unfold(TxtNote, _foundRelation == "none", animate);
            FriendsMotion.Spread(BtnFound, _foundRelation != "self" && _foundRelation != "sent", animate);
            if (_foundRelation != "self" && _foundRelation != "sent")
                FriendsMotion.ChangeContent(BtnFound, Label(_foundRelation == "friend" ? "Chat" : _foundRelation == "received" ? "Accept"
                    : _foundRelation == "blocked" ? "Unblock" : "AddButton"), animate);
            Unfold(PanFound, true);
        }

        private async void BtnFound_Click(object sender, RoutedEventArgs e)
        {
            var found = _found;
            if (found == null)
                return;
            if (_foundRelation == "friend")
            {
                await FriendService.RefreshAsync();
                Open(found.Id);
                return;
            }
            FriendsMotion.Enable(BtnFound, false);
            string error;
            if (_foundRelation == "none")
            {
                string relation;
                (error, relation) = await FriendService.AddAsync(found.Id, TxtNote.Text.Trim());
                if (error == null && _found == found)
                    _foundRelation = relation;
            }
            else
            {
                bool accept = _foundRelation == "received";
                error = await FriendService.ActAsync(accept ? "accept" : "unblock", found.Id);
                if (error == null && _found == found)
                    _foundRelation = accept || FriendService.Find(found.Id) != null ? "friend" : "none";
            }
            FriendsMotion.Enable(BtnFound, true);
            ShowAdd(error == null ? null : Problem(error), true);
            RenderFound();
        }

        private void BtnCopyHandle_Click(object sender, RoutedEventArgs e)
        {
            if (FriendService.Handle != null && CopyText(FriendService.Handle))
                FriendsMotion.ChangeContent(BtnCopyHandle, Label("Copied"));
        }

        // ======================== Requests and options ========================

        /// <summary>A row with a picture, a name, a line below it and buttons. Its parts stay while what they show changes.</summary>
        private sealed class PersonView
        {
            public FrameworkElement Row;
            public AvatarView Avatar;
            public LiveText Name;
            public TextBlock Detail;

            public void Show(string name, string detail, bool animate)
            {
                Name.Set(name, null);
                FriendsMotion.Note(Detail, string.IsNullOrEmpty(detail) ? null : detail, "BrushGray4", animate);
            }
        }

        /// <summary>A list whose rows open when their entry arrives and close when it is gone.</summary>
        private sealed class FoldList
        {
            private readonly Panel _panel;
            private readonly Dictionary<string, (Fold Fold, PersonView View)> _rows = new Dictionary<string, (Fold, PersonView)>();

            public FoldList(Panel panel)
            {
                _panel = panel;
            }

            public void Show<T>(IEnumerable<T> entries, Func<T, string> key, Func<T, PersonView> create, Action<PersonView, T> update, bool animate)
            {
                var list = entries.ToList();
                var keys = new HashSet<string>(list.Select(key));
                foreach (string gone in _rows.Keys.Where(k => !keys.Contains(k)).ToList())
                {
                    var fold = _rows[gone].Fold;
                    _rows.Remove(gone);
                    fold.Set(false, animate, 0, () => _panel.Children.Remove(fold));
                }
                int place = 0;
                foreach (var entry in list)
                {
                    if (_rows.TryGetValue(key(entry), out var row))
                    {
                        update(row.View, entry);
                    }
                    else
                    {
                        row.View = create(entry);
                        row.Fold = new Fold { IsOpen = false, Child = row.View.Row };
                        _rows[key(entry)] = row;
                        _panel.Children.Insert(place, row.Fold);
                        row.Fold.Set(true, animate);
                    }
                    place = _panel.Children.IndexOf(row.Fold) + 1;
                }
            }

            public void Clear()
            {
                _rows.Clear();
                _panel.Children.Clear();
            }
        }

        private PersonView PersonRow(Person person, string detail, params Button[] buttons) => PersonRow(new AvatarView(person, 36), person.Nickname, detail, buttons);

        private PersonView PersonRow(AvatarView avatar, string name, string detail, params Button[] buttons)
        {
            var view = new PersonView { Avatar = avatar };
            var row = new DockPanel { Margin = new Thickness(0, 8, 0, 8) };
            view.Row = row;
            avatar.VerticalAlignment = VerticalAlignment.Center;
            row.Children.Add(avatar);
            var actions = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            foreach (var button in buttons)
                actions.Children.Add(button);
            DockPanel.SetDock(actions, Dock.Right);
            row.Children.Add(actions);
            var text = new StackPanel { Margin = new Thickness(12, 0, 8, 0), VerticalAlignment = VerticalAlignment.Center };
            view.Name = new LiveText(name, null, label =>
            {
                label.FontSize = 13;
                label.TextTrimming = TextTrimming.CharacterEllipsis;
            });
            text.Children.Add(view.Name);
            view.Detail = new TextBlock { Margin = new Thickness(0, 3, 0, 0), Style = (Style)FindResource("Quiet"), Visibility = Visibility.Collapsed };
            text.Children.Add(view.Detail);
            row.Children.Add(text);
            view.Show(name, detail, false);
            return view;
        }

        private Button ActionButton(string label, string style, string action, Person person, TextBlock problem)
        {
            var button = new Button { Style = (Style)FindResource(style), Content = Label(label), Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            if (style == "PclButtonHighlight")
            {
                button.Height = 28;
                button.MinWidth = 64;
            }
            button.Click += async (sender, e) =>
            {
                FriendsMotion.Enable(button, false);
                string error = await FriendService.ActAsync(action, person.Id);
                FriendsMotion.Enable(button, true);
                Render();
                if (error != null)
                    Note(problem, Problem(error), "BrushRed");
            };
            return button;
        }

        private void RenderRequests()
        {
            var requests = FriendService.Requests;
            Note(LabRequests, HasLists && requests.Count == 0 && FriendService.PendingRequests == 0 ? Label("NoRequests") : null, "BrushGray4");
            _requestRows.Show(requests, person => person.Id, person => PersonRow(person, person.Note,
                ActionButton("Decline", "PclTextButton", "decline", person, LabRequests),
                ActionButton("Accept", "PclButtonHighlight", "accept", person, LabRequests)), UpdatePerson, !_instant);
            FoldRequests.Set(requests.Count > 0 || FriendService.PendingRequests == 0, !_instant);
        }

        private void UpdatePerson(PersonView view, Person person)
        {
            view.Avatar.Update(person);
            view.Show(person.Nickname, person.Note, !_instant);
        }

        private void ShowOptions()
        {
            foreach (var radio in new[] { RadioAll, RadioOnline, RadioNone })
            {
                radio.IsChecked = HasLists && FriendService.Share == (string)radio.Tag;
                radio.IsEnabled = HasLists;
            }
            ChkDirect.Visibility = ShownWhen(FriendService.Community && HasLists);
            ChkDirect.IsChecked = FriendService.AllowDirect;
            ChkNotices.IsChecked = FriendService.Notices;
            ChkMuteInteractions.IsChecked = FriendService.InteractionsMuted;
            ChkComments.IsEnabled = ChkLikes.IsEnabled = ChkFollows.IsEnabled = ChkMuteInteractions.IsChecked != true;
            ChkComments.IsChecked = FriendService.CommentNotices;
            ChkLikes.IsChecked = FriendService.LikeNotices;
            ChkFollows.IsChecked = FriendService.FollowNotices;
            var blocked = FriendService.Blocked;
            Note(LabBlocked, HasLists && blocked.Count == 0 ? Label("NoBlocked") : null, "BrushGray4");
            _blockedRows.Show(blocked, person => person.Id, person => PersonRow(person, null, ActionButton("Unblock", "PclTextButton", "unblock", person, LabBlocked)),
                (view, person) =>
                {
                    view.Avatar.Update(person);
                    view.Show(person.Nickname, null, !_instant);
                }, !_instant);
        }

        private async void Share_Click(object sender, RoutedEventArgs e)
        {
            string error = await FriendService.SetShareAsync((string)((RadioButton)sender).Tag);
            if (error == null)
                return;
            Note(LabBlocked, Problem(error), "BrushRed");
        }

        private void ShowSaved(string text, bool isError)
        {
            Note(LabSaved, text, isError ? "BrushRed" : "BrushGray4");
        }

        /// <summary>Deletes the chats of the account from this computer.</summary>
        private async void BtnClearSaved_Click(object sender, RoutedEventArgs e)
        {
            if (!await Dialogs.Of(this).ConfirmAsync(Label("ClearSaved"), Label("Confirm.ClearSaved"), Label("Clear.Button")))
                return;
            bool done = await FriendService.EraseSavedAsync();
            ShowSaved(Label(done ? "SavedCleared" : "SavedNotCleared"), !done);
        }

        private async void ChkDirect_Click(object sender, RoutedEventArgs e)
        {
            ChkDirect.IsEnabled = false;
            var error = await FriendService.SetDirectAsync(ChkDirect.IsChecked == true);
            ChkDirect.IsEnabled = true;
            ChkDirect.IsChecked = FriendService.AllowDirect;
            if (error != null) Note(LabBlocked, Problem(error), "BrushRed");
        }

        private void InteractionSetting_Click(object sender, RoutedEventArgs e)
        {
            FriendService.CommentNotices = ChkComments.IsChecked == true;
            FriendService.LikeNotices = ChkLikes.IsChecked == true;
            FriendService.FollowNotices = ChkFollows.IsChecked == true;
        }

        private void ChkMuteInteractions_Click(object sender, RoutedEventArgs e)
        {
            FriendService.InteractionsMuted = ChkMuteInteractions.IsChecked == true;
            ChkComments.IsEnabled = ChkLikes.IsEnabled = ChkFollows.IsEnabled = !FriendService.InteractionsMuted;
        }

        private void ChkNotices_Click(object sender, RoutedEventArgs e)
        {
            FriendService.Notices = ChkNotices.IsChecked == true;
        }
    }
}
