using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    public partial class ForumPage
    {
        private string _segment = "all";
        /// <summary>The first page of each filter as last loaded.</summary>
        private readonly Dictionary<string, List<Interaction>> _interactionLists = new Dictionary<string, List<Interaction>>();
        private long _interactionNext, _interactionRevision;
        private int _interactionRun, _readRun;
        private bool _fromInteraction, _readingPage, _interactionFailed;
        private readonly List<(AvatarView View, Person Person)> _interactionAvatars = new List<(AvatarView, Person)>();
        private readonly List<(Interaction Item, FrameworkElement Row, FrameworkElement Dot)> _interactions =
            new List<(Interaction, FrameworkElement, FrameworkElement)>();

        internal bool IsViewing(long post) => IsVisible && (_pane == PanInteractions || _pane == PanPost && post > 0 && _postId == post);

        private void ClearInteractions()
        {
            _readRun++;
            _interactionRun++;
            _readingPage = false;
            _fromInteraction = false;
            _interactionNext = _interactionRevision = 0;
            _interactionAvatars.Clear();
            _interactions.Clear();
            InteractionList.Children.Clear();
        }

        private void UpdateInteractions()
        {
            int? count = FriendService.InteractionCount;
            BtnInteractions.Visibility = ShownWhen(count.HasValue);
            ReadAll.IsEnabled = count > 0;
            MuteInteractions.IsChecked = FriendService.InteractionsMuted;
            if (!Equals(InteractionCount.Tag, count))
            {
                InteractionCount.Tag = count;
                InteractionCount.Content = count > 0 ? FriendsPage.Badge(count.Value) : null;
            }
            foreach (var (view, person) in _interactionAvatars) view.Update(person);
            if (_pane != PanInteractions || !IsVisible || FriendService.State != FriendsState.Online) return;
            if (!count.HasValue)
            {
                ClearInteractions();
                _interactionLists.Clear();
                ShowPane(ListPane);
            }
            else if (!_readingPage && _interactionRevision != FriendService.InteractionRevision)
                _ = LoadInteractionsAsync(false);
            else QueueRead();
        }

        private void ShowInteractions()
        {
            if (FriendService.InteractionCount == null) return;
            Remember();
            _post = null;
            _postId = 0;
            ShowPane(PanInteractions);
            _ = LoadInteractionsAsync(false);
        }

        private void BtnInteractions_Click(object sender, RoutedEventArgs e) => ShowInteractions();

        private void MuteInteractions_Click(object sender, RoutedEventArgs e) =>
            FriendService.InteractionsMuted = MuteInteractions.IsChecked == true;

        private void Segment_Click(object sender, RoutedEventArgs e)
        {
            _segment = (string)((RadioButton)sender).Tag;
            InteractionScroll.ScrollToTop();
            ClearInteractions();
            if (_interactionLists.TryGetValue(_segment, out var kept))
                foreach (var item in kept) AddInteraction(item);
            _ = LoadInteractionsAsync(false);
        }

        private void MoreInteractions_Click(object sender, RoutedEventArgs e) => _ = LoadInteractionsAsync(_interactionNext != 0);

        private async Task LoadInteractionsAsync(bool more)
        {
            int run = ++_interactionRun;
            _readingPage = true;
            _interactionFailed = false;
            _interactionRevision = FriendService.InteractionRevision;
            if (!more) _interactionNext = 0;
            MoreInteractions.Visibility = Visibility.Collapsed;
            InteractionStatus.Visibility = Visibility.Visible;
            InteractionStatus.Text = Label("Loading");
            var (error, rows, next) = await FriendService.InteractionsAsync(_segment, _interactionNext);
            if (run != _interactionRun) return;
            _readingPage = false;
            if (error == null)
            {
                if (!more)
                {
                    _interactions.Clear();
                    _interactionAvatars.Clear();
                    InteractionList.Children.Clear();
                    _interactionLists[_segment] = rows;
                }
                foreach (var item in rows)
                    if (!_interactions.Any(r => r.Item.Id == item.Id)) AddInteraction(item);
                _interactionNext = next;
            }
            _interactionFailed = error != null;
            if (error == "closed") _interactionLists.Clear();
            InteractionStatus.Text = error != null ? Problem(error) : Text.Get("Interactions.empty");
            InteractionStatus.Visibility = ShownWhen(error != null || _interactions.Count == 0);
            MoreInteractions.Content = Label(error != null ? "Retry" : "MoreComments");
            MoreInteractions.Visibility = ShownWhen(error != null || next != 0);
            if (_pane == PanInteractions && error == null && _interactionRevision != FriendService.InteractionRevision)
                _ = LoadInteractionsAsync(false);
            else QueueRead();
        }

        private void AddInteraction(Interaction item)
        {
            var row = new DockPanel { Margin = new Thickness(4, 10, 4, 10) };
            var avatar = Picture(item.Actor, 38, _interactionAvatars);
            avatar.VerticalAlignment = VerticalAlignment.Top;
            avatar.Margin = new Thickness(0, 0, 12, 0);
            if (item.Actor != null) CommunityDrawer.Bind(avatar, item.Actor);
            row.Children.Add(avatar);
            var body = new StackPanel();
            var heading = new DockPanel();
            var dot = new Border { Width = 7, Height = 7, CornerRadius = new CornerRadius(4), Margin = new Thickness(8, 0, 0, 0), Visibility = ShownWhen(item.Unread) };
            dot.SetResourceReference(BackgroundProperty, "BrushRed");
            DockPanel.SetDock(dot, Dock.Right);
            heading.Children.Add(dot);
            var time = Line(FriendsPage.ShortTime(item.Time), 12, "BrushGray4");
            time.Margin = new Thickness(8, 0, 0, 0);
            DockPanel.SetDock(time, Dock.Right);
            heading.Children.Add(time);
            heading.Children.Add(Line(item.Title, 14, "Brush1"));
            body.Children.Add(heading);
            foreach (string text in new[] { item.Summary, string.IsNullOrEmpty(item.Original) ? null : Text.Format("Interactions.original", item.Original) })
            {
                if (string.IsNullOrEmpty(text)) continue;
                var label = Line(text, 13, "BrushGray3");
                label.TextWrapping = TextWrapping.Wrap;
                label.LineHeight = 19;
                label.MaxHeight = 38;
                label.Margin = new Thickness(0, 5, 0, 0);
                body.Children.Add(label);
            }
            var button = SmallButton(body, item.Title);
            button.HorizontalContentAlignment = HorizontalAlignment.Stretch;
            button.Click += async (s, e) => await OpenInteractionAsync(item, item.CanReply);
            row.Children.Add(button);
            InteractionList.Children.Add(row);
            _interactions.Add((item, row, dot));
        }

        private void Interactions_Scrolled(object sender, ScrollChangedEventArgs e)
        {
            if (_pane != PanInteractions) return;
            if (!_readingPage && !_interactionFailed && _interactionNext > 0 &&
                InteractionScroll.VerticalOffset + 150 > InteractionScroll.ScrollableHeight)
                _ = LoadInteractionsAsync(true);
            QueueRead();
        }

        internal async void QueueRead()
        {
            if (_pane != PanInteractions || !_interactions.Any(r => r.Item.Unread)) return;
            int run = ++_readRun;
            await Task.Delay(850);
            if (run != _readRun || !IsVisible || _pane != PanInteractions || Window.GetWindow(this)?.IsActive != true) return;
            var visible = _interactions.Where(r => r.Item.Unread && r.Row.IsVisible && r.Row.ActualHeight > 0 &&
                r.Row.TranslatePoint(new Point(), InteractionScroll).Y < InteractionScroll.ViewportHeight &&
                r.Row.TranslatePoint(new Point(0, r.Row.ActualHeight), InteractionScroll).Y > 0).Take(20).Select(r => r.Item).ToList();
            if (visible.Count > 0) await MarkAsync(visible);
        }

        private async void ReadAll_Click(object sender, RoutedEventArgs e) => await MarkAsync(null);

        private async Task MarkAsync(List<Interaction> rows)
        {
            int run = _interactionRun;
            string error = await FriendService.ReadInteractionsAsync(rows);
            if (run != _interactionRun) return;
            if (error != null)
            {
                InteractionStatus.Text = Problem(error);
                InteractionStatus.Visibility = Visibility.Visible;
                MoreInteractions.Content = Label("Retry");
                MoreInteractions.Visibility = Visibility.Visible;
                return;
            }
            foreach (var entry in _interactions.Where(r => rows == null || rows.Contains(r.Item)))
            {
                entry.Item.Unread = false;
                entry.Dot.Visibility = Visibility.Collapsed;
            }
        }

        internal async Task OpenInteractionAsync(Interaction item, bool reply)
        {
            if (item.Unread) _ = MarkAsync(new List<Interaction> { item });
            if (item.Kind == "follow" && item.Actor != null)
            {
                if (_pane != PanInteractions) ShowInteractions();
                ((MainWindow)Window.GetWindow(this)).Drawer.Open(item.Actor, false);
                return;
            }
            if (item.Post == 0) { ShowInteractions(); return; }
            _fromInteraction = _pane == PanInteractions;
            await OpenPostAsync(item.Post);
            if (_postId != item.Post || _post == null || item.Comment == 0) return;
            var (error, floor, floors, replies) = await FriendService.LocateAsync(item.Post, item.Comment);
            if (_postId != item.Post || _pane != PanPost || _post == null) return;
            if (error != null) { ShowNote(Problem(error), true); return; }
            Merge(_comments, floors);
            if (replies != null)
            {
                var thread = RepliesOn(floor);
                Merge(thread.Comments, replies);
                thread.Open = true;
            }
            ShowComments(false);
            await Dispatcher.Yield(DispatcherPriority.Loaded);
            if (_postId != item.Post || !_commentRows.TryGetValue(item.Comment, out var row)) return;
            if (reply && CanComment)
            {
                SetReply((replies ?? floors).First(c => c.Id == item.Comment));
                TxtComment.Focus();
            }
            ListMotion.ScrollTo(ScrollPost, start => TopOf(row) - 12);
            if (!_floors.TryGetValue(floor, out var view)) return;
            if (item.Comment == floor) ListMotion.Highlight(view.Own);
            else if (view.Rows.TryGetValue(item.Comment, out var nested)) ListMotion.Highlight(nested.Holder);
        }
    }
}
