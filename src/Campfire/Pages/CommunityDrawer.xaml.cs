using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    public partial class CommunityDrawer : UserControl
    {
        private int _run;
        private string _account;
        private Profile _profile;
        /// <summary>Counts the openings and closings of the drawer.</summary>
        private int _visit;
        private bool _home, _mine;
        /// <summary>The profiles and first pages of posts seen by the account <see cref="_owner"/>.</summary>
        private string _owner;
        private readonly Dictionary<string, Profile> _profiles = new Dictionary<string, Profile>();
        private readonly Dictionary<string, (List<ForumPost> Posts, long Next)> _authored = new Dictionary<string, (List<ForumPost>, long)>();
        private Action _update;
        private IInputElement _focus;
        private Func<IEnumerable<(string Label, bool Danger, Action Run)>> _actions;
        private MainWindow Host => (MainWindow)Window.GetWindow(this);

        public CommunityDrawer()
        {
            InitializeComponent();
            FriendService.Changed += () =>
            {
                if (!IsVisible) return;
                if (_account != FriendService.Me?.Id || !FriendService.Community) Close();
                else _update?.Invoke();
            };
            Text.LanguageChanged += (sender, e) => { if (IsVisible) Close(); };
        }

        internal static void Bind(FrameworkElement target, Person person,
            Func<IEnumerable<(string Label, bool Danger, Action Run)>> actions = null)
        {
            if (!FriendService.Community || person == null) return;
            target.Focusable = true;
            target.Cursor = Cursors.Hand;
            AutomationProperties.SetName(target, Text.Get("Community.Card") + " " + person.Nickname);
            void Open()
            {
                if (FriendService.Community && Window.GetWindow(target) is MainWindow window)
                    window.Drawer.Open(person, false, actions);
            }
            target.MouseLeftButtonUp += (sender, e) => { e.Handled = true; Open(); };
            target.KeyDown += (sender, e) =>
            {
                if (target.IsKeyboardFocused && (e.Key == Key.Enter || e.Key == Key.Space))
                {
                    e.Handled = true;
                    Open();
                }
            };
        }

        private static TextBlock Line(string text, int size = 13, string brush = "BrushGray4")
        {
            var line = new TextBlock { Text = text, FontSize = size, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };
            line.SetResourceReference(TextBlock.ForegroundProperty, brush);
            return line;
        }

        private Button ActionButton(string label, Action run, string style = "PclButton")
        {
            var button = new Button
            {
                Content = label, Style = (Style)FindResource(style), MinHeight = 34,
                MinWidth = 0, Padding = new Thickness(6, 0, 6, 0),
                Margin = new Thickness(3, 8, 3, 0)
            };
            button.Click += (sender, e) => run();
            return button;
        }

        private void Begin(string title, double width)
        {
            if (!IsVisible) _focus = Keyboard.FocusedElement;
            _run++;
            _visit++;
            _account = FriendService.Me?.Id;
            _update = null;
            _profile = null;
            Head.Children.Clear();
            Items.Children.Clear();
            Scroll.ScrollToTop();
            More.Visibility = Visibility.Collapsed;
            Note.Text = "";
            Title.Text = Text.Get(title);
            Panel.Width = width;
            Visibility = Visibility.Visible;
            CloseButton.Focus();
            Shift.BeginAnimation(TranslateTransform.XProperty, Motion.Enabled ?
                new DoubleAnimation(width, 0, TimeSpan.FromMilliseconds(210))
                {
                    EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut }, FillBehavior = FillBehavior.Stop
                } : null);
            Mask.Opacity = 0;
            Motion.Fade(Mask, 1, 170);
        }

        internal void Close()
        {
            _run++;
            _visit++;
            Visibility = Visibility.Collapsed;
            Head.Children.Clear();
            Items.Children.Clear();
            _actions = null;
            _update = null;
            _profile = null;
            if (_focus != null) Keyboard.Focus(_focus);
            _focus = null;
        }

        private void Outside(object sender, MouseButtonEventArgs e) { e.Handled = true; Close(); }
        private void CloseClick(object sender, RoutedEventArgs e) => Close();

        internal async void Open(Person person, bool home = true,
            Func<IEnumerable<(string Label, bool Danger, Action Run)>> actions = null)
        {
            if (person == null || !FriendService.Community) return;
            Begin(home ? "Community.Home" : "Community.Card", home ? 530 : 390);
            int visit = _visit;
            _actions = actions;
            if (_owner != _account)
            {
                _owner = _account;
                _profiles.Clear();
                _authored.Clear();
            }
            if (_profiles.TryGetValue(person.Id, out var kept))
            {
                kept.Social = null;
                _profile = kept;
                ShowProfile(home);
            }
            else
            {
                Identity(person, null);
                Note.Text = Text.Get("Forum.Loading");
            }
            var (error, profile) = await FriendService.ProfileAsync(person.Id);
            if (visit != _visit) return;
            if (error != null)
            {
                bool gone = error == "deleted" || error == "not_found";
                if (gone) Forget(person.Id);
                else if (kept != null) return;
                _run++;
                _profile = null;
                Head.Children.Clear();
                Items.Children.Clear();
                More.Visibility = Visibility.Collapsed;
                _update = null;
                Note.Text = error == "deleted" ? Text.Get("Groups.DeletedUser") : ForumPage.Problem(error);
                if (error != "deleted" && error != "not_found")
                    Items.Children.Add(ActionButton(Text.Get("Forum.Refresh"), () => Open(person, home, actions)));
                return;
            }
            _profiles[person.Id] = profile;
            if (kept != null && profile.Social == null && Same(kept, profile)) return;
            _profile = profile;
            ShowProfile(kept != null ? _home : home, kept != null && _mine);
        }

        private static bool Same(Profile a, Profile b) =>
            a.Relation == b.Relation && a.CanChat == b.CanChat && a.ForumOpen == b.ForumOpen && a.Posts == b.Posts && a.Points == b.Points
            && a.Joined == b.Joined && a.Handle == b.Handle && a.Person.Nickname == b.Person.Nickname && a.Person.AvatarTag == b.Person.AvatarTag
            && a.Person.Level == b.Person.Level && a.Person.Role == b.Person.Role;

        private void Forget(string person)
        {
            _profiles.Remove(person);
            _authored.Remove(person);
            _authored.Remove(person + ":mine");
        }

        private void Identity(Person person, Profile data)
        {
            var avatar = new AvatarView(person, 56);
            _update = () => avatar.Update(person);
            var bio = new StackPanel { Margin = new Thickness(14, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            var name = Line(person.Nickname, 18, "Brush1");
            name.FontWeight = FontWeights.SemiBold;
            var badges = new WrapPanel { Children = { name, LevelMark.Create(person.Level, 18) } };
            var role = ForumPage.RoleTag(person);
            if (role != null) badges.Children.Add(role);
            bio.Children.Add(badges);
            bio.Children.Add(Line(data == null ? "—" : "@" + data.Handle));
            Head.Children.Add(new DockPanel { Children = { avatar, bio } });
            var stats = new UniformGrid { Rows = 1, Margin = new Thickness(0, 18, 0, 10) };
            void Fact(string key, string value)
            {
                var col = new StackPanel();
                col.Children.Add(Line(Text.Get("Community." + key), 12));
                col.Children.Add(Line(value ?? "—", 14, "Brush1"));
                stats.Children.Add(col);
            }
            Fact("Joined", data?.Joined.ToString("yyyy-MM-dd"));
            if (data?.ForumOpen != false) Fact("Posts", data?.Posts.ToString());
            Fact("Points", data?.Points.ToString());
            Head.Children.Add(stats);
        }

        private void ShowProfile(bool home, bool mine = false)
        {
            int run = ++_run;
            _home = home;
            _mine = mine;
            var profile = _profile;
            var person = profile.Person;
            bool self = person.Id == _account;
            Head.Children.Clear();
            Items.Children.Clear();
            Title.Text = Text.Get(home ? "Community.Home" : "Community.Card");
            Panel.Width = home ? 530 : 390;
            Scroll.ScrollToTop();
            Identity(person, profile);
            var buttons = new UniformGrid { Rows = 1, Margin = new Thickness(-3, 0, -3, 0) };
            var follows = new StackPanel();
            Button follow = null;
            string FollowLabel() => Text.Get(profile.Social.Mutual ? "Community.Mutual" :
                profile.Social.Follows ? "Community.Unfollow" : "Community.Follow");
            if (profile.Social != null)
            {
                Head.Children.Add(follows);
                ShowFollowCounts(follows, profile, self);
                var updateAvatar = _update;
                long revision = FriendService.InteractionRevision;
                _update = async () =>
                {
                    updateAvatar?.Invoke();
                    if (revision == FriendService.InteractionRevision || follow?.IsEnabled == false) return;
                    long expected = revision = FriendService.InteractionRevision;
                    var (_, fresh) = await FriendService.ProfileAsync(person.Id);
                    if (run != _run || expected != revision || fresh?.Social == null || follow?.IsEnabled == false) return;
                    profile.Social = fresh.Social;
                    ShowFollowCounts(follows, profile, self);
                    if (follow != null) follow.Content = FollowLabel();
                };
            }
            More.Visibility = self ? Visibility.Collapsed : Visibility.Visible;
            if (!self)
            {
                string relation = profile.Relation;
                if (relation != "friend")
                {
                    string key = relation == "sent" ? "Found.sent" : relation == "received" ? "Accept" : relation == "blocked" ? "Unblock" : "AddButton";
                    var add = ActionButton(Text.Get("Friends." + key), () => _ = ConnectAsync(profile, home), "PclButtonHighlight");
                    if (relation == "sent")
                        add.Content = new TextBlock { Text = Text.Get("Friends.Found.sent"), TextWrapping = TextWrapping.Wrap, TextAlignment = TextAlignment.Center };
                    add.IsEnabled = relation != "sent";
                    buttons.Children.Add(add);
                }
                var chat = ActionButton(Text.Get(relation == "friend" ? "Friends.Chat" : "Community.Chat"), () =>
                {
                    var host = Host;
                    Close();
                    FriendService.StartChat(person);
                    host.OpenConversation(person.Id);
                }, relation == "friend" ? "PclButtonHighlight" : "PclButton");
                chat.IsEnabled = profile.CanChat;
                buttons.Children.Add(chat);
                if (profile.Social != null && relation != "blocked")
                {
                    async Task ChangeAsync()
                    {
                        int visit = _visit;
                        if (profile.Social.Mutual && (!await Dialogs.Of(this).ConfirmAsync(Text.Get("Community.Unfollow"),
                            Text.Format("Community.UnfollowConfirm", person.Nickname), Text.Get("Community.Unfollow")) || visit != _visit)) return;
                        follow.IsEnabled = false;
                        var (error, updated) = await FriendService.FollowAsync(person.Id, !profile.Social.Follows);
                        if (visit != _visit || _profile != profile) return;
                        if (error == null) profile.Social = updated;
                        if (!Head.Children.Contains(follows)) return;
                        follow.IsEnabled = true;
                        follow.Content = FollowLabel();
                        ShowFollowCounts(follows, profile, false);
                        if (error != null) follows.Children.Add(Line(ForumPage.Problem(error), 13, "BrushRed"));
                    }
                    follow = ActionButton(FollowLabel(), () => _ = ChangeAsync());
                    buttons.Children.Add(follow);
                }
            }
            if (!home) buttons.Children.Add(ActionButton(Text.Get("Community.View"), () => ShowProfile(true)));
            if (buttons.Children.Count == 4) buttons.Rows = 2;
            Head.Children.Add(buttons);
            if (!self && !profile.CanChat)
                Head.Children.Add(Line(Text.Get(profile.Relation == "blocked" ? "Friends.Error.blocked" : "Community.Private"), 12));
            if (_actions?.Invoke() is IEnumerable<(string Label, bool Danger, Action Run)> actions)
            {
                var group = new WrapPanel();
                foreach (var action in actions)
                    group.Children.Add(ActionButton(action.Label, () => { Close(); action.Run(); },
                        action.Danger ? "PclDangerTextButton" : "PclTextButton"));
                Head.Children.Add(group);
            }
            Note.Text = "";
            if (!profile.ForumOpen) return;
            if (self && home)
            {
                var tabs = new UniformGrid { Rows = 1 };
                tabs.Children.Add(ActionButton(Text.Get("Community.Public"), () => ShowProfile(true), mine ? "PclButton" : "PclButtonHighlight"));
                var own = ActionButton(Text.Get("Forum.Board.mine"), () => ShowProfile(true, true), mine ? "PclButtonHighlight" : "PclButton");
                tabs.Children.Add(own);
                Head.Children.Add(tabs);
                ShowCount(own);
                if (!mine) _ = CountAsync(run, own);
                if (mine) { _ = PostsAsync(run, 0, own); return; }
            }
            else Note.Text = Text.Get(self ? "Community.Public" : "Community.Their");
            _ = PostsAsync(run, 0, null);
        }

        private void ShowFollowCounts(StackPanel host, Profile profile, bool self)
        {
            host.Children.Clear();
            var stats = profile.Social;
            var row = new UniformGrid { Rows = 1, Margin = new Thickness(-3, -6, -3, 2) };
            void Count(bool followers, int? count, bool visible)
            {
                string label = Text.Get(followers ? "Community.Followers" : "Community.Following");
                var button = ActionButton(label + "  " + (count?.ToString() ?? "—"), () =>
                {
                    if (self || visible) OpenList(profile, followers);
                    else Note.Text = Text.Get("Community.FollowHidden");
                }, "PclTextButton");
                row.Children.Add(button);
            }
            Count(true, stats.Followers, stats.ShowFollowers);
            Count(false, stats.Following, stats.ShowFollowing);
            host.Children.Add(row);
        }

        private void OpenList(Profile profile, bool followers)
        {
            int run = ++_run;
            Head.Children.Clear();
            Items.Children.Clear();
            More.Visibility = Visibility.Collapsed;
            Scroll.ScrollToTop();
            Title.Text = Text.Get(followers ? "Community.Followers" : "Community.Following");
            Head.Children.Add(ActionButton(Text.Get("App.Back"), () => Open(profile.Person, _home, _actions)));
            Note.Text = profile.Person.Nickname;
            var avatars = new List<(AvatarView View, Person User)>();
            _update = () => { foreach (var item in avatars) item.View.Update(item.User); };
            async Task LoadAsync(long before)
            {
                var status = Line(Text.Get("Forum.Loading"));
                Items.Children.Add(status);
                var (error, users, next) = await FriendService.FollowListAsync(profile.Person.Id, followers, before);
                if (run != _run) return;
                Items.Children.Remove(status);
                if (error == "not_found")
                {
                    Items.Children.Clear();
                    avatars.Clear();
                    Items.Children.Add(Line(Text.Get("Community.FollowUnavailable")));
                    return;
                }
                if (error != null)
                {
                    status.Text = ForumPage.Problem(error);
                    Items.Children.Add(status);
                }
                else
                {
                    if (before == 0 && users.Length == 0)
                        Items.Children.Add(Line(Text.Get(followers ? "Community.FollowersEmpty" : "Community.FollowingEmpty")));
                    foreach (var user in users)
                    {
                        var button = ActionButton(user.Nickname, () => Open(user), "PclEntry");
                        var avatar = new AvatarView(user, 36);
                        avatars.Add((avatar, user));
                        var name = Line(user.Nickname, 14, "Brush1");
                        name.Margin = new Thickness(12, 0, 0, 0);
                        button.Height = double.NaN;
                        button.Padding = new Thickness(8);
                        button.HorizontalContentAlignment = HorizontalAlignment.Stretch;
                        var line = new DockPanel { Children = { avatar } };
                        if (user.Mutual)
                        {
                            var mutual = Line(Text.Get("Community.Mutual"), 13, "Brush3");
                            DockPanel.SetDock(mutual, Dock.Right);
                            line.Children.Add(mutual);
                        }
                        line.Children.Add(name);
                        button.Content = line;
                        Items.Children.Add(button);
                    }
                    if (next == 0) return;
                }
                Button more = null;
                more = ActionButton(Text.Get(error == null ? "Forum.More" : "Forum.Refresh"), () =>
                {
                    Items.Children.Remove(more);
                    Items.Children.Remove(status);
                    _ = LoadAsync(error == null ? next : before);
                });
                Items.Children.Add(more);
            }
            _ = LoadAsync(0);
        }

        private static void ShowCount(Button button)
        {
            if (FriendService.MyPostCount != null)
                button.Content = Text.Get("Forum.Board.mine") + "  " + FriendService.MyPostCount;
        }

        private async Task CountAsync(int run, Button button)
        {
            await FriendService.MyForumPostsAsync(0);
            if (run == _run) ShowCount(button);
        }

        private async Task PostsAsync(int run, long before, Button own)
        {
            string key = _profile.Person.Id + (own != null ? ":mine" : "");
            bool shown = false;
            if (before == 0 && _authored.TryGetValue(key, out var kept))
            {
                shown = true;
                foreach (var post in kept.Posts) AddPost(post);
            }
            var loading = Line(Text.Get("Forum.Loading"));
            Items.Children.Add(loading);
            var (error, posts, next) = own != null ? await FriendService.MyForumPostsAsync(before)
                : await FriendService.AuthorPostsAsync(_profile.Person.Id, before);
            if (run != _run) return;
            Items.Children.Remove(loading);
            if (error == "closed") { _authored.Clear(); Items.Children.Clear(); Note.Text = ""; return; }
            if (error != null && shown) return;
            if (shown) Items.Children.Clear();
            if (error == null && before == 0) _authored[key] = (posts, next);
            if (error != null) Items.Children.Add(Line(ForumPage.Problem(error), 13, "BrushRed"));
            else
            {
                if (own != null) ShowCount(own);
                if (posts.Count == 0 && before == 0) Items.Children.Add(Line(Text.Get("Forum.Empty")));
                foreach (var post in posts) AddPost(post);
            }
            if (error == null && next == 0) return;
            Button more = null;
            more = ActionButton(Text.Get(error == null ? "Forum.More" : "Forum.Refresh"), () =>
            {
                Items.Children.Remove(more);
                if (error != null) Items.Children.RemoveAt(Items.Children.Count - 1);
                _ = PostsAsync(run, error == null ? next : before, own);
            });
            Items.Children.Add(more);
        }

        private void AddPost(ForumPost post)
        {
            var button = ActionButton(post.Title, () => { var host = Host; Close(); host.OpenCommunityPost(post.Id); }, "PclEntry");
            button.HorizontalContentAlignment = HorizontalAlignment.Stretch;
            button.Height = double.NaN;
            button.Padding = new Thickness(8, 9, 8, 9);
            var info = new StackPanel();
            info.Children.Add(Line(post.Title, 14, "Brush1"));
            string state = post.Held ? Text.Get("Forum.Held") : post.Removed ? Text.Get("Forum.Removed") : "";
            info.Children.Add(Line(post.Time.ToString("yyyy-MM-dd HH:mm") + "    " + state, 12, state == "" ? "BrushGray4" : "BrushOrange"));
            button.Content = info;
            Items.Children.Add(button);
        }

        private async Task ConnectAsync(Profile profile, bool home)
        {
            int run = _run;
            var person = profile.Person;
            string error;
            if (profile.Relation == "received" || profile.Relation == "blocked")
                error = await FriendService.ActAsync(profile.Relation == "received" ? "accept" : "unblock", person.Id);
            else
            {
                var request = new DialogRequest
                {
                    Title = Text.Get("Friends.AddButton"), Message = person.Nickname,
                    InputHint = Text.Get("Friends.NoteHint"), InputMaxLength = 50,
                    PrimaryText = Text.Get("Friends.AddButton"), SecondaryText = Text.Get("Dialog.Cancel")
                };
                if (await Dialogs.Of(this).ShowDialogAsync(request) != DialogChoice.Primary || run != _run) return;
                error = (await FriendService.AddAsync(person.Id, request.InputText?.Trim() ?? "")).Error;
            }
            if (run != _run) return;
            if (error == null)
            {
                Forget(person.Id);
                Open(person, home, _actions);
            }
            else Note.Text = ForumPage.Problem(error);
        }

        private void MoreClick(object sender, RoutedEventArgs e)
        {
            if (_profile == null) return;
            var person = _profile.Person;
            var menu = new List<(string, bool, Action)> { (Text.Get("Forum.Report"), false, () => _ = ReportAsync(person)) };
            if (_profile.Relation != "blocked")
                menu.Add((Text.Get("Friends.Block"), true, () => _ = BlockAsync(person)));
            FriendsPage.ShowMenu(More, PlacementMode.Bottom, menu);
        }

        private async Task BlockAsync(Person person)
        {
            int run = _run;
            if (!await Dialogs.Of(this).ConfirmAsync(Text.Get("Friends.Block"), Text.Format("Friends.Confirm.Block", person.Nickname),
                Text.Get("Friends.Block.Button")) || run != _run) return;
            string error = await FriendService.ActAsync("block", person.Id);
            if (run != _run) return;
            if (error == null)
            {
                Forget(person.Id);
                Close();
            }
            else Note.Text = ForumPage.Problem(error);
        }

        private async Task ReportAsync(Person person)
        {
            int run = _run;
            var request = new DialogRequest
            {
                Title = Text.Get("Forum.Report"), Message = person.Nickname,
                Options = FriendService.ForumReasons.Select(reason => Text.Get("Groups.Report." + reason)).ToArray(),
                InputHint = Text.Get("Groups.Report.Note"), InputMaxLength = 200,
                PrimaryText = Text.Get("Groups.Report.Button"), SecondaryText = Text.Get("Dialog.Cancel")
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) != DialogChoice.Primary || run != _run) return;
            string error = await FriendService.ReportUserAsync(person.Id, FriendService.ForumReasons[Math.Max(0, request.SelectedOption)], request.InputText?.Trim() ?? "");
            if (run == _run) Note.Text = error == null ? Text.Get("Groups.Reported") : ForumPage.Problem(error);
        }

        internal void Search()
        {
            Begin("Community.Search", 390);
            _actions = null;
            var input = new TextBox { Style = (Style)FindResource("PclTextBox"), Tag = Title.Text, MaxLength = 16, Height = 34 };
            AutomationProperties.SetName(input, Title.Text);
            var search = ActionButton(Text.Get("Friends.Search"), () => _ = FindAsync(input.Text), "PclButtonHighlight");
            search.IsEnabled = false;
            input.TextChanged += (sender, e) =>
            {
                _run++;
                Items.Children.Clear();
                _update = null;
                Note.Text = "";
                string digits = new string(input.Text.Where(c => c >= '0' && c <= '9').ToArray());
                if (digits != input.Text) { input.Text = digits; input.CaretIndex = digits.Length; }
                search.IsEnabled = digits.Length > 0 && digits[0] != '0';
            };
            input.KeyDown += (sender, e) =>
            {
                if (e.Key != Key.Enter || !search.IsEnabled) return;
                e.Handled = true;
                _ = FindAsync(input.Text);
            };
            Head.Children.Add(input);
            Head.Children.Add(search);
            input.Focus();
        }

        private async Task FindAsync(string number)
        {
            int run = ++_run;
            Items.Children.Clear();
            Note.Text = Text.Get("Friends.Searching");
            var (error, group, joined) = await FriendService.SearchGroupAsync(number);
            if (run != _run) return;
            if (error != null)
            {
                Note.Text = error == "not_found" || error == "invalid" ? Text.Get("Community.Missing") : ForumPage.Problem(error);
                return;
            }
            Note.Text = "";
            var avatar = new AvatarView(group, 44);
            var info = new StackPanel { Margin = new Thickness(12, 0, 0, 0) };
            info.Children.Add(Line(group.Name, 16, "Brush1"));
            string groupNumber = Text.Format("Groups.Number", group.Number);
            bool showSize = !group.Official || FriendService.JoinedGroup(group.Id)?.CanViewMembers == true;
            info.Children.Add(Line(showSize && group.Size > 0 ? groupNumber + "   ·   " + Text.Format("Groups.Size", group.Size) : groupNumber));
            Items.Children.Add(new DockPanel { Children = { avatar, info } });
            bool busy = false;
            Button join = null;
            join = ActionButton(Text.Get(joined ? "Forum.Group.Open" : group.Approval ? "Forum.Group.Apply" : "Groups.Join"), async () =>
            {
                if (!joined && FriendService.JoinedGroup(group.Id) == null)
                {
                    busy = true;
                    join.IsEnabled = false;
                    string problem = await FriendService.GroupActAsync("join", group.Id, "number", group.Number);
                    busy = false;
                    if (run != _run) return;
                    if (problem != null)
                    {
                        Note.Text = ForumPage.Problem(problem);
                        join.IsEnabled = true;
                        return;
                    }
                    if (FriendService.JoinedGroup(group.Id) == null)
                    {
                        join.Content = Text.Get("Forum.Group.Applied");
                        return;
                    }
                }
                var host = Host;
                Close();
                host.OpenConversation(group.Id);
            }, "PclButtonHighlight");
            _update = () =>
            {
                avatar.Update(group);
                if (busy) return;
                bool member = joined || FriendService.JoinedGroup(group.Id) != null;
                bool applied = !member && FriendService.Applied.Contains(group.Id);
                join.IsEnabled = !applied;
                join.Content = Text.Get(member ? "Forum.Group.Open" : applied ? "Forum.Group.Applied" :
                    group.Approval ? "Forum.Group.Apply" : "Groups.Join");
            };
            _update();
            Items.Children.Add(join);
        }
    }
}
