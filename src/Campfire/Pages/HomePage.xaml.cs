using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>
    /// "Home" tab, built around multiplayer: start, join or find a room right here, see the room once it is open,
    /// and a short guide for playing together.
    /// </summary>
    public partial class HomePage : UserControl
    {
        /// <summary>How much of its place the lobby tile takes in the row of small tiles, from 0 to 1.</summary>
        private static readonly DependencyProperty LobbyShareProperty = DependencyProperty.Register("LobbyShare", typeof(double), typeof(HomePage),
            new PropertyMetadata(0.0, (sender, e) => ((HomePage)sender).PlaceLobby((double)e.NewValue)));

        private const string AndroidCardKey = "androidCard";
        private const string AndroidDownloadUrl = "https://mccampfire.top/download";

        private bool _inRoom;
        private RoomCode _quickJoinCode;
        private Notice _notice;

        public HomePage()
        {
            InitializeComponent();
            Text.LanguageChanged += (sender, e) => RenderQuickJoin();
            if (!Link.Lobby.LobbyClient.IsAvailable || AppSettings.Get(AndroidCardKey) == "closed")
                CardAndroid.Visibility = Visibility.Collapsed;
            // Without the service the lobby tile is hidden and the other two share the row.
            if (!Link.Lobby.LobbyClient.IsAvailable)
            {
                TileLobby.Visibility = Visibility.Collapsed;
                PanStart.ColumnDefinitions[3].Width = new GridLength(0);
                PanStart.ColumnDefinitions[4].Width = new GridLength(0);
            }
        }

        /// <summary>Raised when the user wants to browse the public lobby.</summary>
        public event EventHandler LobbyRequested;

        /// <summary>Raised when the multiplayer page should open as it is.</summary>
        public event EventHandler LinkRequested;

        /// <summary>Raised when the user wants to open a room.</summary>
        public event EventHandler CreateRequested;

        /// <summary>Raised when the user wants to enter an invite code.</summary>
        public event EventHandler JoinRequested;

        /// <summary>Raised when the user wants the rooms used before.</summary>
        public event EventHandler RecentRequested;

        /// <summary>Raised when the user wants the multiplayer settings.</summary>
        public event EventHandler SettingsRequested;

        /// <summary>Raised when the user wants to join the code found on the clipboard.</summary>
        internal event EventHandler<RoomCode> QuickJoinRequested;

        /// <summary>
        /// Shows the room in place of the start tiles; a <c>null</c> title means there is no room and the tiles return.
        /// </summary>
        internal void SetRoom(string title, string detail, string brushKey)
        {
            bool active = title != null;
            if (active)
            {
                LinkMotion.SetText(LabRoomTitle, title, brushKey);
                LinkMotion.SetText(LabRoomDetail, detail);
                LinkMotion.SetFill(DotRoom, brushKey);
            }
            if (active == _inRoom)
                return;
            _inRoom = active;

            FrameworkElement from = active ? PanStart : (FrameworkElement)PanRoom, to = active ? PanRoom : (FrameworkElement)PanStart;
            bool play = LinkMotion.CanPlay(PanLink);
            double height = PanLink.ActualHeight, top = play ? TopOfMore() : 0;
            var old = play ? Ghost.Capture(from) : null;
            var place = new Rect(from.RenderSize);
            from.Visibility = Visibility.Collapsed;
            to.Visibility = Visibility.Visible;
            ShowLobbyTile(active && Link.Lobby.LobbyClient.IsAvailable, play);
            if (!play)
                return;

            // The old part fades out, the new one drops in, and the small tiles move along with the lower edge of the card.
            Ghost.Leave(PanLink, old, place, 150);
            Motion.Appear(to);
            PanMore.RenderTransform = null;
            Motion.Glide(PanLink, height);
            var shift = new TranslateTransform();
            PanMore.RenderTransform = shift;
            shift.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(top - TopOfMore(), 0, Time) { EasingFunction = Ease, FillBehavior = FillBehavior.Stop });
        }

        private static readonly Duration Time = new Duration(TimeSpan.FromMilliseconds(240));
        private static readonly IEasingFunction Ease = new CubicEase { EasingMode = EasingMode.EaseOut };

        private double TopOfMore() => PanMore.TransformToAncestor(PanLink).Transform(new Point()).Y;

        /// <summary>Opens or closes the place of the lobby in the row of small tiles; it is among them while a room is active.</summary>
        private void ShowLobbyTile(bool shown, bool animate)
        {
            double share = (double)GetValue(LobbyShareProperty), end = shown ? 1 : 0;
            BeginAnimation(LobbyShareProperty, null);
            SetValue(LobbyShareProperty, end);
            if (animate && share != end)
                BeginAnimation(LobbyShareProperty, new DoubleAnimation(share, end, Time) { EasingFunction = Ease, FillBehavior = FillBehavior.Stop });
        }

        private void PlaceLobby(double share)
        {
            PanMore.ColumnDefinitions[0].Width = new GridLength(share, GridUnitType.Star);
            PanMore.ColumnDefinitions[1].Width = new GridLength(10 * share);
            TileLobbySmall.Visibility = share > 0 ? Visibility.Visible : Visibility.Collapsed;
            TileLobbySmall.Opacity = share;
        }

        /// <summary>Offers to join <paramref name="code"/>; <c>null</c> hides the offer.</summary>
        internal void SetQuickJoin(RoomCode code)
        {
            _quickJoinCode = code;
            RenderQuickJoin();
        }

        private void RenderQuickJoin()
        {
            if (_quickJoinCode != null)
                LinkMotion.SetText(LabQuickJoin, Text.Format("Home.QuickJoin", _quickJoinCode.Code));
            LinkMotion.SetOpen(HintQuickJoin, _quickJoinCode != null);
        }

        /// <summary>Shows a notice above the guide; <c>null</c> hides it.</summary>
        internal void ShowNotice(Notice notice)
        {
            _notice = notice;
            if (notice != null)
                LinkMotion.Resize(HintNotice, () => LinkMotion.Exchange(HintNotice, () => FillNotice(notice)));
            LinkMotion.SetOpen(HintNotice, notice != null);
        }

        private void FillNotice(Notice notice)
        {
            HintNotice.Style = (Style)FindResource(notice.IsWarning ? "PclHintOrange" : "PclHint");
            LabNoticeTitle.Text = notice.Title;
            LabNoticeBody.Text = notice.Body;
            SetColor(LabNoticeTitle, notice.TitleColor);
            SetColor(LabNoticeBody, notice.BodyColor);
            LabNoticeBody.Visibility = string.IsNullOrEmpty(notice.Body) ? Visibility.Collapsed : Visibility.Visible;
            BtnNoticeAction.Content = notice.ButtonText;
            BtnNoticeAction.Visibility = notice.HasButton ? Visibility.Visible : Visibility.Collapsed;
        }

        /// <summary>The author's color, or the hint's own color when none was chosen.</summary>
        private static void SetColor(TextBlock text, Color? color)
        {
            if (color.HasValue)
                text.Foreground = new SolidColorBrush(color.Value);
            else
                text.ClearValue(TextBlock.ForegroundProperty);
        }

        private void BtnNoticeAction_Click(object sender, RoutedEventArgs e)
        {
            if (_notice != null)
                OnlineFlow.Current?.RunButton(_notice);
        }

        private void BtnNoticeClose_Click(object sender, RoutedEventArgs e)
        {
            var notice = _notice;
            ShowNotice(null);
            if (notice != null)
                OnlineFlow.Current?.BannerClosed(notice);
        }

        private void BtnAndroidOpen_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                Browser.Open(AndroidDownloadUrl);
            }
            catch (Exception ex) when (ex is System.ComponentModel.Win32Exception || ex is InvalidOperationException)
            {
                _ = Dialogs.Of(this).ErrorAsync(Text.Get("Dialog.BrowserFailedTitle"), Text.Format("Dialog.BrowserFailed", AndroidDownloadUrl, ex.Message));
            }
        }

        private void BtnAndroidDismiss_Click(object sender, RoutedEventArgs e)
        {
            AppSettings.Set(AndroidCardKey, "closed");
            LinkMotion.SetOpen(CardAndroid, false);
        }

        private void TileCreate_Click(object sender, RoutedEventArgs e)
        {
            CreateRequested?.Invoke(this, EventArgs.Empty);
        }

        private void TileJoin_Click(object sender, RoutedEventArgs e)
        {
            JoinRequested?.Invoke(this, EventArgs.Empty);
        }

        private void BtnViewRoom_Click(object sender, RoutedEventArgs e)
        {
            LinkRequested?.Invoke(this, EventArgs.Empty);
        }

        private void TileLobby_Click(object sender, RoutedEventArgs e)
        {
            LobbyRequested?.Invoke(this, EventArgs.Empty);
        }

        private void TileRecent_Click(object sender, RoutedEventArgs e)
        {
            RecentRequested?.Invoke(this, EventArgs.Empty);
        }

        private void BtnSettings_Click(object sender, RoutedEventArgs e)
        {
            SettingsRequested?.Invoke(this, EventArgs.Empty);
        }
        private void BtnQuickJoin_Click(object sender, RoutedEventArgs e)
        {
            var code = _quickJoinCode;
            SetQuickJoin(null);
            if (code != null)
                QuickJoinRequested?.Invoke(this, code);
        }
    }
}
