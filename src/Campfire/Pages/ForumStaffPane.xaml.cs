using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>The lists of the moderators: content in review, reports, removed content and banned users.</summary>
    public partial class ForumStaffPane : UserControl
    {
        private static readonly string[] Views = { "held", "reports", "removed", "bans" };

        private readonly Dictionary<string, RadioButton> _views = new Dictionary<string, RadioButton>();
        private readonly Dictionary<string, int> _counts = new Dictionary<string, int>();
        private readonly List<(AvatarView View, Person Person)> _avatars = new List<(AvatarView, Person)>();
        private readonly List<ForumCase> _items = new List<ForumCase>();
        private readonly List<ForumBan> _bans = new List<ForumBan>();
        private string _view = Views[0];
        private int _next, _run;
        private bool _busy, _loaded;
        private string _error, _note;

        public ForumStaffPane()
        {
            InitializeComponent();
            foreach (string view in Views)
            {
                var choice = new RadioButton { GroupName = "ForumStaffViews", Style = (Style)FindResource("PclSegment"), IsChecked = view == _view, Content = new TextBlock() };
                choice.Click += (sender, e) => Choose(view);
                _views[view] = choice;
                ListViews.Children.Add(choice);
            }
            ShowCounts();
            Text.LanguageChanged += (sender, e) =>
            {
                ShowCounts();
                ShowNote(null, false);
                Fill();
                ShowState();
            };
        }

        /// <summary>Raised with the id of a post the user wants to read.</summary>
        internal event EventHandler<long> PostRequested;

        private static string Label(string key) => Text.Get("Forum.Staff." + key);

        private int Shown => _view == "bans" ? _bans.Count : _items.Count;

        /// <summary>Loads the current list again.</summary>
        internal void Refresh()
        {
            _ = LoadAsync(false);
        }

        /// <summary>Forgets everything that belongs to the account used before.</summary>
        internal void Reset()
        {
            _run++;
            _busy = _loaded = false;
            _error = null;
            _next = 0;
            _items.Clear();
            _bans.Clear();
            _counts.Clear();
            ShowNote(null, false);
            ShowCounts();
            Fill();
            ShowState();
        }

        /// <summary>Brings the pictures up to date.</summary>
        internal void UpdateAvatars()
        {
            foreach (var (view, person) in _avatars)
                view.Update(person);
        }

        private void Choose(string view)
        {
            if (view != _view)
            {
                _view = view;
                _items.Clear();
                _bans.Clear();
                _loaded = false;
                _next = 0;
                ShowNote(null, false);
                ListMotion.Change(ListCases, Fill, false);
                ScrollCases.ScrollToTop();
            }
            Refresh();
        }

        private void BtnRefresh_Click(object sender, RoutedEventArgs e)
        {
            Refresh();
        }

        private async Task LoadAsync(bool more)
        {
            int run = ++_run;
            _busy = true;
            _error = null;
            ShowState();
            var cases = await FriendService.ForumCasesAsync(_view, more ? _next : 0);
            if (run != _run)
                return;
            _busy = false;
            _error = cases.Error;
            if (cases.Error == null)
            {
                _loaded = true;
                if (!more)
                {
                    _items.Clear();
                    _bans.Clear();
                }
                _items.AddRange(cases.Items.Where(item => _items.All(known => known.Id != item.Id || known.Kind != item.Kind)));
                _bans.AddRange(cases.Bans);
                _next = cases.Next;
                Count("held", cases.Held);
                Count("reports", cases.Reports);
                ListMotion.Change(ListCases, Fill, false);
            }
            ShowState();
            _ = Dispatcher.BeginInvoke(new Action(LoadMore), DispatcherPriority.Background);
        }

        private void ScrollCases_ScrollChanged(object sender, ScrollChangedEventArgs e)
        {
            if (e.VerticalChange > 0)
                LoadMore();
        }

        /// <summary>Loads the next page when the end of the list is near.</summary>
        private void LoadMore()
        {
            if (IsVisible && !_busy && _error == null && _next != 0 && ScrollCases.VerticalOffset > ScrollCases.ScrollableHeight - 300)
                _ = LoadAsync(true);
        }

        private void Count(string view, int? count)
        {
            if (count != null)
                _counts[view] = count.Value;
            ShowCounts();
        }

        private void ShowCounts()
        {
            foreach (var entry in _views)
            {
                _counts.TryGetValue(entry.Key, out int count);
                string text = Label("View." + entry.Key) + (count > 0 ? " " + count : "");
                Motion.ChangeText((TextBlock)entry.Value.Content, text);
                System.Windows.Automation.AutomationProperties.SetName(entry.Value, text);
            }
        }

        private void ShowState()
        {
            BtnRefresh.IsEnabled = !_busy;
            FoldBusy.Set(_busy && (Shown == 0 || _next != 0));
            bool shown = !_busy && (_error != null || _loaded && Shown == 0);
            if (shown)
            {
                LabState.Text = _error != null ? ForumPage.Problem(_error) : Label("Empty." + _view);
                BtnRetry.Visibility = _error != null ? Visibility.Visible : Visibility.Collapsed;
            }
            FoldState.Set(shown);
        }

        private void ShowNote(string text, bool isError)
        {
            void Write()
            {
                LabNote.Text = text;
                LabNote.SetResourceReference(TextBlock.ForegroundProperty, isError ? "BrushRed" : "BrushGray3");
            }
            if (text != null && _note != null && _note != text)
                Motion.Resize(PanNote, () => Motion.Exchange(LabNote, Write));
            else if (text != null)
                Write();
            _note = text;
            Motion.Unfold(PanNote, text != null);
        }

        // ======================== Rows ========================

        private void Fill()
        {
            _avatars.Clear();
            ListCases.Children.Clear();
            foreach (var item in _items)
                ListCases.Children.Add(CaseRow(item));
            foreach (var ban in _bans)
                ListCases.Children.Add(BanRow(ban));
        }

        /// <summary>A row with the picture and name of a user, <paramref name="detail"/>, more lines and buttons.</summary>
        private FrameworkElement Row(object key, Person person, string detail, FrameworkElement tag, IEnumerable<UIElement> lines, Panel actions)
        {
            var head = new DockPanel { LastChildFill = false };
            var name = ForumPage.Line(ForumPage.NameOf(person), 13, "Brush1");
            name.MaxWidth = 200;
            head.Children.Add(name);
            var more = ForumPage.Line(detail, 12, "BrushGray4");
            more.Margin = new Thickness(8, 0, 0, 0);
            head.Children.Add(more);
            if (tag != null)
                head.Children.Add(tag);
            var text = new StackPanel { Margin = new Thickness(12, 0, 0, 0) };
            text.Children.Add(head);
            foreach (var line in lines)
                text.Children.Add(line);
            actions.Margin = new Thickness(-2, 8, 0, 0);
            text.Children.Add(actions);
            var view = new AvatarView(person, 32) { VerticalAlignment = VerticalAlignment.Top };
            if (person != null)
                _avatars.Add((view, person));
            var body = new DockPanel();
            body.Children.Add(view);
            body.Children.Add(text);
            var row = new Border { Padding = new Thickness(0, 14, 0, 14), BorderThickness = new Thickness(0, 0, 0, 1), Child = body };
            row.SetResourceReference(Border.BorderBrushProperty, "Brush7");
            ListMotion.SetKey(row, key);
            return row;
        }

        private static TextBlock Paragraph(string text, string brush, double size, double height)
        {
            var block = ForumPage.Line(text, size, brush);
            block.TextWrapping = TextWrapping.Wrap;
            block.Margin = new Thickness(0, 4, 0, 0);
            block.LineHeight = 19;
            block.MaxHeight = height;
            return block;
        }

        private FrameworkElement CaseRow(ForumCase item)
        {
            var lines = new List<UIElement>();
            if (item.Title.Length > 0)
            {
                var title = Paragraph(item.Title, "Brush1", 14, 40);
                title.FontWeight = FontWeights.Bold;
                lines.Add(title);
            }
            lines.Add(Paragraph(item.Body.Trim(), "BrushGray3", 13, 95));
            if (item.Reports > 0)
            {
                string reasons = string.Join(Text.Get("Forum.Staff.Separator"), item.Reasons.Select(reason => Text.Get("Groups.Report." + reason)));
                lines.Add(Paragraph(Text.Format("Forum.Staff.Reports", item.Reports, reasons), "BrushRed", 12, 38));
                if (item.Notes.Length > 0)
                    lines.Add(Paragraph(item.Notes, "BrushGray4", 12, 95));
            }
            if (item.Hint.Length > 0)
                lines.Add(Paragraph(Text.Format("Forum.Staff.Hint", item.Hint), "BrushGray4", 12, 38));
            if (item.Gone)
                lines.Add(Paragraph(Label("Gone"), "BrushGray4", 12, 38));

            var actions = new WrapPanel();
            void Add(string label, string style, Func<Task<(bool Done, string Error)>> run, Action after = null)
            {
                actions.Children.Add(Command(Label(label), style, async () =>
                {
                    var (done, error) = await run();
                    if (error != null)
                        ShowNote(ForumPage.Problem(error), true);
                    else if (done)
                        after?.Invoke();
                }));
            }
            void Settle()
            {
                ShowNote(null, false);
                Take(() => _items.Remove(item));
            }
            Add(item.Gone ? "Ignore" : item.Held ? "Approve" : item.Removed ? "Restore" : "Keep", "PclTextButton", async () =>
            {
                string error = await FriendService.ApproveForumItemAsync(item.Kind, item.Id);
                return (error == null, error);
            }, Settle);
            if (!item.Gone && !item.Removed)
                Add("Remove", "PclDangerTextButton", () => ForumStaffDialogs.RemoveAsync(this, item.Kind, item.Id), Settle);
            if (item.Author != null && item.Author.Role == 0)
                Add("Ban", "PclDangerTextButton", () => ForumStaffDialogs.BanAsync(this, item.Author), () => ShowNote(Text.Format("Forum.Staff.Ban.Done", item.Author.Nickname), false));
            if (item.Post != 0)
                actions.Children.Add(Command(Label("Open"), "PclTextButton", () =>
                {
                    PostRequested?.Invoke(this, item.Post);
                    return Task.CompletedTask;
                }));
            var state = item.Held ? ForumPage.Badge(Text.Get("Forum.Held"), "Brush3") : item.Removed ? ForumPage.Badge(Text.Get("Forum.Removed"), "BrushRed") : null;
            return Row(item.Kind + item.Id, item.Author, Label("Kind." + item.Kind) + " · " + FriendsPage.ShortTime(item.Time), state, lines, actions);
        }

        private FrameworkElement BanRow(ForumBan ban)
        {
            string end = ban.Until == null ? Label("Ban.0") : Text.Format("Forum.Staff.Until", ban.Until.Value.ToString("yyyy-MM-dd HH:mm"));
            var actions = new WrapPanel();
            if (ban.CanLift && ban.User != null)
                actions.Children.Add(Command(Label("Unban"), "PclTextButton", async () =>
                {
                    if (!await Dialogs.Of(this).ConfirmAsync(Label("Unban"), Text.Format("Forum.Staff.Unban.Message", ban.User.Nickname), Label("Unban")))
                        return;
                    string error = await FriendService.LiftForumBanAsync(ban.User.Id);
                    ShowNote(error == null ? null : ForumPage.Problem(error), true);
                    if (error == null)
                        Take(() => _bans.Remove(ban));
                }));
            return Row("ban" + ban.User?.Id + ban.Time.Ticks, ban.User, FriendsPage.ShortTime(ban.Time) + " · " + end, null,
                ban.Reason.Length == 0 ? new UIElement[0] : new UIElement[] { Paragraph(ban.Reason, "BrushGray3", 13, 57) }, actions);
        }

        /// <summary>A text button that cannot be pressed again while its action runs.</summary>
        private Button Command(string text, string style, Func<Task> run)
        {
            var button = new Button { Content = text, Margin = new Thickness(0, 0, 16, 0), Style = (Style)FindResource(style) };
            button.Click += async (sender, e) =>
            {
                button.IsEnabled = false;
                await run();
                button.IsEnabled = true;
            };
            return button;
        }

        /// <summary>Takes a finished entry out of the list.</summary>
        private void Take(Func<bool> remove)
        {
            if (!remove())
                return;
            if (_counts.TryGetValue(_view, out int count))
                Count(_view, Math.Max(0, count - 1));
            ListMotion.Change(ListCases, Fill, false);
            if (Shown == 0 && _next != 0)
                Refresh();
            else
                ShowState();
        }
    }
}
