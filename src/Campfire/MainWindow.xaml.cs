using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Link.Runtime;
using Campfire.Localization;
using Campfire.Online;
using Campfire.Pages;

namespace Campfire
{
    public partial class MainWindow : Window, IDialogHost
    {
        /// <summary>Codes this Campfire created or already offered; they are never offered for quick join.</summary>
        private readonly HashSet<string> _knownCodes = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        private FrameworkElement _shownPage;
        private FrameworkElement _tabPage;
        private int _unread;
        private string _requestedSettingsSection;
        private readonly Stack<(FrameworkElement Page, string TitleKey)> _subPages = new Stack<(FrameworkElement Page, string TitleKey)>();
        private TaskCompletionSource<DialogChoice> _dialog;
        private DialogRequest _dialogRequest;
        private Action _dialogLinkAction;
        private bool _dialogLinkCloses;
        private TrayIcon _tray;
        private TrayMenu _trayMenu;
        private bool _closeConfirmed;
        private bool _closeAnimated;
        private bool _exitRequested;
        private bool _trayNoticeShown;
        private string _restartPath;
        private bool _alreadyRunningShown;

        public MainWindow()
        {
            // The theme colors live in the window resources.
            Themes.ThemeManager.Initialize(Resources);
            InitializeComponent();
            _rewardTimer.Tick += (sender, e) =>
            {
                _rewardTimer.Stop();
                Motion.PopIn(Reward, false);
            };
            FriendService.PointsChanged += ShowReward;
            Closed += (sender, e) => FriendService.PointsChanged -= ShowReward;
            LoadWindowFrame();
            _shownPage = PageHome;
            _tabPage = PageHome;
            PageHome.QuickJoinRequested += PageHome_QuickJoinRequested;
            PageMaps.MapRequested += PageMaps_MapRequested;
            PageMap.ImportRequested += PageMap_ImportRequested;
            PagePreferences.LinkSettingsPage.IsRoomActive = () => PageLink.IsRoomActive;
            PagePreferences.LinkSettingsPage.SettingsChanged += PageSettings_SettingsChanged;
            PagePreferences.LinkSettingsPage.DiagnosticsRequested += Page_DiagnosticsRequested;
            PagePreferences.LinkSettingsPage.ApplyAllowlistOnly = on => PageLink.Session.SetAllowlistOnly(on);
            PagePreferences.LinkSettingsPage.RoomPresetsRequested += (sender, e) =>
            {
                OpenSubPage(PageRoomSettings, "Page.RoomSettings");
                PageRoomSettings.Show(PageLink.Session);
            };
            PagePreferences.LinkSettingsPage.NodeSubmitRequested += (sender, e) => OpenSubPage(PageNodeSubmit, "Page.NodeSubmit");
            PageNodeSubmit.Submitted += (sender, e) =>
            {
                if (_subPages.Count > 0 && _subPages.Peek().Page == PageNodeSubmit)
                    CloseSubPage();
            };
            PageRecent.IsCurrentRoom = code => PageLink.IsCurrentRoom(code);
            PageRecent.ConfirmSwitch = PageLink.ConfirmSwitchAsync;
            PageRecent.CurrentRoomRequested += (sender, e) => OpenLinkPage();
            PageRecent.JoinRequested += async (sender, code) =>
            {
                if (await PageLink.JoinAsync(code, null, true))
                    OpenLinkPage();
            };
            PageRecent.HostRequested += async (sender, record) =>
            {
                if (await PageLink.CreateAsync(record.Edition, RoomCode.Find(record.Code), true))
                    OpenLinkPage();
            };
            PageLobby.RoomRequested += PageLobby_RoomRequested;
            PageLobby.CreateRequested += PageHome_CreateRequested;
            PageLobbyRoom.IsCurrentRoom = id => PageLink.IsCurrentRoom(null, id);
            PageLobbyRoom.ConfirmSwitch = PageLink.ConfirmSwitchAsync;
            PageLobbyRoom.CurrentRoomRequested += (sender, e) => OpenLinkPage();
            PageLobbyRoom.JoinRequested += PageLobby_JoinRequested;
            PageLobbyRoom.RoomGone += (sender, e) => PageLobby.Invalidate();
            PageLobbyRoom.HostHidden += (sender, e) =>
            {
                PageLobby.UpdateHiddenHosts();
                CloseSubPage();
            };
            PageFriends.SignInRequested += (sender, e) => OpenNamedPage("settings");
            PageFriends.IsCurrentRoom = code => PageLink.IsCurrentRoom(code);
            PageFriends.ConfirmSwitch = PageLink.ConfirmSwitchAsync;
            PageFriends.HostedRoom = () => PageLink.Stage == LinkStage.Ready && PageLink.Role == LinkRole.Host && PageLink.Code != null
                ? (LinkSettings.RoomName, PageLink.Code) : ((string, RoomCode)?)null;
            PageFriends.CurrentRoomRequested += (sender, e) => OpenLinkPage();
            PageFriends.JoinRequested += async (sender, code) =>
            {
                if (await PageLink.JoinAsync(code, null, true))
                    OpenLinkPage();
            };
            PageForum.SignInRequested += (sender, e) => OpenNamedPage("settings");
            PageForum.GroupRequested += (sender, group) =>
            {
                OpenNamedPage("friends");
                PageFriends.Open(group);
            };
            PagePreferences.PageAccount.ForumRequested += async (sender, board) =>
            {
                if (!await PageForum.ConfirmDiscardAsync()) return;
                while (_subPages.Count > 0)
                    CloseSubPage();
                PageForum.Open(board);
                TabForum.IsChecked = true;
            };
            TabFriends.Visibility = TabForum.Visibility = FriendService.IsAvailable ? Visibility.Visible : Visibility.Collapsed;
            FriendService.Changed += ShowUnread;
            FriendService.Noticed += ShowFriendNotice;
            FriendService.InteractionReceived += item =>
            {
                if (_tray == null || !TrayIcon.ShowIcon || IsActive && PageForum.IsViewing(item.Post)) return;
                string owner = FriendService.Me?.Id;
                _tray.ShowNotice(item.Title, item.Summary ?? Text.Get("Interactions.Title"), async () =>
                {
                    if (Tour.IsActive || owner != FriendService.Me?.Id || !await PageForum.ConfirmDiscardAsync()) return;
                    while (_subPages.Count > 0) CloseSubPage();
                    TabForum.IsChecked = true;
                    await PageForum.OpenInteractionAsync(item, false);
                });
            };
            PageLink.LauncherDirectories = LauncherDirectories;
            PageMods.CheckChanged += (sender, check) => PageLink.SetModCheck(check);
            PageLink.BackupRequested += (sender, e) =>
            {
                OpenSubPage(PageBackup, "Page.Backup");
                PageBackup.Show(PageLink.Session);
            };
            PageLink.RoomSettingsRequested += (sender, e) =>
            {
                OpenSubPage(PageRoomSettings, "Page.RoomSettings");
                PageRoomSettings.Show(PageLink.Session);
            };

            ((FrameworkElement)PanTabs.Parent).SizeChanged += (sender, e) => FitTabs();
            Text.LanguageChanged += OnLanguageChanged;
            Closed += (sender, e) => Text.LanguageChanged -= OnLanguageChanged;
            SingleInstance.Listen(() => Dispatcher.BeginInvoke(new Action(ShowAlreadyRunning)));
            Loaded += async (sender, e) =>
            {
                PlayWindowEntrance();
                UpdateTray();
                WarmUpPages();
                StartOnline();
                FriendService.Start();
                StartRelayLamp();
                OfferTour();
                if (DataLocation.Unavailable != null)
                    _ = this.ErrorAsync(Text.Get("Storage.Unavailable.Title"), Text.Format("Storage.Unavailable", DataLocation.Unavailable));
                await LoadInitialLauncherAsync();
            };
        }

        // ======================== Tour ========================

        private const string TourPendingKey = "tour.pending";

        private readonly TaskCompletionSource<bool> _tourOffered = new TaskCompletionSource<bool>();
        private TaskCompletionSource<bool> _tourRun;

        /// <summary>Completes when no tour is running or about to start.</summary>
        private async Task WhenTourDoneAsync()
        {
            await _tourOffered.Task;
            while (_tourRun != null)
                await _tourRun.Task;
        }

        /// <summary>
        /// The first time Campfire runs, walks the user through it once the window has settled. The tour stays pending
        /// until it is finished or skipped.
        /// </summary>
        private async void OfferTour()
        {
            if (AppSettings.IsFirstRun && AppSettings.Get(TourPendingKey) == null)
                AppSettings.Set(TourPendingKey, "1");
            if (AppSettings.Get(TourPendingKey) != "1" || Environment.GetCommandLineArgs().Skip(1).Any(File.Exists))
            {
                _tourOffered.TrySetResult(true);
                return;
            }

            await Task.Delay(1500);
            while (_dialog != null)
                await _dialog.Task;
            if (IsVisible && WindowState != WindowState.Minimized)
                StartTour();
            _tourOffered.TrySetResult(true);
        }

        /// <summary>Starts the guided tour from the Home tab.</summary>
        public void StartTour()
        {
            if (Tour.IsActive)
                return;
            while (_subPages.Count > 0)
                CloseSubPage();

            void ShowTab(RadioButton tab)
            {
                if (tab.IsChecked != true)
                    tab.IsChecked = true;
            }

            var steps = new List<TourStep>
            {
                new TourStep { TitleKey = "Tour.1.Title", BodyKey = "Tour.1.Body", Target = () => LogoTitle, Padding = 7, Round = true, Enter = () => ShowTab(TabHome) },
                new TourStep { TitleKey = "Tour.2.Title", BodyKey = "Tour.2.Body", Target = () => PageHome.PanLink, Padding = 8, Enter = () => ShowTab(TabHome) },
                new TourStep { TitleKey = "Tour.3.Title", BodyKey = "Tour.3.Body", Target = () => PageHome.CardGuide, Padding = 6, Enter = () => ShowTab(TabHome) },
                new TourStep { TitleKey = "Tour.Friends.Title", BodyKey = "Tour.Friends.Body", Target = () => TabFriends, Padding = 5, Round = true, Enter = () => ShowTab(TabFriends) },
                new TourStep { TitleKey = "Tour.Forum.Title", BodyKey = "Tour.Forum.Body", Target = () => TabForum, Padding = 5, Round = true, Enter = () => ShowTab(TabForum) },
                new TourStep { TitleKey = "Tour.4.Title", BodyKey = "Tour.4.Body", Target = () => TabTools, Padding = 5, Round = true, Enter = () => ShowTab(TabTools) },
                new TourStep { TitleKey = "Tour.5.Title", BodyKey = "Tour.5.Body", Target = () => TabSettings, Padding = 5, Round = true, Enter = () => ShowTab(TabSettings) },
                new TourStep { TitleKey = "Tour.6.Title", BodyKey = "Tour.6.Body", Target = () => PageHome.TileCreate, Padding = 6, Enter = () => ShowTab(TabHome) },
            };
            if (!FriendService.IsAvailable)
                steps.RemoveAll(step => step.TitleKey == "Tour.Friends.Title" || step.TitleKey == "Tour.Forum.Title");
            ShowTab(TabHome);
            var run = new TaskCompletionSource<bool>();
            _tourRun = run;
            Tour.Start(steps, () =>
            {
                AppSettings.Set(TourPendingKey, null);
                _tourRun = null;
                run.TrySetResult(true);
            });
        }

        // ======================== Navigation ========================

        private async Task LoadInitialLauncherAsync()
        {
            // A launcher passed on the command line (or dropped onto Campfire.exe) opens the repair page.
            string fromArguments = Environment.GetCommandLineArgs().Skip(1).FirstOrDefault(File.Exists);
            if (fromArguments != null)
            {
                TabTools.IsChecked = true;
                OpenSubPage(PageRepair, "Page.Repair");
            }
            await PageRepair.LoadInitialLauncherAsync(fromArguments);
        }

        private int TabOrder(FrameworkElement page)
        {
            return page == PageFriends ? 1 : page == PageForum ? 2 : page == PageTools ? 3 : page == PagePreferences ? 4 : 0;
        }

        private void Tab_Checked(object sender, RoutedEventArgs e)
        {
            if (PageHome == null)
                return;
            FrameworkElement target = sender == TabFriends ? PageFriends : sender == TabForum ? PageForum : sender == TabTools ? PageTools
                : sender == TabSettings ? PagePreferences : (FrameworkElement)PageHome;
            if (target == PagePreferences)
                PagePreferences.ShowSection(_requestedSettingsSection ?? "account");
            int direction = Math.Sign(TabOrder(target) - TabOrder(_tabPage));
            _tabPage = target;
            ShowPage(_tabPage, direction == 0 ? 1 : direction);
        }

        /// <summary>Opens a feature page; the title bar shows a back button and the page name instead of the tabs.</summary>
        private void OpenSubPage(FrameworkElement page, string titleKey)
        {
            // Decided by the trail rather than by what is visible.
            bool fromTab = _subPages.Count == 0;
            // Opening a page that is already in the trail goes back to it instead of adding it again.
            while (_subPages.Count > 0 && _subPages.Any(p => p.Page == page))
                _subPages.Pop();
            _subPages.Push((page, titleKey));

            Motion.ChangeTitle(LabTitleSub, Text.Get(titleKey), 1);
            if (fromTab)
            {
                Motion.LeaveTitle(PanTitleMain, 1);
                Motion.LeaveTitle(PanTabs, 1);
                Motion.EnterTitle(PanTitleSub, 1);
            }
            ShowPage(page, 1);
        }

        /// <summary>Goes back one page: to the previous feature page, or to the tab.</summary>
        private void CloseSubPage()
        {
            if (_subPages.Count == 0)
                return;
            bool fromRoom = _subPages.Pop().Page == PageLink;
            if (fromRoom)
                PageLink.Dismiss();
            if (_subPages.Count > 0)
            {
                var previous = _subPages.Peek();
                Motion.ChangeTitle(LabTitleSub, Text.Get(previous.TitleKey), -1);
                ShowPage(previous.Page, -1, fromRoom);
                return;
            }

            Motion.LeaveTitle(PanTitleSub, -1);
            Motion.EnterTitle(PanTitleMain, -1);
            Motion.EnterTitle(PanTabs, -1);
            ShowPage(_tabPage, -1, fromRoom);
        }

        /// <param name="intoBubble">Whether the page being left shrinks into the room bubble when the bubble appears.</param>
        private void ShowPage(FrameworkElement page, int direction, bool intoBubble = false)
        {
            if (page == _shownPage)
                return;

            var leaving = _shownPage;
            var picture = intoBubble && Motion.Enabled && !Bubble.IsShown && WantsRoomBubble(page) ? RoomBubble.Capture(leaving) : null;
            Motion.LeavePage(leaving, direction, picture == null);
            _shownPage = page;
            Motion.EnterPage(page, direction);
            UpdateRoomBubble(picture);
            CheckClipboardForCode();
        }

        // ======================== Room bubble ========================

        /// <summary>Whether the room bubble belongs over <paramref name="page"/>: a room is active and neither the room nor Home is shown.</summary>
        private bool WantsRoomBubble(FrameworkElement page)
        {
            return PageLink.IsRoomActive && page != PageLink && page != PageHome && !_subPages.Any(p => p.Page == PageLink);
        }

        /// <summary>Shows, fills in or hides the room bubble; <paramref name="from"/> is a picture of the room page that shrinks into it.</summary>
        private void UpdateRoomBubble(ImageSource from = null)
        {
            if (Bubble == null || _shownPage == null)
                return;
            bool wanted = WantsRoomBubble(_shownPage);
            if (wanted)
            {
                if (PageLink.Stage == LinkStage.Ready)
                {
                    string name = PageLink.Role == LinkRole.Host ? LinkSettings.RoomName : PageLink.Session.HostRoom?.Name;
                    var latency = PageLink.HostLatency;
                    string detail = PageLink.Role != LinkRole.Host && latency != null
                        ? Text.Format("Link.Game.ListStatusLatency", PageLink.PlayerCount, LinkSession.FormatLatency(latency.Value))
                        : Text.Format("Link.Game.ListStatus", PageLink.PlayerCount);
                    Bubble.SetRoom(string.IsNullOrEmpty(name) ? Text.Get("Home.Status.Joined") : name, detail, "BrushGreen");
                }
                else
                {
                    Bubble.SetRoom(Text.Get("Home.Status.Working"), PageLink.ActiveStep.Title, "Brush3");
                }
            }
            Bubble.SetShown(wanted, from);
        }

        private void Bubble_Opened(object sender, EventArgs e)
        {
            if (PageLink.IsRoomActive)
                OpenLinkPage();
        }

        private void BtnBack_Click(object sender, RoutedEventArgs e)
        {
            CloseSubPage();
        }

        /// <summary>
        /// The multiplayer page is opened only with something to show; the questions asked before entering a room
        /// appear over the page the user is on.
        /// </summary>
        private void OpenLinkPage()
        {
            OpenSubPage(PageLink, "Page.Link");
        }

        /// <summary>The room ended or the code entry was left: the window returns to where the page was opened from.</summary>
        private void PageLink_Left(object sender, EventArgs e)
        {
            if (!_subPages.Any(p => p.Page == PageLink))
                return;
            if (_subPages.Peek().Page == PageLink)
            {
                CloseSubPage();
                return;
            }

            // Another page sits on top, such as mod sync: going back from it skips the empty multiplayer page.
            var kept = _subPages.Where(p => p.Page != PageLink).Reverse().ToList();
            _subPages.Clear();
            foreach (var entry in kept)
                _subPages.Push(entry);
            PageLink.Dismiss();
        }

        private void PageHome_LinkRequested(object sender, EventArgs e)
        {
            if (PageLink.IsRoomActive)
                OpenLinkPage();
        }

        private void PageHome_CreateRequested(object sender, EventArgs e)
        {
            PageLink.ShowCreate();
            OpenLinkPage();
        }

        private void PageHome_JoinRequested(object sender, EventArgs e)
        {
            PageLink.ShowJoin();
            OpenLinkPage();
        }

        private async void PageHome_QuickJoinRequested(object sender, RoomCode code)
        {
            if (await PageLink.JoinAsync(code))
                OpenLinkPage();
        }

        private void Page_SettingsRequested(object sender, EventArgs e)
        {
            PagePreferences.ShowLinkSettings(false);
            OpenSubPage(PagePreferences, "Page.Settings");
        }

        /// <summary>The joined room's mod sync; going back returns to the room.</summary>
        private async void PageLink_ModsRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageMods, "Page.Mods");
            await PageMods.ShowAsync(PageLink.Session, LauncherDirectories());
        }

        /// <summary>Folders that may hold a launcher next to its game folder: Campfire's own and the repaired launcher's.</summary>
        private IEnumerable<string> LauncherDirectories()
        {
            string launcher = PageRepair.LauncherPath;
            return new[] { AppDomain.CurrentDomain.BaseDirectory, string.IsNullOrEmpty(launcher) ? null : Path.GetDirectoryName(launcher) };
        }

        private void OpenSettingsTab(string section)
        {
            if (TabSettings.IsChecked == true)
            {
                PagePreferences.ShowSection(section);
                return;
            }
            _requestedSettingsSection = section;
            try { TabSettings.IsChecked = true; }
            finally { _requestedSettingsSection = null; }
        }

        /// <summary>Opens a page by the name a notice button uses; see <see cref="Online.Notices.Pages"/>.</summary>
        private readonly DispatcherTimer _rewardTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(2) };

        private void ShowReward(int earned, int upgrade)
        {
            if (earned <= 0) return;
            RewardText.Text = Text.Format("Community.Earned", earned) + (upgrade > 0 ? "   " + Text.Format("Community.Upgrade", upgrade) : "");
            Motion.PopIn(Reward, true);
            _rewardTimer.Stop();
            _rewardTimer.Start();
        }

        internal void OpenConversation(string id)
        {
            if (ProfileLayer.IsVisible) ((ForumPage)ProfileLayer.Child).DismissDetails();
            OpenNamedPage("friends");
            PageFriends.Open(id);
        }

        private IInputElement _beforeDetail;

        internal void OpenCommunityPost(long id)
        {
            if (!(ProfileLayer.Child is ForumPage page))
            {
                page = new ForumPage();
                ProfileLayer.Child = page;
                page.GroupRequested += (sender, group) => OpenConversation(group);
                page.SetDetailMode(() =>
                {
                    ProfileLayer.Visibility = Visibility.Collapsed;
                    PageForum.InvalidateFeed();
                    if (_beforeDetail != null) Keyboard.Focus(_beforeDetail);
                    _beforeDetail = null;
                });
            }
            if (!ProfileLayer.IsVisible) _beforeDetail = Keyboard.FocusedElement;
            page.OpenDetail(id);
            ProfileLayer.Visibility = Visibility.Visible;
            page.MoveFocus(new TraversalRequest(FocusNavigationDirection.First));
        }

        private void OpenNamedPage(string name)
        {
            if (Tour.IsActive)
                return;
            while (_subPages.Count > 0)
                CloseSubPage();

            switch (name)
            {
                case "home":
                    TabHome.IsChecked = true;
                    break;
                case "maps":
                    TabTools.IsChecked = true;
                    OpenSubPage(PageMaps, "Page.Maps");
                    break;
                case "friends":
                    (FriendService.IsAvailable ? TabFriends : TabHome).IsChecked = true;
                    break;
                case "tools":
                    TabTools.IsChecked = true;
                    break;
                case "settings":
                    OpenSettingsTab("account");
                    break;
                case "linksettings":
                case "support":
                case "feedback":
                case "about":
                case "licenses":
                    OpenSettingsTab(name == "linksettings" ? "link" : name);
                    break;
                case "lobby":
                    TabHome.IsChecked = true;
                    OpenSubPage(PageLobby, "Page.Lobby");
                    break;
                case "recent":
                    TabHome.IsChecked = true;
                    OpenSubPage(PageRecent, "Page.Recent");
                    break;
            }
        }

        private void Page_RecentRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageRecent, "Page.Recent");
        }

        private void Page_DiagnosticsRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageDiagnostics, "Page.Diagnostics");
        }

        private void Page_LobbyRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageLobby, "Page.Lobby");
        }

        private void PageLobby_RoomRequested(object sender, Link.Lobby.LobbyRoom room)
        {
            OpenSubPage(PageLobbyRoom, "Page.LobbyRoom");
            PageLobbyRoom.Show(room);
        }

        /// <summary>A room was picked in the lobby: the multiplayer page joins it, ending the active room, and going back returns to the room.</summary>
        private async void PageLobby_JoinRequested(object sender, Pages.LobbyJoinEventArgs e)
        {
            if (await PageLink.JoinAsync(e.Code, e.RoomId, true))
                OpenLinkPage();
        }

        private void PageSettings_SettingsChanged(object sender, EventArgs e)
        {
            PageLink.ReloadSettings();
            if (!LinkSettings.DetectClipboard)
                PageHome.SetQuickJoin(null);
        }

        private void PageTools_RepairRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageRepair, "Page.Repair");
        }

        private async void PageTools_JreRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageJre, "Page.Jre");
            await PageJre.LoadInitialLauncherAsync(PageRepair.LauncherPath);
        }

        private async void PageTools_ModCheckRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageModCheck, "Page.ModCheck");
            await PageModCheck.ShowAsync(LauncherDirectories());
        }

        private async void PageTools_CrashRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageCrash, "Page.Crash");
            await PageCrash.ShowAsync(LauncherDirectories());
        }

        private async void Page_WorldRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageWorld, "Page.World");
            await PageWorld.RefreshVersionsAsync(PageRepair.LauncherPath);
        }

        /// <summary>The imported world belongs to the Java game; its room is created without asking for the edition.</summary>
        private async void PageWorld_CreateRoomRequested(object sender, EventArgs e)
        {
            if (await PageLink.CreateAsync(GameEdition.Java))
                OpenLinkPage();
        }

        private void PageTools_MapsRequested(object sender, EventArgs e)
        {
            OpenSubPage(PageMaps, "Page.Maps");
        }

        private async void PageMaps_MapRequested(object sender, Worlds.MapSummary map)
        {
            OpenSubPage(PageMap, "Page.Map");
            await PageMap.ShowAsync(map, PageMaps.InstalledVersions);
        }

        /// <summary>A map was downloaded: the import page takes over, and going back returns to the map.</summary>
        private async void PageMap_ImportRequested(object sender, string path)
        {
            if (PageWorld.IsBusy)
                return;
            OpenSubPage(PageWorld, "Page.World");
            var versions = PageWorld.RefreshVersionsAsync(PageRepair.LauncherPath);
            await PageWorld.SelectAsync(path);
            await versions;
        }

        /// <summary>Maps arrive as archives or folders; anything else is taken for a launcher.</summary>
        private static bool IsMap(string path)
        {
            if (Directory.Exists(path))
                return true;
            string extension = Path.GetExtension(path);
            return extension.Equals(".zip", StringComparison.OrdinalIgnoreCase)
                   || extension.Equals(".mcworld", StringComparison.OrdinalIgnoreCase)
                   || Path.GetFileName(path).Equals("level.dat", StringComparison.OrdinalIgnoreCase);
        }

        private void Window_DragOver(object sender, DragEventArgs e)
        {
            e.Effects = !PageRepair.IsBusy && !PageWorld.IsBusy && e.Data.GetDataPresent(DataFormats.FileDrop) ? DragDropEffects.Copy : DragDropEffects.None;
            e.Handled = true;
        }

        private async void Window_Drop(object sender, DragEventArgs e)
        {
            if (PageRepair.IsBusy || PageWorld.IsBusy || !(e.Data.GetData(DataFormats.FileDrop) is string[] files))
                return;

            string map = files.FirstOrDefault(f => (File.Exists(f) || Directory.Exists(f)) && IsMap(f));
            if (map != null)
            {
                if (_subPages.Count == 0)
                    TabTools.IsChecked = true;
                OpenSubPage(PageWorld, "Page.World");
                var versions = PageWorld.RefreshVersionsAsync(PageRepair.LauncherPath);
                await PageWorld.SelectAsync(map);
                await versions;
                return;
            }

            string path = files.FirstOrDefault(File.Exists);
            if (path == null)
                return;

            if (_subPages.Count == 0)
                TabTools.IsChecked = true;
            OpenSubPage(PageRepair, "Page.Repair");
            await PageRepair.SelectLauncherAsync(path);
        }

        // ======================== Status ========================

        private void PageLink_StatusChanged(object sender, EventArgs e)
        {
            if (PageLink.Role == LinkRole.Host && PageLink.Code != null)
                _knownCodes.Add(PageLink.Code.Code);

            switch (PageLink.Stage)
            {
                case LinkStage.Working:
                    string detail = PageLink.Role != LinkRole.Host ? "Home.WorkingGuest"
                        : PageLink.Edition == GameEdition.Bedrock ? "Home.WorkingHostBedrock"
                        : PageLink.AutoLan == AutoLanState.NoGame || PageLink.AutoLan == AutoLanState.Waiting ? "Home.WorkingHostAuto"
                        : "Home.WorkingHost";
                    PageHome.SetRoom(RoomStatus(), Text.Get(detail), "Brush3");
                    break;
                case LinkStage.Ready when PageLink.Role == LinkRole.Host:
                    PageHome.SetRoom(RoomStatus(), Text.Format("Home.RoomCode", PageLink.Code?.Code), "BrushGreen");
                    break;
                case LinkStage.Ready:
                    PageHome.SetRoom(RoomStatus(), Text.Get(PageLink.Edition == GameEdition.Bedrock ? "Home.JoinedDetailBedrock" : "Home.JoinedDetail"), "BrushGreen");
                    break;
                default:
                    PageHome.SetRoom(null, null, null);
                    break;
            }
            if (PageLink.IsRoomActive)
                PageHome.SetQuickJoin(null);
            UpdateRoomBubble();
            UpdateTray();
            AnnounceRoomChanges();
            ReportRoomToFriends();
        }

        // ======================== Friends ========================

        /// <summary>Shows the unread count on the friends tab.</summary>
        private void ShowUnread()
        {
            Motion.PopIn(ForumDot, FriendService.InteractionCount > 0);
            int unread = FriendService.Unread;
            if (unread == _unread)
                return;
            int before = _unread;
            _unread = unread;
            // A badge that leaves keeps its number while it shrinks.
            if (unread > 0 && before > 0)
                Motion.Exchange(BadgeFriends, () => BadgeFriends.Content = Pages.FriendsPage.Badge(unread));
            else if (unread > 0)
                BadgeFriends.Content = Pages.FriendsPage.Badge(unread);
            Motion.PopIn(BadgeFriends, unread > 0);
            if (before > 0 && unread > before)
                Motion.Pop(BadgeFriends, 0.8);
        }

        /// <summary>Tells the friend service which room the user is in.</summary>
        private void ReportRoomToFriends()
        {
            PageFriends.RoomChanged();
            if (PageLink.Stage != LinkStage.Ready)
                FriendService.SetRoom("", null);
            else if (PageLink.Role == LinkRole.Host)
                FriendService.SetRoom("host", LinkSettings.RoomName);
            else
                FriendService.SetRoom("guest", PageLink.Session.HostRoom?.Name);
        }

        /// <summary>Shows a message or friend request in the notification area; clicking it opens the chat.</summary>
        private void ShowFriendNotice(FriendNotice notice)
        {
            if (_tray == null || !TrayIcon.ShowIcon)
                return;
            _tray.ShowNotice(notice.Title, notice.Text, () =>
            {
                if (Tour.IsActive)
                    return;
                OpenNamedPage("friends");
                PageFriends.Open(notice.Peer);
            });
        }

        // ======================== Room notices ========================

        private string _announcedRoom;
        private LinkStage _announcedStage;
        private Dictionary<string, string> _announcedPlayers = new Dictionary<string, string>();

        /// <summary>
        /// Tells the user in the notification area when other players join or leave, and when the room ends on its own,
        /// while the window is hidden, minimized or behind other windows.
        /// </summary>
        private void AnnounceRoomChanges()
        {
            var stage = PageLink.Stage;
            var previousStage = _announcedStage;
            _announcedStage = stage;

            if (stage == LinkStage.Failed && previousStage == LinkStage.Ready)
            {
                _announcedRoom = null;
                if (ShouldAnnounce())
                    _tray.ShowNotice(Text.Get(PageLink.Role == LinkRole.Host ? "Tray.RoomClosedTitle" : "Tray.RoomLeftTitle"),
                        PageLink.Session.Error?.LocalizedMessage ?? Text.Get("Tray.RoomEnded"));
                return;
            }
            if (stage != LinkStage.Ready || PageLink.Code == null)
            {
                if (stage != LinkStage.Working)
                    _announcedRoom = null;
                return;
            }

            // Everyone but this computer's own player.
            var others = new Dictionary<string, string>();
            foreach (var player in PageLink.Players)
            {
                bool self = PageLink.Role == LinkRole.Host ? player.Kind == Link.Room.PlayerKind.Host : player.Kind == Link.Room.PlayerKind.Local;
                if (!self && !others.ContainsKey(player.MachineId))
                    others[player.MachineId] = player.Name.Length > 0 ? player.Name : "?";
            }

            string room = PageLink.Code.Code;
            var before = _announcedPlayers;
            _announcedPlayers = others;
            if (_announcedRoom != room)
            {
                _announcedRoom = room;
                return;
            }

            var joined = others.Where(p => !before.ContainsKey(p.Key)).Select(p => p.Value).ToList();
            var left = before.Where(p => !others.ContainsKey(p.Key)).Select(p => p.Value).ToList();
            if ((joined.Count == 0 && left.Count == 0) || !ShouldAnnounce())
                return;

            var lines = new List<string>();
            if (joined.Count > 0)
                lines.Add(joined.Count == 1 ? Text.Format("Tray.PlayerJoined", joined[0]) : Text.Format("Tray.PlayersJoined", joined[0], joined.Count));
            if (left.Count > 0)
                lines.Add(left.Count == 1 ? Text.Format("Tray.PlayerLeft", left[0]) : Text.Format("Tray.PlayersLeft", left[0], left.Count));
            _tray.ShowNotice(Text.Format("Tray.PlayersTitle", others.Count + 1), string.Join("\n", lines));
        }

        /// <summary>Whether a room notice is shown now: the setting is on, the icon is there and the window is not in front.</summary>
        private bool ShouldAnnounce()
        {
            return _tray != null && TrayIcon.ShowIcon && TrayIcon.RoomNotices
                   && (!IsVisible || !IsActive || WindowState == WindowState.Minimized);
        }

        /// <summary>One line about the room, or <c>null</c> when there is none.</summary>
        private string RoomStatus()
        {
            switch (PageLink.Stage)
            {
                case LinkStage.Working:
                    return Text.Get("Home.Status.Working");
                case LinkStage.Ready:
                    return PageLink.Role == LinkRole.Host
                        ? Text.Format("Home.Status.Hosting", PageLink.PlayerCount)
                        : Text.Get("Home.Status.Joined");
                default:
                    return null;
            }
        }

        private void PageRepair_StatusChanged(object sender, EventArgs e)
        {
            if (PageRepair.NeedsRepair)
                PageTools.SetRepairStatus(Text.Get("Tools.Status.NeedsRepair"), "BrushOrange");
            else if (PageRepair.IsRepaired)
                PageTools.SetRepairStatus(Text.Get("Tools.Status.Repaired"), "BrushGreen");
            else
                PageTools.SetRepairStatus(null, null);
            Motion.PopIn(DotTools, PageRepair.NeedsRepair);
        }

        private bool _tabIcons = true;

        /// <summary>Shows the icons of the tabs only where all tabs fit with them. The tabs glide when the icons come or go.</summary>
        private void FitTabs(bool animate = true)
        {
            var icons = PanTabs.Children.OfType<RadioButton>()
                .Select(tab => tab.Content as StackPanel ?? ((Grid)tab.Content).Children.OfType<StackPanel>().First()).ToList();
            void Show(bool shown)
            {
                foreach (var content in icons)
                {
                    content.Children[0].Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
                    ((TextBlock)content.Children[1]).Margin = new Thickness(shown ? 5 : 2, 0, 0, 0);
                }
            }
            Show(true);
            PanTabs.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
            bool fits = PanTabs.DesiredSize.Width <= ((Grid)PanTabs.Parent).ColumnDefinitions[1].ActualWidth;
            if (!animate || fits == _tabIcons)
            {
                Show(fits);
                PanTabs.InvalidateMeasure();
            }
            else
            {
                Show(!fits);
                foreach (var tab in PanTabs.Children.OfType<RadioButton>())
                    ListMotion.SetKey(tab, tab.Name);
                ListMotion.Change(PanTabs, () =>
                {
                    Show(fits);
                    PanTabs.InvalidateMeasure();
                }, false);
                if (fits)
                    Motion.Cascade(icons.Select(content => (FrameworkElement)content.Children[0]));
            }
            _tabIcons = fits;
        }

        private void OnLanguageChanged(object sender, EventArgs e)
        {
            Dispatcher.BeginInvoke(new Action(() => FitTabs(false)), System.Windows.Threading.DispatcherPriority.Loaded);
            UpdateFrame();
            if (_subPages.Count > 0)
                LabTitleSub.Text = Text.Get(_subPages.Peek().TitleKey);
            PageLink_StatusChanged(this, EventArgs.Empty);
            PageRepair_StatusChanged(this, EventArgs.Empty);
            UpdateRelayLamp();
        }

        private void Window_Activated(object sender, EventArgs e)
        {
            PageForum?.QueueRead();
            CheckClipboardForCode();
        }

        /// <summary>Offers a one-click join on the Home tab when the user has just copied an invite code.</summary>
        private void CheckClipboardForCode()
        {
            if (_shownPage != PageHome || PageLink.IsRoomActive || !LinkSettings.DetectClipboard)
                return;

            var code = RoomCode.Find(LinkPage.TryReadClipboard());
            if (code == null || !_knownCodes.Add(code.Code))
                return;
            PageHome.SetQuickJoin(code);
        }

        // ======================== Notification area ========================

        private void PagePreferences_TraySettingsChanged(object sender, EventArgs e)
        {
            UpdateTray();
        }

        private void UpdateTray()
        {
            if (_tray == null)
            {
                if (!TrayIcon.ShowIcon)
                    return;
                _tray = new TrayIcon();
                _tray.OpenRequested += (sender, e) => RestoreWindow();
                _tray.MenuRequested += (sender, e) => ShowTrayMenu();
            }

            _tray.Update(TrayIcon.ShowIcon || !IsVisible, RoomStatus(), PageLink.IsRoomActive);
        }

        private void ShowTrayMenu()
        {
            _trayMenu?.Close();
            _trayMenu = new TrayMenu(PageLink, Resources);
            _trayMenu.Closed += (sender, e) =>
            {
                if (sender == _trayMenu)
                    _trayMenu = null;
            };
            _trayMenu.OpenRequested += (sender, e) => RestoreWindow();
            _trayMenu.CreateRequested += (sender, e) =>
            {
                RestoreWindow();
                PageHome_CreateRequested(this, EventArgs.Empty);
            };
            _trayMenu.JoinRequested += (sender, e) =>
            {
                RestoreWindow();
                PageHome_JoinRequested(this, EventArgs.Empty);
            };
            _trayMenu.StopRequested += (sender, e) =>
            {
                // Closing an open room asks first, and the question is shown in the window.
                if (PageLink.Stage == LinkStage.Ready)
                    RestoreWindow();
                PageLink.RequestStop();
            };
            _trayMenu.ExitRequested += (sender, e) =>
            {
                _exitRequested = true;
                RestoreWindow();
                Close();
            };
            _trayMenu.ShowAtPointer();
        }

        private void RestoreWindow()
        {
            if (!IsVisible)
            {
                Show();
                PlayWindowEntrance();
            }
            if (WindowState == WindowState.Minimized)
                WindowState = _shownState;
            Activate();
            UpdateTray();
        }

        private void HideToTray()
        {
            PlayWindowExit(() =>
            {
                Hide();
                UpdateTray();
                if (!_trayNoticeShown)
                {
                    _trayNoticeShown = true;
                    _tray?.ShowNotice(Text.Get("Tray.StillRunningTitle"), Text.Get(PageLink.IsRoomActive
                        ? "Tray.StillRunningRoom" : "Tray.StillRunning"));
                }
            });
        }

        /// <summary>
        /// Draws every page once, almost invisibly, while Campfire is idle after starting.
        /// </summary>
        private async void WarmUpPages()
        {
            var pages = new FrameworkElement[] { PageMaps, PageTools, PagePreferences, PageLink, PageRecent, PageDiagnostics, PageLobby, PageLobbyRoom, PageFriends, PageForum, PageRepair, PageJre, PageWorld, PageMap, PageMods, PageBackup, PageRoomSettings, PageNodeSubmit, PageModCheck, PageCrash };
            foreach (var page in pages)
            {
                await Task.Delay(120);
                await Dispatcher.InvokeAsync(() => { }, System.Windows.Threading.DispatcherPriority.ApplicationIdle);
                if (page == _shownPage || page.Visibility == Visibility.Visible)
                    continue;

                page.IsHitTestVisible = false;
                page.Opacity = 0.01;
                page.Visibility = Visibility.Visible;
                await Task.Delay(60);
                if (page != _shownPage)
                {
                    page.Visibility = Visibility.Hidden;
                    page.Opacity = 1;
                    page.IsHitTestVisible = true;
                }
            }
        }

        // ======================== Window animation ========================

        private void PlayWindowEntrance()
        {
            var scale = (ScaleTransform)PanRoot.RenderTransform;
            if (!Motion.Enabled)
            {
                PanRoot.BeginAnimation(OpacityProperty, null);
                PanRoot.Opacity = 1;
                scale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, null);
                return;
            }
            var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
            PanRoot.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(200)) { EasingFunction = ease });
            var grow = new DoubleAnimation(0.95, 1, TimeSpan.FromMilliseconds(320))
            {
                EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.3 },
            };
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, grow);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, grow);
        }

        private void PlayWindowExit(Action done)
        {
            if (!Motion.Enabled)
            {
                done();
                return;
            }
            var ease = new CubicEase { EasingMode = EasingMode.EaseIn };
            var fade = new DoubleAnimation(0, TimeSpan.FromMilliseconds(140)) { EasingFunction = ease };
            fade.Completed += (sender, e) => done();
            var shrink = new DoubleAnimation(0.96, TimeSpan.FromMilliseconds(140)) { EasingFunction = ease };
            var scale = (ScaleTransform)PanRoot.RenderTransform;
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, shrink);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, shrink);
            PanRoot.BeginAnimation(OpacityProperty, fade);
        }

        // ======================== Dialog ========================

        private Task WhenVisibleAsync()
        {
            var shown = new TaskCompletionSource<bool>();
            DependencyPropertyChangedEventHandler handler = null;
            handler = (sender, e) =>
            {
                if (!IsVisible)
                    return;
                IsVisibleChanged -= handler;
                shown.TrySetResult(true);
            };
            IsVisibleChanged += handler;
            return shown.Task;
        }

        async Task<DialogChoice> IDialogHost.ShowDialogAsync(DialogRequest request)
        {
            // One dialog at a time: later requests wait for the current one to close. A window kept in the
            // notification area is not pulled back for a message; the message waits until the user opens it.
            while (_dialog != null || !IsVisible)
            {
                if (_dialog != null)
                    await _dialog.Task;
                else
                    await WhenVisibleAsync();
            }

            // The card of a dialog that is still leaving fades out in its place.
            bool leaving = Motion.Enabled && PanDialog.Visibility == Visibility.Visible;
            var card = Rect.Inflate(new Rect(CardDialog.RenderSize), 6, 6);
            var picture = leaving ? Ghost.Capture(CardDialog, card) : null;
            if (picture != null)
                card = CardDialog.TransformToAncestor(PanDialog).TransformBounds(card);

            _dialog = new TaskCompletionSource<DialogChoice>();
            _dialogRequest = request;
            _dialogLinkAction = request.LinkAction;
            _dialogLinkCloses = request.LinkCloses;

            LabDialogTitle.Text = request.Title;
            if (request.TitleColor.HasValue)
                LabDialogTitle.Foreground = new SolidColorBrush(request.TitleColor.Value);
            else
                LabDialogTitle.SetResourceReference(TextBlock.ForegroundProperty, request.IsError ? "BrushRed" : "Brush3");
            LabDialogMessage.Text = request.Message;
            bool isDocument = request.Documents != null;
            if (isDocument)
                ShowDocuments(request.Documents);
            CardDialog.Width = isDocument ? 560 : 420;
            ScrollDialogMessage.MaxHeight = isDocument ? 320 : 280;
            ScrollDialogMessage.Focusable = isDocument;
            if (request.MessageColor.HasValue)
                LabDialogMessage.Foreground = new SolidColorBrush(request.MessageColor.Value);
            else
                LabDialogMessage.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray1");
            ScrollDialogMessage.ScrollToTop();
            ChkDialogOption.Content = request.CheckText;
            ChkDialogOption.IsChecked = request.IsChecked;
            ChkDialogOption.Visibility = request.CheckText == null ? Visibility.Collapsed : Visibility.Visible;
            LabDialogDetail.Text = request.Detail;
            LabDialogDetail.Visibility = string.IsNullOrEmpty(request.Detail) ? Visibility.Collapsed : Visibility.Visible;
            BtnDialogConfirm.Content = request.PrimaryText;
            BtnDialogCancel.Content = request.SecondaryText;
            BtnDialogCancel.Visibility = request.SecondaryText == null ? Visibility.Collapsed : Visibility.Visible;
            BtnDialogLink.Content = request.LinkText;
            BtnDialogLink.Visibility = request.LinkText == null ? Visibility.Collapsed : Visibility.Visible;
            TxtDialogInput.Text = request.InitialInput ?? "";
            TxtDialogInput.AcceptsReturn = request.Multiline;
            TxtDialogInput.TextWrapping = request.Multiline ? TextWrapping.Wrap : TextWrapping.NoWrap;
            TxtDialogInput.Height = request.Multiline ? 154 : double.NaN;
            TxtDialogInput.VerticalScrollBarVisibility = request.Multiline ? ScrollBarVisibility.Auto : ScrollBarVisibility.Hidden;
            TxtDialogInput.Tag = request.InputHint;
            TxtDialogInput.MaxLength = request.InputMaxLength;
            TxtDialogInput.Visibility = request.InputHint == null ? Visibility.Collapsed : Visibility.Visible;
            CmbDialogOption.ItemsSource = request.Options;
            CmbDialogOption.SelectedIndex = request.Options == null || request.Options.Count == 0
                ? -1
                : Math.Max(0, Math.Min(request.SelectedOption, request.Options.Count - 1));
            CmbDialogOption.Visibility = request.Options == null ? Visibility.Collapsed : Visibility.Visible;

            if (WindowState == WindowState.Minimized)
                WindowState = _shownState;
            PanDialog.IsHitTestVisible = true;
            PanDialog.Visibility = Visibility.Visible;
            var (tilt, lift) = DialogTransforms();
            if (Motion.Enabled)
            {
                // The dialog rises from below with a slight tilt and settles with a small bounce.
                var begin = TimeSpan.FromMilliseconds(60);
                PanDialog.BeginAnimation(OpacityProperty, new DoubleAnimation(leaving ? PanDialog.Opacity : 0, 1, TimeSpan.FromMilliseconds(200)));
                Ghost.Leave(PanDialog, picture, card, 140);
                CardDialog.BeginAnimation(OpacityProperty, null);
                CardDialog.Opacity = 0;
                CardDialog.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(120)) { BeginTime = begin });
                lift.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(60, 0, TimeSpan.FromMilliseconds(380))
                {
                    BeginTime = begin,
                    EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.35 },
                });
                tilt.BeginAnimation(RotateTransform.AngleProperty, new DoubleAnimation(-6, 0, TimeSpan.FromMilliseconds(380))
                {
                    BeginTime = begin,
                    EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
                });
            }
            else
            {
                PanDialog.BeginAnimation(OpacityProperty, null);
                CardDialog.BeginAnimation(OpacityProperty, null);
                CardDialog.Opacity = 1;
                lift.BeginAnimation(TranslateTransform.YProperty, null);
                tilt.BeginAnimation(RotateTransform.AngleProperty, null);
            }
            if (request.InputHint != null)
                TxtDialogInput.Focus();
            else if (isDocument)
                ScrollDialogMessage.Focus();
            else
                (request.SecondaryText == null || request.FocusPrimary ? BtnDialogConfirm : BtnDialogCancel).Focus();
            return await _dialog.Task;
        }

        /// <summary>Fills the message with long texts, setting off their titles and headings.</summary>
        private void ShowDocuments(IReadOnlyList<(string Title, string Body)> documents)
        {
            var inlines = LabDialogMessage.Inlines;
            inlines.Clear();
            foreach (var (title, body) in documents)
            {
                if (inlines.Count > 0)
                    inlines.Add("\n\n\n");
                var titleRun = new Run(title) { FontSize = 15, FontWeight = FontWeights.Bold };
                titleRun.SetResourceReference(TextElement.ForegroundProperty, "Brush3");
                inlines.Add(titleRun);
                foreach (string section in body.Split(new[] { "\n\n" }, StringSplitOptions.RemoveEmptyEntries))
                {
                    int end = section.IndexOf('\n');
                    inlines.Add("\n\n");
                    inlines.Add(new Run(end < 0 ? section : section.Substring(0, end)) { FontWeight = FontWeights.Bold });
                    if (end >= 0)
                        inlines.Add(section.Substring(end));
                }
            }
        }

        private (RotateTransform Tilt, TranslateTransform Lift) DialogTransforms()
        {
            var group = (TransformGroup)CardDialog.RenderTransform;
            return ((RotateTransform)group.Children[0], (TranslateTransform)group.Children[1]);
        }

        private void BtnDialogConfirm_Click(object sender, RoutedEventArgs e)
        {
            CloseDialog(DialogChoice.Primary);
        }

        private void BtnDialogCancel_Click(object sender, RoutedEventArgs e)
        {
            CloseDialog(DialogChoice.Secondary);
        }

        private void BtnDialogLink_Click(object sender, RoutedEventArgs e)
        {
            if (_dialogLinkCloses)
                CloseDialog(DialogChoice.Link);
            else
                _dialogLinkAction?.Invoke();
        }

        private void TxtDialogInput_KeyDown(object sender, KeyEventArgs e)
        {
            if (e.Key == Key.Enter && _dialog != null && !TxtDialogInput.AcceptsReturn)
            {
                CloseDialog(DialogChoice.Primary);
                e.Handled = true;
            }
        }

        private void CloseDialog(DialogChoice result)
        {
            var dialog = _dialog;
            _dialog = null;
            if (_dialogRequest != null && _dialogRequest.InputHint != null)
                _dialogRequest.InputText = TxtDialogInput.Text;
            if (_dialogRequest != null && _dialogRequest.Options != null)
                _dialogRequest.SelectedOption = CmbDialogOption.SelectedIndex;
            if (_dialogRequest != null && _dialogRequest.CheckText != null)
                _dialogRequest.IsChecked = ChkDialogOption.IsChecked == true;
            _dialogRequest = null;
            _dialogLinkAction = null;
            PanDialog.IsHitTestVisible = false;

            if (Motion.Enabled)
            {
                // Leaving, it drops a little, tilts the other way and fades; the shade follows.
                var (tilt, lift) = DialogTransforms();
                var fadeOut = new CubicEase { EasingMode = EasingMode.EaseIn };
                lift.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(20, TimeSpan.FromMilliseconds(150)) { EasingFunction = fadeOut });
                tilt.BeginAnimation(RotateTransform.AngleProperty, new DoubleAnimation(6, TimeSpan.FromMilliseconds(150)) { EasingFunction = fadeOut });
                CardDialog.BeginAnimation(OpacityProperty, new DoubleAnimation(0, TimeSpan.FromMilliseconds(80))
                {
                    BeginTime = TimeSpan.FromMilliseconds(20),
                });
                var fade = new DoubleAnimation(0, TimeSpan.FromMilliseconds(200));
                fade.Completed += (sender, e) =>
                {
                    // A new dialog may have opened in the meantime.
                    if (_dialog == null)
                        PanDialog.Visibility = Visibility.Collapsed;
                };
                PanDialog.BeginAnimation(OpacityProperty, fade);
            }
            else
            {
                PanDialog.Visibility = Visibility.Collapsed;
            }
            dialog?.TrySetResult(result);
        }

        protected override void OnPreviewKeyDown(KeyEventArgs e)
        {
            if (e.Key == Key.Escape && _dialog == null && (Drawer.IsVisible || ProfileLayer.IsVisible))
            {
                if (Drawer.IsVisible) Drawer.Close();
                else ((ForumPage)ProfileLayer.Child).Back();
                e.Handled = true;
                return;
            }
            if (e.Key == Key.F11)
            {
                ToggleFullScreen();
                e.Handled = true;
                return;
            }
            if (_fullScreen && e.Key == Key.Escape && _dialog == null && !Tour.IsActive)
            {
                ToggleFullScreen();
                e.Handled = true;
                return;
            }
            if (PanDialog.Visibility == Visibility.Visible && _dialog != null && e.Key == Key.Escape)
            {
                if (_dialogRequest.CanDismiss)
                    CloseDialog(DialogChoice.Dismissed);
                e.Handled = true;
            }
            base.OnPreviewKeyDown(e);
        }

        /// <summary>Campfire was opened again: brings this one back and shows a notice.</summary>
        private async void ShowAlreadyRunning()
        {
            if (_exitRequested || _closeConfirmed)
                return;
            RestoreWindow();
            if (_alreadyRunningShown)
                return;
            _alreadyRunningShown = true;
            await this.AlertAsync(Text.Get("Instance.Title"), Text.Get("Instance.Message"));
            _alreadyRunningShown = false;
        }

        // ======================== Updates and notices ========================

        private void StartOnline()
        {
            new OnlineFlow(this, () => PageLink.IsRoomActive, PageHome.ShowNotice, ExitAndStart, WhenTourDoneAsync, OpenNamedPage).Start();
        }

        // ======================== Relay lamp ========================

        private static readonly TimeSpan RelayTestInterval = TimeSpan.FromMinutes(30);

        /// <summary>
        /// Loads the relay list and tests the servers shortly after start and then every half hour, once multiplayer
        /// was used.
        /// </summary>
        private async void StartRelayLamp()
        {
            PublicNodes.Changed += (sender, e) => Dispatcher.BeginInvoke(new Action(UpdateRelayLamp));
            UpdateRelayLamp();

            var timer = new DispatcherTimer { Interval = RelayTestInterval };
            timer.Tick += (sender, e) => TestRelaysQuietly();
            timer.Start();
            await Task.Delay(3000);
            TestRelaysQuietly();
        }

        private static async void TestRelaysQuietly()
        {
            // Downloading the component is left to the first room or an explicit test.
            if (PublicNodes.IsTesting || !EasyTierPackage.IsSupportedSystem || !await Task.Run(() => EasyTierPackage.IsInstalled()))
                return;
            await PublicNodes.RefreshListAsync();
            try
            {
                await PublicNodes.TestAsync();
            }
            catch (Exception)
            {
                // Already logged; the lamp keeps its last state.
            }
        }

        private void UpdateRelayLamp()
        {
            string latency = PublicNodes.BestLatency.HasValue
                ? Math.Round(PublicNodes.BestLatency.Value).ToString(CultureInfo.InvariantCulture)
                : "";
            switch (PublicNodes.Health)
            {
                case NodeHealth.Good:
                    DotRelay.SetResourceReference(ThemeMotion.FillProperty, "BrushLampGreen");
                    BtnRelayLamp.ToolTip = Text.Format("Lamp.Good", latency);
                    break;
                case NodeHealth.Slow:
                    DotRelay.SetResourceReference(ThemeMotion.FillProperty, "BrushLampYellow");
                    BtnRelayLamp.ToolTip = Text.Format("Lamp.Slow", latency);
                    break;
                case NodeHealth.Down:
                    DotRelay.SetResourceReference(ThemeMotion.FillProperty, "BrushLampRed");
                    BtnRelayLamp.ToolTip = Text.Get("Lamp.Down");
                    break;
                default:
                    ThemeMotion.SetFill(DotRelay, Brushes.Transparent);
                    BtnRelayLamp.ToolTip = Text.Get("Lamp.Unknown");
                    break;
            }
        }

        private void BtnRelayLamp_Click(object sender, RoutedEventArgs e)
        {
            PagePreferences.ShowLinkSettings(true);
            OpenSubPage(PagePreferences, "Page.Settings");
        }

        private void PagePreferences_RestartRequested(object sender, EventArgs e)
        {
            ExitAndStart(Process.GetCurrentProcess().MainModule.FileName);
        }

        /// <summary>Closes Campfire without asking again, then starts <paramref name="path"/> when given.</summary>
        private void ExitAndStart(string path)
        {
            _restartPath = path;
            _exitRequested = true;
            _closeConfirmed = true;
            Close();
        }

        private void StartAfterExit()
        {
            if (_restartPath == null)
                return;
            // Gives up the single-instance claim before the new Campfire starts.
            SingleInstance.Release();
            try
            {
                Process.Start(new ProcessStartInfo(_restartPath) { UseShellExecute = false });
            }
            catch (Win32Exception)
            {
                // The new version is in place either way; it starts the next time the user opens Campfire.
            }
        }

        // ======================== Title bar ========================

        private void BtnLanguage_Click(object sender, RoutedEventArgs e)
        {
            switch (Text.Language)
            {
                case AppLanguage.Chinese:
                    ChangeLanguage(AppLanguage.TraditionalChinese);
                    break;
                case AppLanguage.TraditionalChinese:
                    ChangeLanguage(AppLanguage.Cantonese);
                    break;
                case AppLanguage.Cantonese:
                    ChangeLanguage(AppLanguage.English);
                    break;
                default:
                    ChangeLanguage(AppLanguage.Chinese);
                    break;
            }
        }

        /// <summary>Switches the language and saves the choice; the old texts fade into the new ones.</summary>
        internal void ChangeLanguage(AppLanguage language)
        {
            var picture = Ghost.Capture(PanRoot);
            Text.Language = language;
            AppSettings.SaveLanguage(language);
            Ghost.Leave(PanRoot, picture, new Rect(PanRoot.RenderSize), 200);
        }

        private void BtnMinimize_Click(object sender, RoutedEventArgs e)
        {
            PlayWindowExit(() => WindowState = WindowState.Minimized);
        }

        private void BtnClose_Click(object sender, RoutedEventArgs e)
        {
            Close();
        }

        /// <summary>
        /// The close button may only hide the window to the notification area. Closing for real asks first
        /// while a room is open.
        /// </summary>
        private async void Window_Closing(object sender, CancelEventArgs e)
        {
            if (!_exitRequested && !_closeConfirmed && _tray != null && TrayIcon.ShowIcon && TrayIcon.CloseToTray)
            {
                e.Cancel = true;
                HideToTray();
                return;
            }

            var detail = ProfileLayer.Child as ForumPage;
            if (!_closeConfirmed && (PageForum.HasChanges || detail?.HasChanges == true))
            {
                e.Cancel = true;
                await Dispatcher.Yield(DispatcherPriority.Normal);
                if (detail != null && !await detail.ConfirmDiscardAsync()) return;
                if (await PageForum.ConfirmDiscardAsync()) Close();
                return;
            }

            if (!_closeConfirmed && PageLink.IsRoomActive)
            {
                e.Cancel = true;
                _exitRequested = false;
                if (WindowState == WindowState.Minimized)
                    WindowState = _shownState;
                Activate();

                bool confirmed = await this.ConfirmAsync(Text.Get("Dialog.ExitTitle"),
                    Text.Get(PageLink.HasOtherPlayers ? "Dialog.ExitWithPlayers" : "Dialog.ExitMessage"),
                    Text.Get("Dialog.Exit"));
                if (!confirmed)
                    return;
                _closeConfirmed = true;
                Close();
                return;
            }

            if (!_closeAnimated && Motion.Enabled && IsVisible)
            {
                e.Cancel = true;
                _closeConfirmed = true;
                PlayWindowExit(() =>
                {
                    _closeAnimated = true;
                    Close();
                });
                return;
            }

            PageLink.Shutdown();
            PageForum.KeepDraft();
            ForumDrafts.Flush();
            FriendService.Stop();
            _trayMenu?.Close();
            _tray?.Dispose();
            _tray = null;
            StartAfterExit();
        }
    }
}
