using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Shapes;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>
    /// The community: the boards on the left, and on the right the posts of a board, one post with its comments, or the
    /// form for a new post.
    /// </summary>
    public partial class ForumPage : UserControl
    {
        private const string All = "", Hot = ":hot", Mine = ":mine", Saved = ":saved", Drafts = ":drafts", Staff = ":staff";
        private const string HeartShape = "M8,13.5 C8,13.5 2,9.8 2,5.9 C2,4.2 3.3,2.9 5,2.9 C6.3,2.9 7.4,3.6 8,4.7 C8.6,3.6 9.7,2.9 11,2.9 C12.7,2.9 14,4.2 14,5.9 C14,9.8 8,13.5 8,13.5 Z";
        private const string StarShape = "M8,2.57 L9.71,6.15 L13.64,6.67 L10.76,9.39 L11.49,13.3 L8,11.4 L4.51,13.3 L5.24,9.39 L2.36,6.67 L6.29,6.15 Z";
        private const string BubbleShape = "M2.5,3.5 L13.5,3.5 L13.5,10.5 L7,10.5 L4.5,13 L4.5,10.5 L2.5,10.5 Z";
        private static readonly TimeSpan FeedAge = TimeSpan.FromMinutes(1);
        /// <summary>Number of opened posts kept in memory, and of comments kept with each.</summary>
        private const int KeptPosts = 20, KeptComments = 30;
        /// <summary>Length of the text of a post in the list.</summary>
        private const int ExcerptLength = 120;

        private static readonly (string Board, string Shape)[] Entries =
        {
            (All, "M2.5,3 L6.5,3 L6.5,7 L2.5,7 Z M9.5,3 L13.5,3 L13.5,7 L9.5,7 Z M2.5,9.5 L6.5,9.5 L6.5,13.5 L2.5,13.5 Z M9.5,9.5 L13.5,9.5 L13.5,13.5 L9.5,13.5 Z"),
            (Hot, HeartShape),
            ("game", "M2.5,8 L9.5,8 M6.5,5 L9.5,8 L6.5,11 M9.5,2.5 L13.5,2.5 L13.5,13.5 L9.5,13.5"),
            ("help", "M14.5,8 A6.5,6.5 0 1 1 1.5,8 A6.5,6.5 0 1 1 14.5,8 Z M6.2,6.3 C6.2,5.2 7,4.5 8,4.5 C9,4.5 9.8,5.2 9.8,6.2 C9.8,7.5 8,7.6 8,9 M8,11.4 L8,11.5"),
            ("map", "M2,4 L6,2.5 L10,4 L14,2.5 L14,12 L10,13.5 L6,12 L2,13.5 Z M6,2.5 L6,12 M10,4 L10,13.5"),
            ("chat", BubbleShape + " M5.5,7 L10.5,7"),
            ("tools", "M2.5,6 L13.5,6 L13.5,12.5 L2.5,12.5 Z M6,6 L6,3.5 L10,3.5 L10,6 M2.5,9 L13.5,9"),
            ("bell", "M8,2 C5.6,2 4,4 4,7 Q4,9 2.5,11 L2.5,12 L13.5,12 L13.5,11 Q12,9 12,7 C12,4 10.4,2 8,2 Z M7,14 L9,14"),
            ("star", StarShape),
            (Mine, "M11,5 A3,3 0 1 1 5,5 A3,3 0 1 1 11,5 M2,14 C2,8 14,8 14,14"),
            (Saved, StarShape),
            (Drafts, "M3,13 L3.7,10.1 L10.6,3.2 A1.55,1.55 0 0 1 12.8,5.4 L5.9,12.3 Z M9.2,4.6 L11.4,6.8"),
            (Staff, "M8,1.8 L13.2,3.8 L13.2,7.8 C13.2,11 11,13.2 8,14.3 C5,13.2 2.8,11 2.8,7.8 L2.8,3.8 Z M5.7,8 L7.4,9.7 L10.5,6.4"),
        };

        private readonly Dictionary<string, RadioButton> _boards = new Dictionary<string, RadioButton>();
        private readonly List<(AvatarView View, Person Person)> _feedAvatars = new List<(AvatarView, Person)>();
        private readonly List<(AvatarView View, Person Person)> _postAvatars = new List<(AvatarView, Person)>();
        private readonly List<ForumPost> _posts = new List<ForumPost>();
        /// <summary>The lists of the boards left behind, shown while their newest posts load.</summary>
        private readonly Dictionary<string, (List<ForumPost> Posts, long Next)> _boardLists = new Dictionary<string, (List<ForumPost>, long)>();
        private readonly List<ForumComment> _comments = new List<ForumComment>();
        private readonly Dictionary<long, ForumReplies> _replies = new Dictionary<long, ForumReplies>();
        private readonly Dictionary<long, FrameworkElement> _commentRows = new Dictionary<long, FrameworkElement>();
        private readonly Dictionary<long, FeedRow> _feedRows = new Dictionary<long, FeedRow>();
        private readonly Dictionary<long, FloorView> _floors = new Dictionary<long, FloorView>();
        private double _goneAbove;
        private FrameworkElement _pane;
        private bool _away;
        private string _note;
        private string _user;
        private string _board = All;
        private long _next;
        private int _feedRun;
        private bool _feedBusy;
        private string _feedError;
        private DateTime _feedTime;
        private long _postId;
        private ForumPost _post;
        /// <summary>The post from the list, shown while the whole one loads.</summary>
        private ForumPost _preview;
        /// <summary>Whether the open post waits for the connection to load again.</summary>
        private bool _retryPost;
        /// <summary>The posts opened last, the newest first.</summary>
        private readonly List<(ForumPost Post, List<ForumComment> Comments, long Next)> _opened = new List<(ForumPost, List<ForumComment>, long)>();
        private long _commentsNext;
        private ForumComment _reply;
        private (string Content, string Key) _sending;
        /// <summary>The refused parts of the new post and of the comment.</summary>
        private IReadOnlyList<string> _blockedPost = Array.Empty<string>(), _blockedComment = Array.Empty<string>();
        private readonly List<(AvatarView View, Group Group)> _groupAvatars = new List<(AvatarView, Group)>();
        private List<Group> _choices = new List<Group>();
        /// <summary>The group chosen for the new post, and the one on its card; they differ while the group is not available.</summary>
        private string _group = "", _shownGroup = "";
        private bool _filling;
        private readonly DispatcherTimer _keeping = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        private readonly DispatcherTimer _keptShown = new DispatcherTimer { Interval = TimeSpan.FromSeconds(3) };
        /// <summary>The post in the editor.</summary>
        private ForumDraft _draft = new ForumDraft();
        private Task<bool> _kept;
        /// <summary>Whether the editor was changed since it was opened, and since it was saved.</summary>
        private bool _touched, _unsaved;
        private Action _showGroup, _dismiss;
        private readonly Stack<Action> _previous = new Stack<Action>();
        private ForumPost _editing;
        /// <summary>Posts published since the list was loaded.</summary>
        private readonly HashSet<long> _newPosts = new HashSet<long>();
        private bool _changedPost;

        public ForumPage()
        {
            InitializeComponent();
            _pane = PanFeed;
            TxtTitle.MaxLength = ForumPost.TitleLimit;
            TxtComment.MaxLength = ForumComment.BodyLimit;
            MakeReadOnly(TxtPostTitle);
            MakeReadOnly(TxtPostBody);
            RichEditor.Prepare(TxtPostBody);
            TxtBody.BtnPhotos.Click += AddPhoto;
            TxtPostBody.PreviewMouseWheel += PassWheel;
            AddBoards();
            FriendService.BoardsChanged += () =>
            {
                AddBoards();
                ShowTexts();
                _feedRows.Clear();
                ListPosts.Children.Clear();
                ShowPosts(false);
                ShowDrafts();
            };
            ShowTexts();
            _boards[Staff].Visibility = Visibility.Collapsed;
            PanStaff.PostRequested += (sender, id) => _ = OpenPostAsync(id);
            FriendService.Changed += Render;
            FriendService.ForumMoved += ShowNews;
            ForumDrafts.Changed += DraftsChanged;
            _keeping.Tick += (sender, e) => KeepDraft();
            _keptShown.Tick += (sender, e) =>
            {
                _keptShown.Stop();
                Motion.ShowMessage(LabKept, "");
            };
            Text.LanguageChanged += (sender, e) =>
            {
                ShowTexts();
                _feedRows.Clear();
                ListPosts.Children.Clear();
                ShowPosts(false);
                ShowDrafts();
                ShowPost();
            };
            // The warm-up drawing at start does not load anything.
            IsVisibleChanged += (sender, e) =>
            {
                if (_pane == PanFeed && !_feedBusy && DateTime.UtcNow - _feedTime > FeedAge)
                    _feedTime = default;
                KeepDraft();
                Render();
                Watch();
            };
            Render();
        }

        /// <summary>Raised when the user wants to sign in.</summary>
        internal event EventHandler SignInRequested;

        /// <summary>Raised with the id of a group whose chat the user wants to open.</summary>
        internal event EventHandler<string> GroupRequested;

        private static string Label(string key) => Text.Get("Forum." + key);

        internal static string Problem(string error)
        {
            if (error == "photo_limit") return Text.Get("Social.limit");
            if (error != null && error.StartsWith("photo_", StringComparison.Ordinal)) return Text.Get("Social.photo_error");
            foreach (string prefix in new[] { "Forum.Error.", "Friends.Error." })
            {
                if (Text.Has(prefix + error))
                    return Text.Get(prefix + error);
            }
            return Text.Get("Friends.Error.unavailable");
        }

        /// <summary>The text of an error; <paramref name="blocked"/> are the refused parts, which are underlined.</summary>
        private static string Problem(string error, IReadOnlyList<string> blocked) => Problem(blocked.Count > 0 ? "text_marked" : error);

        internal static string NameOf(Person person) => person?.Nickname ?? Text.Get("Groups.DeletedUser");

        private static Visibility ShownWhen(bool condition) => condition ? Visibility.Visible : Visibility.Collapsed;

        // ======================== Page ========================

        private void AddBoards()
        {
            _boards.Clear();
            ListBoards.Children.Clear();
            FeedModes.Children.Clear();
            string ShapeOf(string icon)
            {
                string key = icon switch
                {
                    "box" => All, "palette" => Drafts, "server" => "game", "spark" => "star",
                    "code" => "tools", "chip" => All, _ => icon
                };
                return Entries.FirstOrDefault(e => e.Board == key).Shape ?? BubbleShape;
            }
            var choices = Entries.Where(e => e.Board == All || e.Board == Hot)
                .Concat(FriendService.BoardList.Select(b => (b.Key, ShapeOf(b.Icon))))
                .Concat(Entries.Where(e => e.Board.StartsWith(":") && e.Board != Hot));
            foreach (var (board, shape) in choices)
            {
                if (board == Mine)
                {
                    var line = new Border { Height = 1, Margin = new Thickness(16, 6, 16, 6) };
                    line.SetResourceReference(Border.BackgroundProperty, "Brush6");
                    ListBoards.Children.Add(line);
                }
                var icon = new Path
                {
                    Width = 16,
                    Height = 16,
                    Data = Geometry.Parse(shape),
                    StrokeThickness = 1.5,
                    StrokeStartLineCap = PenLineCap.Round,
                    StrokeEndLineCap = PenLineCap.Round,
                    StrokeLineJoin = PenLineJoin.Round,
                    VerticalAlignment = VerticalAlignment.Center,
                };
                var entry = new RadioButton { GroupName = "ForumBoards", Style = (Style)FindResource("PclNavItem") };
                icon.SetBinding(Shape.StrokeProperty, new System.Windows.Data.Binding { Path = new PropertyPath(System.Windows.Documents.TextElement.ForegroundProperty), RelativeSource = System.Windows.Data.RelativeSource.Self });
                var content = new StackPanel { Orientation = Orientation.Horizontal };
                content.Children.Add(icon);
                content.Children.Add(new TextBlock { Margin = new Thickness(10, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center });
                entry.Content = content;
                entry.IsChecked = board == _board;
                entry.Click += (sender, e) => ChooseBoard(board);
                _boards[board] = entry;
                (board == All || board == Hot ? FeedModes : ListBoards).Children.Add(entry);
            }
        }

        private static string BoardName(string board) => board == All ? Label("Board.latest") :
            board.StartsWith(":") ? Label("Board." + board.Substring(1)) : FriendService.BoardTitle(board);

        private string[] _postBoards = Array.Empty<string>();
        private bool _staffBoards;

        private void FillBoards(string chosen)
        {
            _staffBoards = FriendService.IsForumStaff;
            _postBoards = _editing != null ? new[] { _editing.Board } :
                FriendService.BoardList.Where(b => !b.AdminOnly || _staffBoards).Select(b => b.Key).ToArray();
            bool filling = _filling;
            _filling = true;
            CmbBoard.ItemsSource = _postBoards.Select(FriendService.BoardTitle).ToArray();
            CmbBoard.SelectedIndex = _postBoards.Length == 0 ? -1 : Math.Max(0, Array.IndexOf(_postBoards, chosen));
            _filling = filling;
        }

        /// <summary>Writes the texts that are set in code.</summary>
        private void ShowTexts()
        {
            ShowEditorLabels();
            foreach (var entry in _boards)
            {
                string name = BoardName(entry.Key);
                var label = (TextBlock)((StackPanel)entry.Value.Content).Children[1];
                label.Text = FriendService.BoardList.FirstOrDefault(b => b.Key == entry.Key)?.Name(true) ?? name;
                label.TextTrimming = TextTrimming.CharacterEllipsis;
                label.MaxWidth = 82;
                entry.Value.ToolTip = name;
                System.Windows.Automation.AutomationProperties.SetName(entry.Value, name);
            }
            LabBoard.Text = BoardName(_board);
            FillBoards(ChosenBoard);
            _choices.Clear();
            ShowLength();
            Motion.ShowMessage(LabNewProblem, "");
            ShowNote(null, false);
            Render();
        }

        private void Render()
        {
            UpdateInteractions();
            var state = FriendService.State;
            bool away = state == FriendsState.SignedOut || state == FriendsState.Banned || state == FriendsState.Unsupported;
            if (away)
            {
                PageMotion.ChangeNote(LabAway, state == FriendsState.Banned ? Text.Get("Friends.Banned") : Label(state == FriendsState.Unsupported ? "Unsupported" : "SignedOut"));
                Motion.Unfold(BtnSignIn, state == FriendsState.SignedOut);
            }
            if (away != _away)
            {
                _away = away;
                Motion.SwitchPane(away ? PanMain : (FrameworkElement)PanAway, away ? (FrameworkElement)PanAway : PanMain, away ? -1 : 1, IsVisible);
            }
            string user = state == FriendsState.SignedOut ? null : FriendService.Me?.Id ?? _user;
            if (user != _user)
            {
                _user = user;
                KeepDraft();
                ForumDrafts.Use(user);
                Reset();
            }
            foreach (var (view, person) in _feedAvatars.Concat(_postAvatars))
                view.Update(person);
            foreach (var (view, group) in _groupAvatars)
                view.Update(group);
            PanStaff.UpdateAvatars();
            ShowChoices();
            _showGroup?.Invoke();
            if (away)
                return;
            if (_retryPost && state == FriendsState.Online && _pane == PanPost && IsVisible)
            {
                _retryPost = false;
                ShowNote(null, false);
                if (_post == null)
                    PanPostBusy.Visibility = Visibility.Visible;
                _ = OpenPostAsync(_postId);
            }
            bool staff = FriendService.IsForumStaff;
            if (staff != _staffBoards) FillBoards(ChosenBoard);
            if (state == FriendsState.Online || staff)
                Motion.Unfold(_boards[Staff], staff);
            if (_board == Staff && !staff && state == FriendsState.Online)
            {
                Open(All);
                return;
            }
            ShowFeedState();
            if (_dismiss == null && IsVisible && IsHitTestVisible && state == FriendsState.Online && _pane == PanFeed && _board != Drafts && !_feedBusy
                && (_feedError == "network" || _feedTime == default))
                _ = LoadPostsAsync(false);
        }

        /// <summary>Forgets everything that belongs to the account used before.</summary>
        private void Reset()
        {
            ClearInteractions();
            _interactionLists.Clear();
            if (_dismiss != null && IsVisible) DismissDetails();
            EndEdit();
            _posts.Clear();
            _boardLists.Clear();
            FadeFeed(() => ShowPosts());
            _feedRun++;
            _feedBusy = false;
            _feedError = null;
            _feedTime = default;
            _postId = 0;
            _post = null;
            _preview = null;
            _retryPost = false;
            _opened.Clear();
            _comments.Clear();
            _replies.Clear();
            ShowPost();
            SetReply(null);
            TxtComment.Text = "";
            OpenDraft(new ForumDraft());
            PanStaff.Reset();
            if (_board == Staff)
            {
                _board = All;
                _boards[All].IsChecked = true;
                LabBoard.Text = BoardName(All);
            }
            ShowPane(PanFeed);
        }

        /// <summary>The pane with the list of the chosen board.</summary>
        private FrameworkElement ListPane => _board == Staff ? PanStaff : (FrameworkElement)PanFeed;

        private void ShowPane(FrameworkElement pane)
        {
            if (pane == _pane)
                return;
            var previous = _pane;
            _pane = pane;
            if (previous == PanNew)
                CloseDraft();
            Motion.SwitchPane(previous, pane, pane == ListPane ? -1 : 1, IsVisible);
            Watch();
        }

        // ======================== News ========================

        /// <summary>Says which page is on the screen, to receive what others publish there.</summary>
        private void Watch()
        {
            FriendService.WatchForum(this, !IsVisible ? null : _pane == PanPost && _postId != 0 ? _postId : _pane == PanFeed ? 0 : (long?)null);
        }

        private void ShowNews(ForumNews news)
        {
            if (!IsVisible)
                return;
            if (news.Comment != 0)
            {
                if (news.Post == _postId && _post != null)
                    _ = AddNewCommentAsync(news);
            }
            else if ((_board == All || _board == news.Board) && _feedTime != default && _posts.All(p => p.Id != news.Post) && _newPosts.Add(news.Post))
                ShowNewPosts();
        }

        private void ShowNewPosts()
        {
            if (_newPosts.Count > 0)
                BtnNewPosts.Content = Text.Format("Forum.NewPosts", _newPosts.Count);
            FoldNewPosts.Set(_newPosts.Count > 0);
        }

        private void BtnNewPosts_Click(object sender, RoutedEventArgs e)
        {
            ScrollFeed.ScrollToTop();
            _ = LoadPostsAsync(false);
        }

        /// <summary>Adds a comment of another user to the open post.</summary>
        private async Task AddNewCommentAsync(ForumNews news)
        {
            long id = _postId;
            bool shown = news.Floor == 0 ? _commentsNext == 0 : RepliesOn(news.Floor).Loaded && RepliesOn(news.Floor).Next == 0;
            List<ForumComment> added = null;
            if (shown)
            {
                var (error, comments, _) = await FriendService.ForumCommentsAsync(id, news.Floor, news.Comment - 1);
                if (error != null || id != _postId || _post == null)
                    return;
                added = comments.Where(c => c.Id == news.Comment).ToList();
                var known = news.Floor == 0 ? _comments : RepliesOn(news.Floor).Comments;
                if (added.Count == 0 || known.Any(c => c.Id == news.Comment))
                    return;
                Merge(known, added);
            }
            var floor = _comments.Find(c => c.Id == news.Floor);
            if (floor != null)
                floor.Replies++;
            _post.Comments++;
            ShowComments();
        }

        private void BtnSignIn_Click(object sender, RoutedEventArgs e)
        {
            SignInRequested?.Invoke(this, EventArgs.Empty);
        }

        internal void SetDetailMode(Action dismiss)
        {
            _dismiss = dismiss;
            BoardsPane.Visibility = Visibility.Collapsed;
            PanMain.ColumnDefinitions[0].Width = PanMain.ColumnDefinitions[1].Width = new GridLength(0);
        }

        internal void InvalidateFeed()
        {
            _feedTime = default;
            _opened.Clear();
        }

        internal void OpenDetail(long id)
        {
            if (_postId == id) return;
            if (_postId != 0)
            {
                var previous = _post;
                long original = _postId, next = _commentsNext;
                var comments = _comments.ToList();
                var replies = _replies.ToList();
                var reply = _reply;
                string input = TxtComment.Text;
                double offset = ScrollPost.VerticalOffset;
                _previous.Push(() =>
                {
                    _postId = original;
                    _post = previous;
                    _preview = null;
                    _comments.Clear();
                    _comments.AddRange(comments);
                    _commentsNext = next;
                    _replies.Clear();
                    foreach (var pair in replies) _replies.Add(pair.Key, pair.Value);
                    ShowNote(null, false);
                    ShowPost();
                    SetReply(reply);
                    TxtComment.Text = input;
                    ScrollPost.ScrollToVerticalOffset(offset);
                    if (previous == null) _ = OpenPostAsync(original);
                });
            }
            _ = OpenPostAsync(id);
        }

        internal void DismissDetails()
        {
            _previous.Clear();
            _retryPost = false;
            _postId = 0;
            _post = _preview = null;
            _comments.Clear();
            _replies.Clear();
            _opened.Clear();
            _dismiss?.Invoke();
            ShowPost();
            TxtComment.Text = "";
            SetReply(null);
        }

        private void BtnBack_Click(object sender, RoutedEventArgs e) => Back();

        internal bool HasChanges => _editing != null && _touched;

        internal async Task<bool> ConfirmDiscardAsync()
        {
            if (_editing == null) return true;
            if (!BtnPublish.IsEnabled) return false;
            if (_touched && !await Dialogs.Of(this).ConfirmAsync(Label("Edit"), Label("Discard"), Label("DiscardButton"))) return false;
            ShowPane(PanPost);
            return true;
        }

        internal async void Back()
        {
            if (_pane == PanInteractions)
            {
                ShowPane(ListPane);
                Render();
                return;
            }
            if (_fromInteraction && _pane == PanPost && _editing == null)
            {
                _fromInteraction = false;
                Remember();
                _postId = 0;
                _post = null;
                ShowPane(PanInteractions);
                _ = LoadInteractionsAsync(false);
                return;
            }
            if (_editing != null)
            {
                await ConfirmDiscardAsync();
                return;
            }
            BackToPosts(_changedPost);
        }

        /// <summary>Shows the list of posts again, loaded anew when <paramref name="changed"/>.</summary>
        private void BackToPosts(bool changed)
        {
            _changedPost = false;
            if (_dismiss != null)
            {
                _retryPost = false;
                if (_previous.Count > 0) _previous.Pop()();
                else DismissDetails();
                return;
            }
            if (_post != null && !changed)
            {
                int index = _posts.FindIndex(p => p.Id == _post.Id);
                if (index >= 0)
                {
                    _posts[index].Likes = _post.Likes;
                    _posts[index].Liked = _post.Liked;
                    _posts[index].Comments = _post.Comments;
                    _posts[index].Saved = _post.Saved;
                    if (_board == Saved && !_post.Saved)
                        _posts.RemoveAt(index);
                    if (_posts.Count == 0)
                        _feedTime = default;
                    ShowPosts();
                }
            }
            if (changed)
                ForgetPost(_postId);
            else
                Remember();
            _postId = 0;
            _post = null;
            if (changed)
                _feedTime = default;
            ShowPane(ListPane);
            if (_board == Staff)
                PanStaff.Refresh();
            Render();
        }

        // ======================== Parts of posts and comments ========================

        private static void MakeReadOnly(TextBoxBase box)
        {
            box.IsReadOnly = true;
            box.BorderThickness = new Thickness(0);
            box.Padding = new Thickness(0);
            box.Margin = new Thickness(box.Margin.Left - 2, box.Margin.Top, 0, 0);
            box.Background = Brushes.Transparent;
            if (box is TextBox text)
                text.TextWrapping = TextWrapping.Wrap;
            box.FocusVisualStyle = null;
            box.SetResourceReference(ForegroundProperty, "Brush1");
            box.SetResourceReference(TextBoxBase.SelectionBrushProperty, "Brush4");
        }

        /// <summary>Lets the page scroll while the mouse is over a text.</summary>
        private static void PassWheel(object sender, MouseWheelEventArgs e)
        {
            e.Handled = true;
            var parent = (UIElement)VisualTreeHelper.GetParent((UIElement)sender);
            parent.RaiseEvent(new MouseWheelEventArgs(e.MouseDevice, e.Timestamp, e.Delta) { RoutedEvent = MouseWheelEvent, Source = sender });
        }

        internal static TextBlock Line(string text, double size, string brush)
        {
            var line = new TextBlock { Text = text, FontSize = size, VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis };
            line.SetResourceReference(TextBlock.ForegroundProperty, brush);
            return line;
        }

        /// <summary>Whether <paramref name="element"/> is part of <paramref name="root"/>.</summary>
        private static bool Within(DependencyObject element, DependencyObject root)
        {
            while (element != null && element != root)
                element = LogicalTreeHelper.GetParent(element);
            return element != null;
        }

        /// <summary>A label for content that is not public; <c>null</c> for public content.</summary>
        private static Border StateTag(ForumItem item)
        {
            if (item.IsPublic)
                return null;
            return Badge(Label(item.Removed ? "Removed" : "Held"), item.Removed ? "BrushRed" : "Brush3");
        }

        /// <summary>A small label beside a name.</summary>
        internal static Border Badge(string text, string brush)
        {
            var tag = new Border { Margin = new Thickness(8, 0, 0, 0), Padding = new Thickness(6, 1, 6, 2), CornerRadius = new CornerRadius(3), VerticalAlignment = VerticalAlignment.Center };
            tag.SetResourceReference(Border.BackgroundProperty, "Brush7");
            tag.Child = Line(text, 11, brush);
            return tag;
        }

        /// <summary>Marks the owner of the community and its moderators; <c>null</c> for everyone else.</summary>
        internal static Border RoleTag(Person person)
        {
            if (person == null || person.Role <= 0) return null;
            var tag = Badge(Label("Staff.Role." + person.Role), "Brush3");
            tag.Height = LevelMark.TagHeight;
            tag.Padding = new Thickness(6, 0, 6, 0);
            return tag;
        }

        /// <summary>The name of the author with the time and other details behind it.</summary>
        private static DockPanel AuthorLine(ForumItem item, string detail, string names = null)
        {
            var line = new DockPanel { LastChildFill = false };
            var name = Line(NameOf(item.Author), 13, "Brush1");
            name.MaxWidth = names == null ? 200 : 260;
            line.Children.Add(name);
            if (item is ForumComment && FriendService.Community)
                line.Children.Add(LevelMark.Create(item.Author?.Level ?? 0));
            var role = RoleTag(item.Author);
            if (role != null)
                line.Children.Add(role);
            if (item is ForumComment comment && FriendService.Community)
            {
                CommunityDrawer.Bind(name, item.Author);
                if (names != null)
                {
                    line.Children.Add(Line(" ▸ ", 12, "BrushGray4"));
                    var target = Line(NameOf(comment.ReplyTo), 13, "Brush1");
                    target.MaxWidth = 125;
                    CommunityDrawer.Bind(target, comment.ReplyTo);
                    line.Children.Add(target);
                }
            }
            else if (names != null) name.Text = names;
            var more = Line(detail, 12, "BrushGray4");
            more.Margin = new Thickness(8, 0, 0, 0);
            line.Children.Add(more);
            if (item is ForumPost post && post.Pinned)
                line.Children.Add(Badge(Label("Staff.Pinned"), "Brush3"));
            var tag = StateTag(item);
            if (tag != null)
                line.Children.Add(tag);
            return line;
        }

        private AvatarView Picture(Person person, double size, List<(AvatarView, Person)> list)
        {
            var view = new AvatarView(person, size);
            if (list == _postAvatars) CommunityDrawer.Bind(view, person);
            if (person != null)
                list.Add((view, person));
            return view;
        }

        private Button SmallButton(object content, string name)
        {
            var button = new Button { Padding = new Thickness(8, 5, 8, 5), Style = (Style)FindResource("PclEntry"), Content = content };
            System.Windows.Automation.AutomationProperties.SetName(button, name);
            return button;
        }

        private Button LikeButton(ForumItem item)
        {
            var mark = new CountMark(HeartShape, item.Likes, item.Liked);
            var button = SmallButton(mark, Label("Like"));
            button.IsEnabled = item.IsPublic;
            button.Click += async (sender, e) =>
            {
                button.IsHitTestVisible = false;
                bool on = !item.Liked;
                mark.Set(Math.Max(0, item.Likes + (on ? 1 : -1)), on);
                string error = await FriendService.LikeAsync(item, on);
                button.IsHitTestVisible = true;
                mark.Set(item.Likes, item.Liked);
                if (error != null && _post != null)
                    ShowNote(Problem(error), true);
            };
            return button;
        }

        private Button SaveButton(ForumPost post)
        {
            var mark = new CountMark(StarShape, Label("Save"), post.Saved);
            var button = SmallButton(mark, Label("Save"));
            button.Click += async (sender, e) =>
            {
                button.IsHitTestVisible = false;
                bool on = !post.Saved;
                mark.Set(0, on);
                string error = await FriendService.SaveForumPostAsync(post, on);
                button.IsHitTestVisible = true;
                mark.Set(0, post.Saved);
                if (error != null && _post == post)
                    ShowNote(Problem(error), true);
            };
            return button;
        }

        /// <summary>The group attached to a post, with <paramref name="action"/> at its right side.</summary>
        private Border GroupCard(Group group, double size, FrameworkElement action, out TextBlock name)
        {
            var texts = new StackPanel { Margin = new Thickness(10, 0, 10, 0), VerticalAlignment = VerticalAlignment.Center };
            name = Line(NameWithSize(group), 13, "Brush1");
            texts.Children.Add(name);
            var number = Line(Text.Format("Groups.Number", group.Number), 12, "BrushGray4");
            number.Margin = new Thickness(0, 2, 0, 0);
            texts.Children.Add(number);
            var row = new DockPanel();
            var picture = new AvatarView(group, size);
            _groupAvatars.RemoveAll(entry => !Within(entry.View, this));
            _groupAvatars.Add((picture, group));
            row.Children.Add(picture);
            if (action != null)
            {
                DockPanel.SetDock(action, Dock.Right);
                row.Children.Add(action);
            }
            row.Children.Add(texts);
            var card = new Border { Padding = new Thickness(11, 9, 11, 9), CornerRadius = new CornerRadius(6), BorderThickness = new Thickness(1), Child = row };
            card.SetResourceReference(Border.BorderBrushProperty, "Brush6");
            return card;
        }

        private static string NameWithSize(Group group) => group.Name + " (" + group.Size + ")";

        /// <summary>Shows the group of the open post with a button that joins it, or opens its chat for members.</summary>
        private void ShowPostGroup()
        {
            _showGroup = null;
            PostGroup.Content = null;
            PostGroup.Visibility = ShownWhen(_post.Group != null);
            if (_post.Group == null)
                return;
            var post = _post;
            bool busy = false;
            var label = new TextBlock();
            var spinner = new Control { HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, Opacity = 0, Visibility = Visibility.Collapsed, Style = (Style)FindResource("PclSpinner") };
            var content = new Grid();
            content.Children.Add(label);
            content.Children.Add(spinner);
            var button = new Button { Height = 30, MinWidth = 84, VerticalAlignment = VerticalAlignment.Center, FontWeight = FontWeights.Bold, Style = (Style)FindResource("PclButtonHighlight"), Content = content };
            PostGroup.Content = GroupCard(post.Group, 40, button, out var name);
            _showGroup = () =>
            {
                var joined = FriendService.JoinedGroup(post.Group.Id);
                Motion.ChangeText(name, NameWithSize(joined ?? post.Group));
                bool applied = joined == null && FriendService.Applied.Contains(post.Group.Id);
                string text = joined != null ? Label("Group.Open") : applied ? Label("Group.Applied") : post.Group.Approval ? Label("Group.Apply") : Text.Get("Groups.Join");
                if (busy || label.Text == text)
                    label.Text = text;
                else
                    PageMotion.ExchangeInPlace(label, () => label.Text = text, button);
                System.Windows.Automation.AutomationProperties.SetName(button, text);
                button.IsEnabled = !busy && !applied && (joined != null || post.IsPublic);
            };
            _showGroup();
            button.Click += async (sender, e) =>
            {
                if (FriendService.JoinedGroup(post.Group.Id) != null)
                {
                    GroupRequested?.Invoke(this, post.Group.Id);
                    return;
                }
                busy = true;
                button.IsEnabled = false;
                Motion.ShowBusy(label, spinner, true);
                string error = await FriendService.GroupActAsync("join", post.Group.Id, "post", post.Id);
                busy = false;
                Motion.ShowBusy(label, spinner, false);
                if (_post != post)
                    return;
                _showGroup();
                ShowNote(error == null ? null : Problem(error), true);
            };
        }

        // ======================== Posts ========================

        /// <summary>Shows the posts of a board, the saved posts or the drafts.</summary>
        internal void Open(string board)
        {
            if (_editing != null) return;
            if (board == "interactions") { ShowInteractions(); return; }
            if (board == "saved" || board == "drafts" || board == "mine" || board == "staff") board = ":" + board;
            if (!_boards.ContainsKey(board)) board = All;
            _boards[board].IsChecked = true;
            ChooseBoard(board);
        }

        private void ChooseBoard(string board)
        {
            _fromInteraction = false;
            bool again = board == _board && _pane == ListPane;
            if (board != _board)
            {
                if (_posts.Count > 0)
                    _boardLists[_board] = (_posts.ToList(), _next);
                _board = board;
                Motion.ChangeText(LabBoard, BoardName(board));
                _posts.Clear();
                _next = 0;
                if (_boardLists.TryGetValue(board, out var kept))
                {
                    _posts.AddRange(kept.Posts);
                    _next = kept.Next;
                }
                FadeFeed(() =>
                {
                    ScrollFeed.ScrollToTop();
                    ShowPosts();
                    ShowDrafts();
                });
                _feedRun++;
                _feedError = null;
                _feedTime = default;
                _feedBusy = false;
                _newPosts.Clear();
                ShowNewPosts();
            }
            Remember();
            _postId = 0;
            _post = null;
            ShowPane(ListPane);
            if (_board == Staff)
                PanStaff.Refresh();
            else if (_board == Drafts)
                ShowFeedState();
            else if (again || _feedTime == default)
                _ = LoadPostsAsync(false);
        }

        private void BtnRefresh_Click(object sender, RoutedEventArgs e)
        {
            _ = LoadPostsAsync(false);
        }

        private void BtnFeedRetry_Click(object sender, RoutedEventArgs e)
        {
            _ = LoadPostsAsync(_posts.Count > 0 && _next != 0);
        }

        /// <summary>Loads the first page, or the following one when <paramref name="more"/>.</summary>
        private async Task LoadPostsAsync(bool more)
        {
            if (FriendService.State != FriendsState.Online)
            {
                FriendService.Retry();
                return;
            }
            int run = ++_feedRun;
            _feedBusy = true;
            _feedError = null;
            ShowFeedState();
            long before = more ? _next : 0;
            var (error, posts, next) = _board == Mine ? await FriendService.MyForumPostsAsync(before)
                : _board == Saved ? await FriendService.SavedForumPostsAsync(before) : await FriendService.ForumPostsAsync(_board, before, _newPosts.Count > 0);
            if (run != _feedRun)
                return;
            _feedBusy = false;
            if (!_boards.ContainsKey(_board))
            {
                Open(All);
                return;
            }
            _feedError = error;
            _feedTime = DateTime.UtcNow;
            if (error == null)
            {
                if (!more)
                {
                    _posts.Clear();
                    _newPosts.Clear();
                    ShowNewPosts();
                }
                _posts.AddRange(posts);
                if (more)
                    ShowPosts();
                else
                    ShowFirstPosts();
                _next = next;
            }
            else if (error == "closed")
            {
                _posts.Clear();
                _boardLists.Clear();
                FadeFeed(() => ShowPosts());
            }
            ShowFeedState();
            _ = Dispatcher.BeginInvoke(new Action(FillFeed), DispatcherPriority.Background);
        }

        private void ScrollFeed_ScrollChanged(object sender, ScrollChangedEventArgs e)
        {
            if (e.VerticalChange > 0)
                FillFeed();
        }

        /// <summary>Loads the next page when the end of the list is near.</summary>
        private void FillFeed()
        {
            if (_pane == PanFeed && IsVisible && !_feedBusy && _feedError == null && _next != 0
                && ScrollFeed.VerticalOffset > ScrollFeed.ScrollableHeight - 300)
                _ = LoadPostsAsync(true);
        }

        /// <summary>Shows below the posts whether more are loading, none exist, or loading failed.</summary>
        private void ShowFeedState()
        {
            bool online = FriendService.State == FriendsState.Online, drafts = _board == Drafts;
            bool busy = drafts ? ForumDrafts.All == null : !online || _feedBusy || _feedTime == default;
            BtnRefresh.IsEnabled = !busy;
            Motion.PopIn(BtnRefresh, !drafts);
            BtnNew.IsEnabled = _user != null && _feedError != "closed" && _postBoards.Length > 0;
            FoldFeedBusy.Set(busy);
            Motion.ChangeText(LabFeedBusy, online ? Label("Loading") : Text.Get("Friends.Connecting"));
            bool empty = drafts ? ForumDrafts.All?.Count == 0 : _posts.Count == 0 && _next == 0;
            bool note = !busy && (_feedError != null || empty || drafts);
            if (note)
            {
                string text = _feedError != null ? Problem(_feedError) : Label(drafts ? empty ? "Drafts.Empty" : "Drafts.Note" : _board == Saved ? "Saved.Empty" : "Empty");
                void Fill()
                {
                    LabFeedNote.Text = text;
                    BtnFeedRetry.Visibility = ShownWhen(_feedError != null);
                }
                if (LabFeedNote.Text != text)
                    Motion.Resize(PanFeedNote, () => Motion.Exchange(PanFeedNote, Fill));
                else
                    Fill();
            }
            FoldFeedNote.Set(note);
        }

        /// <summary>Runs a change of the whole list of posts; the old view of it fades into the new one.</summary>
        private void FadeFeed(Action change)
        {
            var picture = Ghost.Capture(ScrollFeed);
            change();
            Ghost.Leave(ScrollFeed, picture, new Rect(ScrollFeed.RenderSize), 140);
            PageMotion.FadeIn((FrameworkElement)ScrollFeed.Content);
        }

        /// <summary>Shows a list loaded anew from its beginning. Posts that were in view glide to their places.</summary>
        private void ShowFirstPosts()
        {
            if (ScrollFeed.VerticalOffset <= 0)
                ListMotion.Change(ListPosts, () => ShowPosts(false), false);
            else
                FadeFeed(() =>
                {
                    ScrollFeed.ScrollToTop();
                    ShowPosts(false);
                });
        }

        /// <summary>
        /// Brings the list in line with the known posts. Rows that stay keep their place; rows of posts that were not in the
        /// list before rise in when <paramref name="animate"/>.
        /// </summary>
        private void ShowPosts(bool animate = true)
        {
            var known = new HashSet<long>(_feedRows.Keys);
            foreach (long id in known.Where(id => _posts.All(p => p.Id != id)).ToList())
            {
                ListPosts.Children.Remove(_feedRows[id].Row);
                _feedRows.Remove(id);
            }
            int entered = 0;
            for (int i = 0; i < _posts.Count; i++)
            {
                var post = _posts[i];
                _feedRows.TryGetValue(post.Id, out var shown);
                if (shown?.Post != post)
                {
                    if (shown != null)
                        ListPosts.Children.Remove(shown.Row);
                    _feedRows[post.Id] = shown = PostRow(post);
                    if (animate && !known.Contains(post.Id))
                        ListMotion.Enter(shown.Row, entered++);
                }
                shown.Likes.Set(post.Likes, post.Liked);
                shown.Comments.Set(post.Comments, false);
                if (i < ListPosts.Children.Count && ListPosts.Children[i] == shown.Row)
                    continue;
                ListPosts.Children.Remove(shown.Row);
                ListPosts.Children.Insert(i, shown.Row);
            }
            _feedAvatars.RemoveAll(entry => !Within(entry.View, ListPosts));
            if (_posts.Count == 0)
                _next = 0;
        }

        /// <summary>A post in the list with the parts that change.</summary>
        private sealed class FeedRow
        {
            public ForumPost Post;
            public Button Row;
            public CountMark Likes, Comments;
        }

        private FeedRow PostRow(ForumPost post)
        {
            var text = new StackPanel { Margin = new Thickness(12, 0, 0, 0) };
            string detail = FriendsPage.ShortTime(post.Time);
            text.Children.Add(AuthorLine(post, FriendService.Boards.Contains(_board) ? detail : detail + " · " + BoardName(post.Board)));
            var title = Line(post.Title, 14, "Brush1");
            title.FontWeight = FontWeights.Bold;
            title.Margin = new Thickness(0, 5, 0, 0);
            text.Children.Add(title);
            var body = Line(string.Join(" ", post.Body.Split(new[] { '\n' }, StringSplitOptions.RemoveEmptyEntries)), 13, "BrushGray3");
            body.Margin = new Thickness(0, 4, 0, 0);
            body.TextWrapping = TextWrapping.Wrap;
            body.LineHeight = 19;
            body.MaxHeight = 38;
            text.Children.Add(body);
            if (post.Photos.Count > 0)
            {
                var strip = new WrapPanel();
                foreach (var photo in post.Photos.Take(3)) strip.Children.Add(PhotoTile(photo.Id, photo.State, 72, 72));
                text.Children.Add(strip);
            }
            if (post.Group != null)
            {
                var card = GroupCard(post.Group, 30, null, out _);
                card.Margin = new Thickness(0, 9, 0, 1);
                card.HorizontalAlignment = HorizontalAlignment.Left;
                text.Children.Add(card);
            }
            var counters = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(-1, 7, 0, 0) };
            var likes = new CountMark(HeartShape, post.Likes, post.Liked);
            counters.Children.Add(likes);
            var comments = new CountMark(BubbleShape, post.Comments, false) { Margin = new Thickness(18, 0, 0, 0) };
            counters.Children.Add(comments);
            text.Children.Add(counters);

            var grid = new DockPanel();
            grid.Children.Add(Picture(post.Author, 36, _feedAvatars));
            grid.Children.Add(text);
            var row = new Button { Style = (Style)FindResource("PclEntry"), Padding = new Thickness(12, 11, 12, 11), Margin = new Thickness(0, 0, 0, 2), Content = grid };
            ListMotion.SetKey(row, post.Id);
            System.Windows.Automation.AutomationProperties.SetName(row, post.Title);
            row.Click += (sender, e) => _ = OpenPostAsync(post.Id);
            return new FeedRow { Post = post, Row = row, Likes = likes, Comments = comments };
        }

        // ======================== Drafts ========================

        private void DraftsChanged()
        {
            if (_board != Drafts)
                return;
            ListMotion.Change(ListDrafts, ShowDrafts, false);
            ShowFeedState();
        }

        /// <summary>Fills the list of drafts; it is empty while posts are shown.</summary>
        private void ShowDrafts()
        {
            ListDrafts.Children.Clear();
            if (_board != Drafts || ForumDrafts.All == null)
                return;
            foreach (var draft in ForumDrafts.All)
                ListDrafts.Children.Add(DraftRow(draft));
        }

        private Grid DraftRow(ForumDraft draft)
        {
            bool named = !string.IsNullOrWhiteSpace(draft.Title);
            string name = named ? draft.Title.Trim() : Label("Drafts.Untitled");
            var text = new StackPanel { Margin = new Thickness(0, 0, 36, 0) };
            var title = Line(name, 14, named ? "Brush1" : "BrushGray4");
            title.FontWeight = FontWeights.Bold;
            text.Children.Add(title);
            string start = string.Join(" ", draft.Body.Split(new[] { '\n' }, StringSplitOptions.RemoveEmptyEntries)).Trim();
            if (start.Length > 0)
            {
                var body = Line(start, 13, "BrushGray3");
                body.Margin = new Thickness(0, 4, 0, 0);
                body.TextWrapping = TextWrapping.Wrap;
                body.LineHeight = 19;
                body.MaxHeight = 38;
                text.Children.Add(body);
            }
            string board = draft.Board;
            var detail = Line(FriendService.BoardTitle(board) + " · " + FriendsPage.ShortTime(draft.Time), 12, "BrushGray4");
            detail.Margin = new Thickness(0, 6, 0, 0);
            text.Children.Add(detail);

            var open = new Button { Style = (Style)FindResource("PclEntry"), Padding = new Thickness(12, 11, 12, 11), Content = text };
            System.Windows.Automation.AutomationProperties.SetName(open, name);
            open.Click += (sender, e) =>
            {
                OpenDraft(draft);
                ShowPane(PanNew);
                TxtBody.FocusText();
            };
            var glyph = new Path { Style = (Style)FindResource("Glyph"), StrokeThickness = 1.4, Data = Geometry.Parse("M3,4.5 L13,4.5 M6,4.5 L6,2.5 L10,2.5 L10,4.5 M4.2,4.5 L4.8,13.5 L11.2,13.5 L11.8,4.5 M6.8,7 L6.8,11 M9.2,7 L9.2,11") };
            var delete = new Button { Style = (Style)FindResource("IconButton"), Margin = new Thickness(0, 0, 10, 0), HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Center, Content = glyph, ToolTip = Label("Drafts.Delete") };
            System.Windows.Automation.AutomationProperties.SetName(delete, Label("Drafts.Delete"));
            delete.Click += async (sender, e) =>
            {
                if (await Dialogs.Of(this).ConfirmAsync(Label("Drafts.Delete"), Label("Drafts.Confirm"), Label("Delete")))
                    ForumDrafts.Delete(draft.Id);
            };
            var row = new Grid { Margin = new Thickness(0, 0, 0, 2) };
            row.Children.Add(open);
            row.Children.Add(delete);
            ListMotion.SetKey(row, draft.Id);
            return row;
        }

        // ======================== One post ========================

        /// <summary>Keeps the open post with its first floors for the next time it is opened.</summary>
        private void Remember()
        {
            if (_post == null)
                return;
            var comments = _comments.Take(KeptComments).ToList();
            long next = _comments.Count > KeptComments ? comments[comments.Count - 1].Id : _commentsNext;
            ForgetPost(_post.Id);
            _opened.Insert(0, (_post, comments, next));
            if (_opened.Count > KeptPosts)
                _opened.RemoveAt(KeptPosts);
        }

        private void ForgetPost(long post)
        {
            _opened.RemoveAll(entry => entry.Post.Id == post);
            foreach (var list in _boardLists.Values)
                list.Posts.RemoveAll(entry => entry.Id == post);
        }

        /// <summary>Whether two versions of a post or comment look the same.</summary>
        private static bool Same(ForumItem a, ForumItem b) =>
            a.Id == b.Id && a.Body == b.Body && a.Likes == b.Likes && a.Liked == b.Liked && a.Held == b.Held && a.Removed == b.Removed
            && a.Author?.Id == b.Author?.Id && a.Author?.Nickname == b.Author?.Nickname && a.Author?.AvatarTag == b.Author?.AvatarTag
            && a.Author?.Role == b.Author?.Role && a.Author?.Level == b.Author?.Level;

        private bool Shows(ForumPost post, List<ForumComment> comments, long next) =>
            _post != null && _commentsNext == next && Same(_post, post) && _post.Photos.SequenceEqual(post.Photos) && _post.Title == post.Title && _post.Style == post.Style && _post.EditedAt == post.EditedAt
            && _post.Board == post.Board && _post.Comments == post.Comments && _post.Saved == post.Saved && _post.Pinned == post.Pinned
            && _post.Locked == post.Locked && _post.Group?.Id == post.Group?.Id && _post.Group?.Name == post.Group?.Name
            && _post.Group?.Size == post.Group?.Size && _comments.Count == comments.Count
            && _comments.Zip(comments, (a, b) => Same(a, b) && a.Replies == b.Replies && a.Gone == b.Gone).All(same => same);

        private async Task OpenPostAsync(long id)
        {
            bool again = id == _postId;
            _retryPost = false;
            if (!again)
            {
                Remember();
                _postId = id;
                Watch();
                var kept = _opened.FirstOrDefault(entry => entry.Post.Id == id);
                _post = kept.Post;
                _preview = _post == null ? _posts.FirstOrDefault(p => p.Id == id) : null;
                _comments.Clear();
                _replies.Clear();
                if (_post != null)
                {
                    _comments.AddRange(kept.Comments);
                    _commentsNext = kept.Next;
                }
                TxtComment.Text = "";
                SetReply(null);
                ShowNote(null, false);
                ShowPost();
                ListMotion.StopScrolling(ScrollPost);
                ScrollPost.ScrollToTop();
                ShowPane(PanPost);
            }
            var (error, post, comments, next) = await FriendService.OpenForumPostAsync(id);
            if (id != _postId)
                return;
            if (error != null)
            {
                _retryPost = error == "network";
                if (error == "post_gone")
                {
                    _feedTime = default;
                    ForgetPost(id);
                    _post = _preview = null;
                    ShowPost();
                }
                PageMotion.Vanish(PanPostBusy);
                ShowNote(Problem(error), true);
                return;
            }
            if (again)
                _replies.Clear();
            else if (Shows(post, comments, next))
                return;
            _post = post;
            _comments.Clear();
            _comments.AddRange(comments);
            _commentsNext = next;
            ShowPost();
        }

        private void ShowPost()
        {
            _showGroup = null;
            _postAvatars.Clear();
            ListComments.Children.Clear();
            _floors.Clear();
            _commentRows.Clear();
            bool loaded = _post != null;
            var shown = _post ?? _preview;
            if (!loaded)
                PanPostBusy.Visibility = Visibility.Visible;
            else if (_preview != null)
            {
                _preview = null;
                PanPostBusy.Visibility = Visibility.Collapsed;
            }
            else
                PageMotion.Vanish(PanPostBusy);
            Motion.Show(PanPostContent, shown != null);
            Motion.Show(PanPostRest, loaded);
            Motion.PopIn(BtnPostMore, loaded && MenuFor(_post).Count > 0);
            Motion.Show(PanComposer, loaded && CanComment);
            Motion.ChangeText(LabPostBoard, shown != null ? BoardName(shown.Board) : Label("Post"));
            if (shown == null)
                return;

            var author = new StackPanel { Margin = new Thickness(12, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            var name = new StackPanel { Orientation = Orientation.Horizontal, Children = { Line(NameOf(shown.Author), 14, "Brush1") } };
            if (FriendService.Community)
            {
                name.Children.Add(LevelMark.Create(shown.Author?.Level ?? 0));
                CommunityDrawer.Bind(name, shown.Author);
            }
            var role = RoleTag(shown.Author);
            if (role != null) name.Children.Add(role);
            author.Children.Add(name);
            var time = Line(shown.Time.ToString("yyyy-MM-dd HH:mm"), 12, "BrushGray4");
            time.Margin = new Thickness(0, 2, 0, 0);
            author.Children.Add(time);
            var header = new DockPanel();
            header.Children.Add(Picture(shown.Author, 40, _postAvatars));
            header.Children.Add(author);
            PostHeader.Content = header;
            TxtPostTitle.Text = shown.Title;
            Edited.Visibility = ShownWhen(shown.EditedAt > 0);
            string body = loaded || shown.Body.Length < ExcerptLength ? shown.Body : shown.Body + "…";
            ShowPhotos(shown);
            RichPost.Parse(body, shown.Style).Show(TxtPostBody.Document, true);
            LabPostState.Text = loaded ? PostState ?? "" : "";
            LabPostState.Visibility = ShownWhen(loaded && PostState != null);
            if (!loaded)
                return;
            ShowPostGroup();
            PostLike.Content = new StackPanel { Orientation = Orientation.Horizontal, Children = { LikeButton(_post), SaveButton(_post) } };
            ShowComments(false);
        }

        /// <summary>Whether the user can write under the open post.</summary>
        private bool CanComment => _post.IsPublic && (!_post.Locked || FriendService.IsForumStaff);

        /// <summary>What is special about the open post, or <c>null</c>.</summary>
        private string PostState => _post.Removed || _post.Held
            ? Label((_post.IsMine ? "" : "Staff.") + (_post.Removed ? "Removed.Post" : "Held.Post"))
            : _post.Locked ? Label("Staff.Locked") : null;

        /// <summary>Shows a change of the board or the comment lock of the open post.</summary>
        private void UpdatePost()
        {
            string state = PostState;
            if (state != null)
                LabPostState.Text = state;
            Motion.Unfold(LabPostState, state != null);
            Motion.Show(PanComposer, CanComment);
            Motion.ChangeText(LabPostBoard, BoardName(_post.Board));
        }

        /// <summary>
        /// Brings the comments in line with the known ones. Rows that stay are kept; new rows open or, as a
        /// <paramref name="page"/> at the end, rise in; rows that are gone close first and are removed then.
        /// </summary>
        private void ShowComments(bool animate = true, bool page = false)
        {
            string count = Text.Format("Forum.Comments", _post.Comments);
            if (animate)
                Motion.ChangeText(LabComments, count);
            else
                LabComments.Text = count;
            FoldNoComments.Set(_comments.Count == 0 && _commentsNext == 0, animate);
            FoldMoreComments.Set(_commentsNext != 0, animate);
            foreach (long id in _floors.Keys.Where(id => _comments.All(c => c.Id != id)).ToList())
            {
                TakeOut(ListComments, _floors[id].Root, animate);
                foreach (long reply in _floors[id].Rows.Keys)
                    _commentRows.Remove(reply);
                _floors.Remove(id);
                _commentRows.Remove(id);
            }
            int index = 0, entered = 0;
            foreach (var floor in _comments)
            {
                bool known = _floors.TryGetValue(floor.Id, out var view);
                if (!known)
                {
                    _floors[floor.Id] = view = new FloorView();
                    _commentRows[floor.Id] = view.Root;
                    PutIn(ListComments, view.Root, index, animate && !page, 0);
                    if (animate && page)
                        ListMotion.Enter(view.Panel, entered++);
                }
                index = ListComments.Children.IndexOf(view.Root) + 1;
                ShowFloor(view, floor, animate && known);
            }
            _postAvatars.RemoveAll(entry => !Within(entry.View, PanPostContent));
            if (_goneAbove > 0)
                ScrollPost.ScrollToVerticalOffset(ScrollPost.VerticalOffset - _goneAbove);
            _goneAbove = 0;
        }

        /// <summary>One comment on the post with the replies and the buttons below it.</summary>
        private sealed class FloorView
        {
            public readonly StackPanel Panel = new StackPanel { Margin = new Thickness(0, 12, 0, 0) };
            public readonly Grid Own = new Grid();
            public readonly StackPanel List = new StackPanel();
            public readonly Fold Root, Replies, Actions;
            public readonly Dictionary<long, (ForumComment Comment, Grid Holder, Fold Root)> Rows = new Dictionary<long, (ForumComment, Grid, Fold)>();
            public ForumComment Comment;
            public string ActionsKey;

            public FloorView()
            {
                Replies = new Fold { Margin = new Thickness(40, 0, 0, 0), IsOpen = false, Child = List };
                Actions = new Fold { Margin = new Thickness(40, 0, 0, 0), IsOpen = false };
                Panel.Children.Add(Own);
                Panel.Children.Add(Replies);
                Panel.Children.Add(Actions);
                Root = new Fold { Child = Panel };
            }
        }

        private void ShowFloor(FloorView view, ForumComment floor, bool animate)
        {
            if (view.Comment != floor)
            {
                view.Comment = floor;
                view.Own.Children.Clear();
                view.Own.Children.Add(CommentRow(floor, floor.Id));
            }
            _replies.TryGetValue(floor.Id, out var replies);
            var known = replies?.Comments ?? new List<ForumComment>();
            bool open = replies?.Open == true && known.Count > 0, wasOpen = view.Replies.IsOpen;

            foreach (long id in view.Rows.Keys.Where(id => known.All(c => c.Id != id)).ToList())
            {
                TakeOut(view.List, view.Rows[id].Root, animate);
                view.Rows.Remove(id);
                _commentRows.Remove(id);
            }
            int index = 0, entered = 0;
            foreach (var reply in known)
            {
                if (view.Rows.TryGetValue(reply.Id, out var row))
                {
                    if (row.Comment != reply)
                    {
                        row.Holder.Children.Clear();
                        row.Holder.Children.Add(CommentRow(reply, floor.Id));
                        view.Rows[reply.Id] = (reply, row.Holder, row.Root);
                    }
                }
                else
                {
                    var holder = new Grid { Margin = new Thickness(0, 8, 0, 0) };
                    holder.Children.Add(CommentRow(reply, floor.Id));
                    row = (reply, holder, new Fold { Child = holder });
                    view.Rows[reply.Id] = row;
                    _commentRows[reply.Id] = row.Root;
                    PutIn(view.List, row.Root, index, animate && wasOpen, ListMotion.Delay(entered));
                    if (animate && open)
                        ListMotion.Enter(holder, entered);
                    entered++;
                }
                index = view.List.Children.IndexOf(row.Root) + 1;
            }
            view.Replies.Set(open, animate);
            ShowActions(view, floor, replies, animate);
        }

        /// <summary>The buttons below the replies, or a spinner while replies load.</summary>
        private void ShowActions(FloorView view, ForumComment floor, ForumReplies replies, bool animate)
        {
            bool open = replies?.Open == true && replies.Comments.Count > 0;
            bool more = open && (replies.Next != 0 || !replies.Loaded && floor.Replies > replies.Comments.Count);
            string key = replies?.Loading == true ? "busy" : open ? more ? "more" : "hide" : floor.Replies > 0 ? "show" + floor.Replies : null;
            if (key == view.ActionsKey)
                return;
            view.ActionsKey = key;
            view.Actions.Set(key != null, animate);
            if (key == null)
                return;
            var actions = new StackPanel { Orientation = Orientation.Horizontal, Height = 20, Margin = new Thickness(-2, 4, 0, 0) };
            if (key == "busy")
                actions.Children.Add(new Control { Margin = new Thickness(2, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center, Style = (Style)FindResource("PclSpinner") });
            else if (open)
            {
                if (more)
                    actions.Children.Add(FloorButton(Label("Replies.More"), () => _ = LoadRepliesAsync(floor.Id)));
                actions.Children.Add(FloorButton(Label("Replies.Hide"), () => ToggleReplies(floor.Id)));
            }
            else
                actions.Children.Add(FloorButton(Text.Format("Forum.Replies.Show", floor.Replies), () => ToggleReplies(floor.Id)));
            view.Actions.Child = actions;
            if (!animate || !Motion.Enabled)
                return;
            actions.Opacity = 0;
            ListMotion.Fade(actions, 1, 180);
        }

        /// <summary>Puts a new row at its place; it opens after <paramref name="delay"/> milliseconds when <paramref name="animate"/>.</summary>
        private static void PutIn(Panel list, Fold row, int index, bool animate, int delay)
        {
            if (animate)
                row.IsOpen = false;
            list.Children.Insert(index, row);
            row.Set(true, animate, delay);
        }

        /// <summary>Closes a row and removes it. A row above the visible part goes at once, and the visible part stays where it is.</summary>
        private void TakeOut(Panel list, Fold row, bool animate)
        {
            if (animate && row.IsVisible && row.TranslatePoint(new Point(0, row.ActualHeight), ScrollPost).Y <= 0)
            {
                _goneAbove += row.ActualHeight;
                animate = false;
            }
            row.Set(false, animate, 0, () => list.Children.Remove(row));
        }

        private Button FloorButton(string text, Action run)
        {
            var button = new Button { Content = text, Margin = new Thickness(0, 0, 14, 0), VerticalAlignment = VerticalAlignment.Center, Style = (Style)FindResource("PclTextButton") };
            button.Click += (sender, e) => run();
            return button;
        }

        /// <summary>One comment on <paramref name="floor"/>: the floor itself or a reply.</summary>
        private FrameworkElement CommentRow(ForumComment comment, long floor)
        {
            if (comment.Gone)
            {
                var gone = Line(Label("CommentGone"), 13, "BrushGray4");
                gone.Margin = new Thickness(40, 4, 0, 0);
                return gone;
            }
            bool answers = comment.ReplyId != 0 && comment.ReplyId != floor;
            var text = new StackPanel { Margin = new Thickness(10, 0, 0, 0) };
            text.Children.Add(AuthorLine(comment, FriendsPage.ShortTime(comment.Time), answers ? NameOf(comment.Author) + " ▸ " + NameOf(comment.ReplyTo) : null));
            Control body;
            if (comment.Mentions.Count > 0)
                body = MentionBody(comment);
            else
            {
                body = new TextBox { Text = comment.Body, FontSize = 13, Margin = new Thickness(0, 4, 0, 0) };
                MakeReadOnly((TextBox)body);
            }
            text.Children.Add(body);

            var actions = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(-8, 2, 0, 0) };
            if (comment.IsPublic)
            {
                actions.Children.Add(LikeButton(comment));
            }
            if (MenuFor(comment).Count > 0)
            {
                var dots = new Path { Width = 16, Height = 16, Data = Geometry.Parse("M3,8 L3.01,8 M8,8 L8.01,8 M13,8 L13.01,8"), StrokeThickness = 2.4, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round };
                dots.SetResourceReference(Shape.StrokeProperty, "BrushGray4");
                var more = SmallButton(dots, Label("More"));
                more.Click += (sender, e) => FriendsPage.ShowMenu(more, PlacementMode.Bottom, MenuFor(comment));
                actions.Children.Add(more);
            }
            text.Children.Add(actions);

            var row = new DockPanel();
            row.Children.Add(Picture(comment.Author, comment.Id == floor ? 30 : 24, _postAvatars));
            row.Children.Add(text);
            if (comment.IsPublic && CanComment)
            {
                row.Background = Brushes.Transparent;
                row.Cursor = Cursors.Hand;
                row.PreviewMouseLeftButtonUp += (sender, e) =>
                {
                    bool selected = body is TextBox plain ? plain.SelectionLength > 0 : !((RichTextBox)body).Selection.IsEmpty;
                    if (!CanComment || selected && body.IsMouseOver) return;
                    for (var part = e.OriginalSource as DependencyObject; part != null && part != row;
                         part = part is Visual ? VisualTreeHelper.GetParent(part) : LogicalTreeHelper.GetParent(part))
                        if (part is ButtonBase || part is System.Windows.Documents.Hyperlink || part is FrameworkElement item && item.Cursor == Cursors.Hand && item.ReadLocalValue(CursorProperty) != DependencyProperty.UnsetValue)
                            return;
                    SetReply(comment);
                    TxtComment.Focus();
                };
            }
            return row;
        }

        /// <summary>The floor a comment stands on; its own id for a floor.</summary>
        private long FloorOf(ForumComment comment)
        {
            foreach (var entry in _replies)
            {
                if (entry.Value.Comments.Any(c => c.Id == comment.Id))
                    return entry.Key;
            }
            return comment.Id;
        }

        private ForumReplies RepliesOn(long floor)
        {
            if (!_replies.TryGetValue(floor, out var replies))
                _replies[floor] = replies = new ForumReplies();
            return replies;
        }

        /// <summary>Adds comments in order, replacing those already known.</summary>
        private static void Merge(List<ForumComment> known, List<ForumComment> page)
        {
            known.RemoveAll(old => page.Any(c => c.Id == old.Id));
            known.AddRange(page);
            known.Sort((a, b) => a.Id.CompareTo(b.Id));
        }

        /// <summary>Shows or hides the replies on a floor; a floor that starts above the view is scrolled to when it closes.</summary>
        private void ToggleReplies(long floor)
        {
            var replies = RepliesOn(floor);
            replies.Open = !replies.Open;
            if (replies.Open && !replies.Loaded)
            {
                _ = LoadRepliesAsync(floor);
                return;
            }
            ShowComments();
            if (!replies.Open && _commentRows.TryGetValue(floor, out var row) && TopOf(row) < ScrollPost.VerticalOffset)
                ListMotion.ScrollTo(ScrollPost, start => TopOf(row) - 8, Fold.Time);
        }

        /// <summary>Loads the next replies on a floor.</summary>
        private async Task LoadRepliesAsync(long floor)
        {
            long id = _postId;
            var replies = RepliesOn(floor);
            if (replies.Loading || replies.Loaded && replies.Next == 0)
                return;
            replies.Loading = true;
            ShowComments();
            var (error, comments, next) = await FriendService.ForumCommentsAsync(id, floor, replies.Next);
            replies.Loading = false;
            if (id != _postId || _post == null || !_replies.TryGetValue(floor, out var now) || now != replies)
                return;
            if (error == null)
            {
                Merge(replies.Comments, comments);
                replies.Next = next;
                replies.Loaded = true;
            }
            else
                replies.Open = replies.Loaded && replies.Open;
            ShowNote(error == null ? null : Problem(error), true);
            ShowComments();
        }

        /// <summary>The distance of a row from the start of the scrolled content.</summary>
        private double TopOf(FrameworkElement row) => ScrollPost.VerticalOffset + row.TranslatePoint(new Point(0, 0), ScrollPost).Y;

        /// <summary>Scrolls until the whole comment is in view, and marks it for a moment.</summary>
        private void ShowNewComment(long comment, long floor)
        {
            if (!_commentRows.TryGetValue(comment, out var row) || !_floors.TryGetValue(floor == 0 ? comment : floor, out var view))
                return;
            ListMotion.Highlight(floor == 0 ? view.Own : view.Rows[comment].Holder);
            if (floor == 0)
            {
                ListMotion.ScrollTo(ScrollPost, start => ScrollPost.ScrollableHeight);
                return;
            }
            ListMotion.ScrollTo(ScrollPost, start =>
            {
                double top = TopOf(row) - 8, bottom = TopOf(row) + row.ActualHeight + 12 - ScrollPost.ViewportHeight;
                return top < start ? top : bottom > start ? Math.Min(top, bottom) : start;
            });
        }

        /// <summary>Takes a deleted comment out of the page, and with a floor also its replies.</summary>
        private void Remove(ForumComment comment)
        {
            long floor = FloorOf(comment);
            int shown = comment.IsPublic ? 1 : 0;
            if (_reply != null && (_reply.Id == comment.Id || FloorOf(_reply) == comment.Id))
                SetReply(null);
            if (floor == comment.Id)
            {
                int hidden = _replies.TryGetValue(floor, out var replies) ? replies.Comments.Count(c => !c.IsPublic) : 0;
                shown += Math.Max(0, comment.Replies - hidden);
                DropFloor(floor);
            }
            else
            {
                _replies[floor].Comments.RemoveAll(c => c.Id == comment.Id);
                var parent = _comments.Find(c => c.Id == floor);
                if (parent != null)
                {
                    parent.Replies = Math.Max(0, parent.Replies - 1);
                    if (parent.Gone && parent.Replies == 0)
                        DropFloor(floor);
                }
            }
            _post.Comments = Math.Max(0, _post.Comments - shown);
            ShowComments();
        }

        private void DropFloor(long floor)
        {
            _comments.RemoveAll(c => c.Id == floor);
            _replies.Remove(floor);
        }

        /// <summary>Takes everything a user wrote out of the comments.</summary>
        private void RemoveAllOf(string user)
        {
            if (_reply != null && (_reply.Author?.Id == user || _comments.Any(c => c.Id == FloorOf(_reply) && c.Author?.Id == user)))
                SetReply(null);
            foreach (var floor in _comments.Where(c => c.Author?.Id == user).ToList())
                DropFloor(floor.Id);
            foreach (var replies in _replies.Values)
                replies.Comments.RemoveAll(c => c.Author?.Id == user);
            ShowComments();
        }

        private async void BtnMoreComments_Click(object sender, RoutedEventArgs e)
        {
            long id = _postId;
            BtnMoreComments.IsEnabled = false;
            Motion.ShowBusy(BtnMoreComments, SpinMoreComments, true);
            var (error, comments, next) = await FriendService.ForumCommentsAsync(id, 0, _commentsNext);
            BtnMoreComments.IsEnabled = true;
            Motion.ShowBusy(BtnMoreComments, SpinMoreComments, false);
            if (id != _postId || _post == null)
                return;
            ShowNote(error == null ? null : Problem(error), true);
            if (error != null)
                return;
            Merge(_comments, comments);
            _commentsNext = next;
            ShowComments(page: true);
        }

        /// <summary>Shows the result of an action above the comment box; <c>null</c> hides it.</summary>
        private void ShowNote(string text, bool isError)
        {
            void Fill()
            {
                LabPostNote.Text = text;
                LabPostNote.SetResourceReference(TextBlock.ForegroundProperty, isError ? "BrushRed" : "BrushGray3");
            }
            if (text != null && _note != null && _note != text)
                Motion.Resize(PanPostNote, () => Motion.Exchange(LabPostNote, Fill));
            else if (text != null)
                Fill();
            _note = text;
            Motion.Unfold(PanPostNote, text != null);
        }

        // ======================== Actions on posts and comments ========================

        private void BtnPostMore_Click(object sender, RoutedEventArgs e)
        {
            if (_post != null)
                FriendsPage.ShowMenu(BtnPostMore, PlacementMode.Bottom, MenuFor(_post));
        }

        /// <summary>What the user can do with a post or comment.</summary>
        private List<(string Label, bool Danger, Action Run)> MenuFor(ForumItem item)
        {
            var actions = new List<(string, bool, Action)>();
            bool manages = !item.IsMine && FriendService.CanManage(item.Author);
            if (item is ForumPost post && (manages || item.IsMine && FriendService.IsForumStaff))
            {
                actions.Add((Label(post.Pinned ? "Staff.Unpin" : "Staff.Pin"), false, () => _ = ArrangeAsync(async () => await FriendService.PinForumPostAsync(post, !post.Pinned))));
                actions.Add((Label(post.Locked ? "Staff.Unlock" : "Staff.Lock"), false, () => _ = ArrangeAsync(async () => await FriendService.LockForumPostAsync(post, !post.Locked))));
                actions.Add((Label("Staff.Move"), false, () => _ = ArrangeAsync(async () => (await ForumStaffDialogs.MoveAsync(this, post)).Error)));
            }
            if (item.IsMine)
            {
                if (item is ForumPost own && FriendService.Community && !own.Locked && !own.Removed)
                    actions.Add((Label("Edit"), false, () => Edit(own)));
                actions.Add((Label("Delete"), true, () => _ = DeleteAsync(item)));
                return actions;
            }
            if (manages)
            {
                if (!item.IsPublic)
                    actions.Add((Label(item.Held ? "Staff.Approve" : "Staff.Restore"), false, () => _ = ApproveAsync(item)));
                if (!item.Removed)
                    actions.Add((Label("Staff.Remove." + item.Kind), true, () => _ = RemoveAsync(item)));
                if (item.Author?.Role == 0)
                    actions.Add((Label("Staff.Ban"), true, () => _ = BanAsync(item.Author)));
            }
            else
                actions.Add((Label("Report"), false, () => _ = ReportAsync(item)));
            if (item.Author != null)
                actions.Add((Label("Block"), true, () => _ = BlockAsync(item)));
            return actions;
        }

        // ======================== Moderation ========================

        /// <summary>Runs a change of the open post by a moderator, and shows its result.</summary>
        private async Task ArrangeAsync(Func<Task<string>> change)
        {
            var post = _post;
            string error = await change();
            if (_post != post || post == null)
                return;
            ShowNote(error == null ? null : Problem(error), true);
            if (error != null)
                return;
            _feedTime = default;
            UpdatePost();
        }

        private async Task ApproveAsync(ForumItem item)
        {
            long id = _postId;
            string error = await FriendService.ApproveForumItemAsync(item.Kind, item.Id);
            if (id != _postId || _post == null)
                return;
            ShowNote(error == null ? null : Problem(error), true);
            if (error != null)
                return;
            _feedTime = default;
            await OpenPostAsync(id);
        }

        private async Task RemoveAsync(ForumItem item)
        {
            long id = _postId;
            var (done, error) = await ForumStaffDialogs.RemoveAsync(this, item.Kind, item.Id);
            if (id != _postId || _post == null || !done && error == null)
                return;
            ShowNote(error == null ? null : Problem(error), true);
            if (error != null)
                return;
            if (item is ForumPost)
            {
                BackToPosts(true);
                return;
            }
            var comment = (ForumComment)item;
            if (comment.Replies > 0 && FloorOf(comment) == comment.Id)
            {
                var (problem, comments, _) = await FriendService.ForumCommentsAsync(id, 0, comment.Id - 1);
                var gone = comments?.Find(c => c.Id == comment.Id);
                if (id != _postId || _post == null)
                    return;
                if (problem == null && gone != null)
                {
                    if (_reply?.Id == comment.Id)
                        SetReply(null);
                    Merge(_comments, new List<ForumComment> { gone });
                    _post.Comments = Math.Max(0, _post.Comments - 1);
                    ShowComments();
                    return;
                }
            }
            Remove(comment);
        }

        private async Task BanAsync(Person user)
        {
            long id = _postId;
            var (done, error) = await ForumStaffDialogs.BanAsync(this, user);
            if (id == _postId && (done || error != null))
                ShowNote(done ? Text.Format("Forum.Staff.Ban.Done", user.Nickname) : Problem(error), !done);
        }

        // ======================== Own content ========================

        private async Task DeleteAsync(ForumItem item)
        {
            long id = _postId;
            if (!await Dialogs.Of(this).ConfirmAsync(Label("Delete." + item.Kind), Label("Confirm." + item.Kind), Label("Delete")))
                return;
            string error = await FriendService.DeleteForumItemAsync(item);
            if (id != _postId || _post == null)
                return;
            if (error != null)
            {
                ShowNote(Problem(error), true);
                return;
            }
            if (item is ForumPost)
            {
                BackToPosts(true);
                return;
            }
            ShowNote(null, false);
            Remove((ForumComment)item);
        }

        private async Task BlockAsync(ForumItem item)
        {
            long id = _postId;
            if (!await Dialogs.Of(this).ConfirmAsync(Label("Block"), Text.Format("Forum.Confirm.Block", item.Author.Nickname), Text.Get("Friends.Block.Button")))
                return;
            string error = await FriendService.ActAsync("block", item.Author.Id);
            if (error == null)
            {
                _feedTime = default;
                _opened.Clear();
            }
            if (id != _postId || _post == null)
                return;
            if (error != null)
                ShowNote(Problem(error), true);
            else if (item.Author.Id == _post.Author?.Id)
                BackToPosts(true);
            else
            {
                ShowNote(null, false);
                RemoveAllOf(item.Author.Id);
            }
        }

        private async Task ReportAsync(ForumItem item)
        {
            long id = _postId;
            var request = new DialogRequest
            {
                Title = Label("Report"),
                Message = Label("Report.Message"),
                Options = FriendService.ForumReasons.Select(reason => Text.Get("Groups.Report." + reason)).ToArray(),
                InputHint = Text.Get("Groups.Report.Note"),
                InputMaxLength = 200,
                PrimaryText = Label("Report"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) != DialogChoice.Primary)
                return;
            string error = await FriendService.ReportForumItemAsync(item, FriendService.ForumReasons[Math.Max(0, request.SelectedOption)], (request.InputText ?? "").Trim());
            if (id == _postId)
                ShowNote(error == null ? Text.Get("Groups.Reported") : Problem(error), error != null);
        }

        // ======================== Writing ========================

        /// <summary>The key of a submission; the same content keeps its key until it is published.</summary>
        private string KeyFor(string content)
        {
            if (_sending.Content != content)
                _sending = (content, Guid.NewGuid().ToString("N"));
            return _sending.Key;
        }

        private static string Clean(TextBox box) => box.Text.Replace("\r\n", "\n").Trim();

        private void SetReply(ForumComment comment)
        {
            _reply = comment;
            FoldReply.Set(comment != null);
            if (comment != null)
                Motion.ChangeText(LabReply, Text.Format("Forum.ReplyTo", NameOf(comment.Author)));
        }

        private void BtnReplyCancel_Click(object sender, RoutedEventArgs e)
        {
            SetReply(null);
        }

        private void TxtComment_PreviewKeyDown(object sender, KeyEventArgs e)
        {
            if (MentionKey(e.Key))
            {
                e.Handled = true;
                return;
            }
            if (e.Key != Key.Enter || Keyboard.Modifiers != ModifierKeys.Control)
                return;
            e.Handled = true;
            BtnComment_Click(sender, e);
        }

        private void TxtComment_TextChanged(object sender, TextChangedEventArgs e)
        {
            if (_blockedComment.Count > 0)
                MarkComment(_blockedComment);
            UpdateMentions();
        }

        /// <summary>Underlines the refused parts of the comment.</summary>
        private void MarkComment(IReadOnlyList<string> words)
        {
            var places = BlockedWords.Find(TxtComment.Text, words ?? Array.Empty<string>());
            _blockedComment = places.Count > 0 ? words : Array.Empty<string>();
            WavyUnderline.Show(TxtComment, places);
        }

        private async void BtnComment_Click(object sender, RoutedEventArgs e)
        {
            string body = Clean(TxtComment);
            if (_post == null || !BtnComment.IsEnabled)
                return;
            if (body.Length == 0)
            {
                TxtComment.Focus();
                return;
            }
            long id = _postId, reply = _reply?.Id ?? 0, floor = _reply == null ? 0 : FloorOf(_reply);
            BtnComment.IsEnabled = false;
            Motion.ShowBusy(LabSend, SpinSend, true);
            var (error, blocked, comment) = await FriendService.PublishForumCommentAsync(KeyFor(id + "/" + reply + "/" + body), id, body, reply, Mentioned(body));
            BtnComment.IsEnabled = true;
            Motion.ShowBusy(LabSend, SpinSend, false);
            if (error == null)
                _sending = default;
            if (id != _postId || _post == null)
                return;
            MarkComment(blocked);
            ShowNote(error == null ? null : Problem(error, blocked), true);
            if (error == "comment_gone")
                SetReply(null);
            if (error != null)
                return;
            TxtComment.Text = "";
            SetReply(null);

            // Shows the new comment at its place.
            if (floor != 0)
            {
                RepliesOn(floor).Open = true;
                if (!RepliesOn(floor).Loaded)
                    await LoadRepliesAsync(floor);
            }
            var (problem, comments, _) = await FriendService.ForumCommentsAsync(id, floor, comment - 1);
            var added = comments?.Where(c => c.Id == comment).ToList();
            if (problem != null || added.Count == 0 || id != _postId || _post == null)
                return;
            if (floor == 0)
                Merge(_comments, added);
            else
            {
                Merge(RepliesOn(floor).Comments, added);
                var parent = _comments.Find(c => c.Id == floor);
                if (parent != null)
                    parent.Replies++;
            }
            _post.Comments += added.Count(c => c.IsPublic);
            ShowComments();
            ShowNewComment(comment, floor);
        }

        private void BtnNew_Click(object sender, RoutedEventArgs e)
        {
            if (_pane == PanNew)
            {
                TxtTitle.Focus();
                return;
            }
            OpenDraft(new ForumDraft { Board = _postBoards.Contains(_board) ? _board : ChosenBoard });
            _postId = 0;
            _post = null;
            ShowPane(PanNew);
            TxtTitle.Focus();
        }

        private void Edit(ForumPost post)
        {
            if (_post != post || _pane != PanPost) return;
            KeepDraft();
            _editing = post;
            CmbBoard.IsEnabled = BoardsPane.IsEnabled = false;
            OpenDraft(new ForumDraft
            {
                Title = post.Title, Body = post.Body, Style = post.Style, Board = post.Board, Group = post.Group?.Id ?? ""
            });
            ShowEditorLabels();
            ShowPane(PanNew);
            TxtTitle.Focus();
        }

        private void ShowEditorLabels()
        {
            EditorTitle.Text = Label(_editing == null ? "New" : "Edit");
            LabPublish.Text = _editing == null ? Label("Publish") : Text.Get("Account.save");
        }

        private void EndEdit()
        {
            if (_editing == null) return;
            _editing = null;
            FillBoards(ChosenBoard);
            _unsaved = _touched = false;
            BoardsPane.IsEnabled = CmbBoard.IsEnabled = true;
            ShowEditorLabels();
        }

        private string ChosenBoard => CmbBoard.SelectedIndex >= 0 && CmbBoard.SelectedIndex < _postBoards.Length ? _postBoards[CmbBoard.SelectedIndex] : "";

        /// <summary>Puts a draft into the editor.</summary>
        private void OpenDraft(ForumDraft draft)
        {
            KeepDraft();
            _draft = draft;
            _touched = false;
            _filling = true;
            FillBoards(draft.Board);
            TxtTitle.IsUndoEnabled = false;
            TxtTitle.Text = draft.Title;
            TxtTitle.IsUndoEnabled = true;
            TxtBody.Show(RichPost.Parse(draft.Body, draft.Style));
            RefreshPhotos();
            _filling = false;
            _group = draft.Group;
            ShowChoices(true);
            MarkPost(null);
            Motion.ShowMessage(LabNewProblem, ChosenBoard == "" ? Problem("board_denied") : "");
        }

        /// <summary>Notes a change of the new post and saves it within a moment.</summary>
        private void NoteEdit()
        {
            if (_filling)
                return;
            if (_blockedPost.Count > 0)
                MarkPost(_blockedPost);
            if (_blockedPost.Count == 0)
                Motion.ShowMessage(LabNewProblem, "");
            _touched = true;
            if (_editing != null) return;
            _unsaved = true;
            if (!_keeping.IsEnabled)
                _keeping.Start();
        }

        /// <summary>Underlines the refused parts of the new post.</summary>
        private void MarkPost(IReadOnlyList<string> words)
        {
            string title = TxtTitle.Text, body = TxtBody.Post.Text;
            var places = BlockedWords.Find(title + "\n" + body, words ?? Array.Empty<string>());
            _blockedPost = places.Count > 0 ? words : Array.Empty<string>();
            WavyUnderline.Show(TxtTitle, BlockedWords.Within(places, 0, title.Length));
            TxtBody.Underline(BlockedWords.Within(places, title.Length + 1, body.Length));
        }

        /// <summary>Puts the new post into the drafts; one without a text leaves them.</summary>
        internal void KeepDraft()
        {
            _keeping.Stop();
            if (_editing != null || !_unsaved)
                return;
            _unsaved = false;
            _draft = new ForumDraft
            {
                Id = _draft.Id,
                Time = DateTime.Now,
                Board = ChosenBoard,
                Title = TxtTitle.Text,
                Body = TxtBody.Post.Text,
                Style = TxtBody.Post.Style,
                Group = _group,
                Photos = _draft.Photos,
            };
            if (_draft.IsEmpty)
                ForumDrafts.Delete(_draft.Id);
            else
                _kept = ForumDrafts.Save(_draft);
        }

        /// <summary>Saves the new post when the editor closes and tells where it is.</summary>
        private async void CloseDraft()
        {
            if (_editing != null) { EndEdit(); return; }
            KeepDraft();
            if (!_touched)
                return;
            _touched = false;
            if (_draft.IsEmpty)
                return;
            bool done = await _kept;
            LabKept.SetResourceReference(TextBlock.ForegroundProperty, done ? "BrushGray3" : "BrushRed");
            Motion.ShowMessage(LabKept, Label(done ? "Drafts.Kept" : "Drafts.Failed"));
            _keptShown.Stop();
            _keptShown.Start();
        }

        /// <summary>Fills the list of groups that can be attached and selects the chosen one.</summary>
        private void ShowChoices(bool choose = false)
        {
            var groups = FriendService.AttachableGroups.ToList();
            if (_editing?.Group != null && groups.All(g => g.Id != _editing.Group.Id)) groups.Add(_editing.Group);
            FoldGroup.Set(groups.Count > 0);
            if (!choose && CmbGroup.HasItems && groups.Select(ContentOf).SequenceEqual(_choices.Select(ContentOf)))
                return;
            _choices = groups;
            _filling = true;
            CmbGroup.ItemsSource = new[] { Label("Group.None") }.Concat(groups.Select(NameWithSize)).ToArray();
            CmbGroup.SelectedIndex = groups.FindIndex(g => g.Id == _group) + 1;
            _filling = false;
            ShowChosenGroup();
        }

        private static (string, string, string) ContentOf(Group group) => (group.Id, NameWithSize(group), group.AvatarTag);

        private void CmbGroup_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (_filling)
                return;
            _group = CmbGroup.SelectedIndex > 0 ? _choices[CmbGroup.SelectedIndex - 1].Id : "";
            NoteEdit();
            ShowChosenGroup();
        }

        /// <summary>Shows the card of the group chosen for the new post.</summary>
        private void ShowChosenGroup()
        {
            var group = CmbGroup.SelectedIndex > 0 ? _choices[CmbGroup.SelectedIndex - 1] : null;
            bool other = _shownGroup != (group?.Id ?? "");
            _shownGroup = group?.Id ?? "";
            void Fill() => NewGroup.Content = GroupCard(group, 34, null, out _);
            if (group != null && other)
                Motion.Exchange(NewGroup, Fill);
            else if (group != null)
                Fill();
            FoldGroupCard.Set(group != null);
        }

        private void CmbBoard_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            NoteEdit();
        }

        private void NewPost_TextChanged(object sender, TextChangedEventArgs e)
        {
            NoteEdit();
        }

        private void TxtBody_Changed(object sender, EventArgs e)
        {
            NoteEdit();
            ShowLength();
        }

        private void ShowLength()
        {
            LabLength.Text = TxtBody.Post.Text.Length + " / " + ForumPost.BodyLimit;
        }

        private async void BtnPublish_Click(object sender, RoutedEventArgs e)
        {
            string board = ChosenBoard, group = _shownGroup, title = TxtTitle.Text.Trim(), body = TxtBody.Post.Text, style = TxtBody.Post.Style;
            if (_editing == null && !_postBoards.Contains(board))
            {
                Motion.ShowMessage(LabNewProblem, Problem("board_denied"));
                return;
            }
            int length = body.Trim().Length;
            if (title.Length == 0 || length == 0 || length > ForumPost.BodyLimit)
            {
                Motion.ShowMessage(LabNewProblem, Problem(title.Length == 0 ? "title_empty" : length == 0 ? "empty" : "long"));
                if (title.Length == 0)
                    TxtTitle.Focus();
                else
                    TxtBody.FocusText();
                return;
            }
            string user = _user;
            KeepDraft();
            var draft = _draft;
            Motion.ShowMessage(LabNewProblem, "");
            TxtBody.BtnPhotos.IsEnabled = DraftPhotos.IsEnabled = false;
            BtnPublish.IsEnabled = false;
            Motion.ShowBusy(LabPublish, SpinPublish, true);
            var editing = _editing;
            var (error, blocked, id) = editing != null
                ? await FriendService.EditPostAsync(editing, title, body, style, group)
                : await FriendService.PublishForumPostAsync(draft.KeyFor(board + "/" + group + "/" + title + "/" + body + "/" + style + "/" + string.Join(",", draft.Photos)), board, title, body, style, group, draft.Photos);
            TxtBody.BtnPhotos.IsEnabled = DraftPhotos.IsEnabled = true;
            BtnPublish.IsEnabled = true;
            Motion.ShowBusy(LabPublish, SpinPublish, false);
            if (user != _user)
                return;
            if (error != null)
            {
                MarkPost(blocked);
                Motion.ShowMessage(LabNewProblem, Problem(error, blocked));
                return;
            }
            _feedTime = default;
            if (editing != null)
            {
                if (_editing != editing) return;
                _changedPost = true;
                ForgetPost(id);
                ShowPane(PanPost);
                await OpenPostAsync(id);
                return;
            }
            if (_draft.Id == draft.Id)
            {
                _unsaved = false;
                OpenDraft(new ForumDraft { Board = board });
            }
            ForumDrafts.Delete(draft.Id);
            if (_pane == PanNew && _draft.IsEmpty && !_touched)
                await OpenPostAsync(id);
        }
    }
}
