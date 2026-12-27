using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Link.Runtime;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>
    /// All preferences in one place. Every change is saved at once and applies to the next room.
    /// </summary>
    public partial class SettingsPage : UserControl
    {
        private readonly List<ServerRow> _servers = new List<ServerRow>();
        private readonly Dictionary<string, TextBlock> _customLatencies = new Dictionary<string, TextBlock>();
        private bool _loading;
        private bool _componentMissing;
        private string _testError;

        public SettingsPage()
        {
            InitializeComponent();

            BuildServerRows();
            PublicNodes.Changed += (sender, e) => Dispatcher.BeginInvoke(new Action(() => UpdateServers()));
            PublicNodes.ListChanged += (sender, e) => Dispatcher.BeginInvoke(new Action(() => ListMotion.Change(PanServers, () =>
            {
                BuildServerRows();
                Load();
            })));

            foreach (int seconds in LinkSettings.SearchTimeoutChoices)
            {
                var option = new RadioButton
                {
                    GroupName = "Timeout",
                    Tag = seconds,
                    Margin = new Thickness(PanTimeout.Children.Count == 0 ? 0 : 24, 0, 0, 0),
                    Style = (Style)FindResource("PclRadioButton"),
                };
                option.Checked += Timeout_Checked;
                PanTimeout.Children.Add(option);
            }

            Text.LanguageChanged += (sender, e) => Load();
            Blocklist.Changed += (sender, e) => Dispatcher.BeginInvoke(new Action(() => LoadBlocklist(true)));
            Allowlist.Changed += (sender, e) => Dispatcher.BeginInvoke(new Action(() => LoadAllowlist(true)));
            IsVisibleChanged += (sender, e) =>
            {
                if (IsVisible)
                {
                    Load();
                    TestServersIfStale();
                }
            };
            Load();
        }

        /// <summary>Raised after a setting changed.</summary>
        public event EventHandler SettingsChanged;

        /// <summary>Raised when the user asks for the multiplayer diagnostics.</summary>
        public event EventHandler DiagnosticsRequested;

        private void BtnDiagnostics_Click(object sender, RoutedEventArgs e)
        {
            DiagnosticsRequested?.Invoke(this, EventArgs.Empty);
        }

        /// <summary>Tells whether a room is running.</summary>
        internal Func<bool> IsRoomActive { get; set; }

        /// <summary>Turns the allowlist on or off, for the open room too; set by the window.</summary>
        internal Action<bool> ApplyAllowlistOnly { get; set; }

        /// <summary>Raised when the user wants to edit the room settings and presets.</summary>
        public event EventHandler RoomPresetsRequested;

        private void BtnRoomPresets_Click(object sender, RoutedEventArgs e)
        {
            RoomPresetsRequested?.Invoke(this, EventArgs.Empty);
        }

        private void Load()
        {
            _loading = true;
            try
            {
                LabPlayerName.Visibility = TxtPlayerName.Visibility =
                    AccountService.SavedNickname == null ? Visibility.Visible : Visibility.Collapsed;
                TxtPlayerName.Text = LinkSettings.PlayerName;
                TxtPlayerName.Tag = Text.Format("Settings.PlayerNamePlaceholder", LinkSettings.FallbackPlayerName);
                TxtLanName.Text = LinkSettings.LanEntryName;
                TxtLanName.Tag = Text.Get("Link.LanEntryPlain");
                TxtLocalPort.Text = LinkSettings.LocalPort > 0 ? LinkSettings.LocalPort.ToString(CultureInfo.InvariantCulture) : "";
                TxtNodes.Text = LinkSettings.CustomNodes;
                BuildCustomRows();

                foreach (RadioButton option in PanTimeout.Children)
                {
                    option.Content = Text.Format("Settings.Seconds", option.Tag);
                    option.IsChecked = (int)option.Tag == LinkSettings.SearchTimeoutSeconds;
                }

                ChkAutoCopy.IsChecked = LinkSettings.AutoCopyCode;
                ChkClipboard.IsChecked = LinkSettings.DetectClipboard;
                ChkAutoLan.IsChecked = LinkSettings.AutoOpenLan;
                ChkBackup.IsChecked = LinkSettings.BackupWorld;
                CmbBackupInterval.ItemsSource = LinkSettings.BackupIntervalChoices
                    .Select(m => m == 0 ? Text.Get("Settings.BackupIntervalOff") : Text.Format("Settings.BackupIntervalValue", m)).ToList();
                CmbBackupInterval.SelectedIndex = Array.IndexOf(LinkSettings.BackupIntervalChoices, LinkSettings.BackupIntervalMinutes);
                CmbBackupKeep.ItemsSource = LinkSettings.BackupKeepChoices.Select(n => Text.Format("Settings.BackupKeepValue", n)).ToList();
                CmbBackupKeep.SelectedIndex = Array.IndexOf(LinkSettings.BackupKeepChoices, LinkSettings.BackupKeep);
                ChkAutoNodes.IsChecked = LinkSettings.AutoPickNodes;
                ChkAllowlistOnly.IsChecked = LinkSettings.AllowlistOnly;
                ChkShareMods.IsChecked = LinkSettings.ShareMods;
                ChkServeMods.IsChecked = LinkSettings.ServeMods;
                ChkServeMods.IsEnabled = LinkSettings.ShareMods;
                ChkRelay.IsChecked = LinkSettings.AllowRelay || LinkSettings.HideAddress;
                ChkRelay.IsEnabled = !LinkSettings.HideAddress;
                ChkLanShare.IsChecked = LinkSettings.ShareWithLan;
                foreach (var row in _servers)
                {
                    row.Check.Content = row.Node.RegionText;
                    row.Check.IsChecked = LinkSettings.IsNodeEnabled(row.Node);
                    string provider = Text.Format("Settings.ServerProvider", row.Node.Provider);
                    row.Provider.Text = row.Node.IsLimited ? provider + " · " + Text.Get("Settings.ServerLimited") : provider;
                }
                UpdateServers(false);
                ChkHideAddress.IsChecked = LinkSettings.HideAddress;
                ChkGameAccount.IsChecked = LinkSettings.ReadGameAccount;
                ChkSkins.IsChecked = LinkSettings.ShowSkins;
                ChkVersion.IsChecked = LinkSettings.ShareVersion;
                LoadBlocklist(false);
                LoadAllowlist(false);
            }
            finally
            {
                _loading = false;
            }
        }

        /// <summary>A person on the allowlist or the blocklist.</summary>
        private sealed class PersonRow
        {
            public PersonRow(string machineId, string name, string gameName, string detail)
            {
                MachineId = machineId;
                Title = gameName == null ? name : name + " · " + gameName;
                Detail = detail;
            }

            public string MachineId { get; }

            public string Title { get; }

            public string Detail { get; }
        }

        /// <summary>Shows the people of a list, or the line for an empty one. The rows of a list that empties stay while it closes.</summary>
        private static void ShowPeople(ItemsControl list, Fold people, Fold none, List<PersonRow> rows, bool animate)
        {
            if (!animate)
                list.ItemsSource = rows;
            else if (rows.Count > 0)
                ListMotion.Change(list, rows, row => ((PersonRow)row).MachineId);
            people.Set(rows.Count > 0, animate);
            none.Set(rows.Count == 0, animate);
        }

        private void LoadAllowlist(bool animate)
        {
            ShowPeople(ListAllowed, FoldAllowed, FoldNoAllowed, Allowlist.All.OrderByDescending(p => p.Time).Select(p =>
                new PersonRow(p.MachineId, p.Name, p.GameName, Text.Format("Settings.AllowedAt", p.Time.ToString("yyyy-MM-dd HH:mm")))).ToList(), animate);
            ChkAllowlistOnly.IsChecked = LinkSettings.AllowlistOnly;
        }

        private void BtnDisallow_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as FrameworkElement)?.Tag is string machineId)
                Allowlist.Remove(machineId);
        }

        private void ChkAllowlistOnly_Click(object sender, RoutedEventArgs e)
        {
            bool on = ChkAllowlistOnly.IsChecked == true;
            if (ApplyAllowlistOnly != null)
                ApplyAllowlistOnly(on);
            else
                LinkSettings.AllowlistOnly = on;
            Changed();
        }

        private void CmbBackup_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (_loading)
                return;
            int interval = CmbBackupInterval.SelectedIndex;
            if (interval >= 0 && interval < LinkSettings.BackupIntervalChoices.Length)
                LinkSettings.BackupIntervalMinutes = LinkSettings.BackupIntervalChoices[interval];
            int keep = CmbBackupKeep.SelectedIndex;
            if (keep >= 0 && keep < LinkSettings.BackupKeepChoices.Length)
                LinkSettings.BackupKeep = LinkSettings.BackupKeepChoices[keep];
            Changed();
        }

        private void LoadBlocklist(bool animate)
        {
            ShowPeople(ListBlocked, FoldBlocked, FoldNoBlocked, Blocklist.All.OrderByDescending(p => p.Time).Select(p =>
                new PersonRow(p.MachineId, p.Name, p.GameName, Text.Format("Settings.BlockedAt", p.Time.ToString("yyyy-MM-dd HH:mm")))).ToList(), animate);
        }

        private void BtnUnblock_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as FrameworkElement)?.Tag is string machineId)
                Blocklist.Remove(machineId);
        }

        private void Changed()
        {
            SettingsChanged?.Invoke(this, EventArgs.Empty);
        }

        // ======================== Room ========================

        private async void TxtPlayerName_LostFocus(object sender, KeyboardFocusChangedEventArgs e)
        {
            string name = TxtPlayerName.Text.Trim();
            if (LinkSettings.PlayerName == name)
                return;
            if (name.Length > 0 && !await Campfire.Link.Lobby.LobbyClient.IsNameAllowedAsync(name))
            {
                TxtPlayerName.Text = LinkSettings.PlayerName;
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.PlayerName"), Text.Format("Link.NameBlocked", name));
                return;
            }
            LinkSettings.PlayerName = name;
            Changed();
        }

        private void TxtLanName_LostFocus(object sender, KeyboardFocusChangedEventArgs e)
        {
            if (LinkSettings.LanEntryName == TxtLanName.Text.Trim())
                return;
            LinkSettings.LanEntryName = TxtLanName.Text;
            Changed();
        }

        private async void TxtLocalPort_LostFocus(object sender, KeyboardFocusChangedEventArgs e)
        {
            string text = TxtLocalPort.Text.Trim();
            if (text.Length == 0)
            {
                LinkSettings.LocalPort = 0;
                Changed();
                return;
            }

            if (!int.TryParse(text, NumberStyles.None, CultureInfo.InvariantCulture, out int port) || port < 1024 || port > 65535)
            {
                TxtLocalPort.Text = LinkSettings.LocalPort > 0 ? LinkSettings.LocalPort.ToString(CultureInfo.InvariantCulture) : "";
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.InvalidLocalPortTitle"), Text.Format("Settings.InvalidLocalPort", text));
                return;
            }

            LinkSettings.LocalPort = port;
            Changed();
        }

        private void Timeout_Checked(object sender, RoutedEventArgs e)
        {
            if (_loading || !(sender is RadioButton option))
                return;
            LinkSettings.SearchTimeoutSeconds = (int)option.Tag;
            Changed();
        }

        /// <summary>Saves the check boxes that need no confirmation.</summary>
        private void Flag_Click(object sender, RoutedEventArgs e)
        {
            LinkSettings.AutoCopyCode = ChkAutoCopy.IsChecked == true;
            LinkSettings.DetectClipboard = ChkClipboard.IsChecked == true;
            LinkSettings.AutoOpenLan = ChkAutoLan.IsChecked == true;
            LinkSettings.BackupWorld = ChkBackup.IsChecked == true;
            LinkSettings.ShareMods = ChkShareMods.IsChecked == true;
            LinkSettings.ServeMods = ChkServeMods.IsChecked == true;
            ChkServeMods.IsEnabled = LinkSettings.ShareMods;
            if (ChkRelay.IsEnabled)
                LinkSettings.AllowRelay = ChkRelay.IsChecked == true;
            LinkSettings.ShareWithLan = ChkLanShare.IsChecked == true;
            LinkSettings.AutoPickNodes = ChkAutoNodes.IsChecked == true;
            LinkSettings.ReadGameAccount = ChkGameAccount.IsChecked == true;
            LinkSettings.ShowSkins = ChkSkins.IsChecked == true;
            LinkSettings.ShareVersion = ChkVersion.IsChecked == true;
            Changed();
        }

        // ======================== Network ========================

        // ======================== Relay servers ========================

        private sealed class ServerRow
        {
            public PublicNode Node;
            public FrameworkElement View;
            public CheckBox Check;
            public TextBlock Provider;
            public TextBlock Latency;
        }

        /// <summary>One row per node of the current list; a node that was there before keeps its row.</summary>
        private void BuildServerRows()
        {
            var known = _servers.ToList();
            PanServers.Children.Clear();
            _servers.Clear();
            foreach (var node in PublicNodes.All)
            {
                var row = known.Find(r => r.Node.Id == node.Id) ?? CreateServerRow();
                known.Remove(row);
                row.Node = node;
                ListMotion.SetKey(row.View, node.Id);
                _servers.Add(row);
                PanServers.Children.Add(row.View);
            }
        }

        private void BuildCustomRows()
        {
            PanCustomServers.Children.Clear();
            _customLatencies.Clear();
            foreach (string url in PublicNodes.CustomUrls)
            {
                var panel = new DockPanel { Margin = new Thickness(0, 8, 0, 0) };
                var latency = new TextBlock { Margin = new Thickness(12, 0, 0, 0) };
                _customLatencies.Add(url, latency);
                DockPanel.SetDock(latency, Dock.Right);
                panel.Children.Add(latency);
                panel.Children.Add(new TextBlock { Text = url, ToolTip = url, TextTrimming = TextTrimming.CharacterEllipsis });
                PanCustomServers.Children.Add(panel);
            }
        }

        private ServerRow CreateServerRow()
        {
            var grid = new Grid { Margin = new Thickness(0, 10, 0, 0) };
            var row = new ServerRow { View = grid };
            grid.ColumnDefinitions.Add(new ColumnDefinition());
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            grid.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });

            row.Check = new CheckBox
            {
                HorizontalAlignment = HorizontalAlignment.Left,
                Style = (Style)FindResource("PclCheckBox"),
            };
            row.Check.Click += Server_Click;
            grid.Children.Add(row.Check);

            // Lines up with the check box text: 17 for the box and 9 for the gap.
            row.Provider = new TextBlock { Margin = new Thickness(26, 2, 0, 0), FontSize = 12, TextTrimming = TextTrimming.CharacterEllipsis };
            row.Provider.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray4");
            Grid.SetRow(row.Provider, 1);
            grid.Children.Add(row.Provider);

            row.Latency = new TextBlock { Margin = new Thickness(12, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            Grid.SetColumn(row.Latency, 1);
            grid.Children.Add(row.Latency);

            return row;
        }

        /// <summary>Scrolls to the relay servers, for the status lamp on the title bar.</summary>
        /// <param name="glide">Whether the movement is shown.</param>
        public void ShowServers(bool glide)
        {
            Dispatcher.BeginInvoke(new Action(() =>
            {
                double top = CardServers.TranslatePoint(new Point(0, 0), (UIElement)ScrollSettings.Content).Y;
                if (glide)
                    ListMotion.ScrollTo(ScrollSettings, start => Math.Max(0, top - 8));
                else
                    ScrollSettings.ScrollToVerticalOffset(Math.Max(0, top - 8));
            }), System.Windows.Threading.DispatcherPriority.Loaded);
        }

        /// <summary>Shows the results of the last test. A changed result fades from the old one into the new one.</summary>
        private void UpdateServers(bool animate = true)
        {
            bool testing = PublicNodes.IsTesting;
            foreach (var row in _servers)
                UpdateLatency(row.Node.Url, row.Latency);
            foreach (var pair in _customLatencies)
                UpdateLatency(pair.Key, pair.Value);

            void UpdateLatency(string url, TextBlock label)
            {
                string text, brush;
                if (PublicNodes.TryGetLatency(url, out var latency))
                {
                    text = latency == null
                        ? Text.Get("Settings.ServerUnreachable")
                        : Text.Format("Settings.ServerLatency", Math.Round(latency.Value).ToString(CultureInfo.InvariantCulture));
                    brush = latency == null ? "BrushRed" : latency <= PublicNodes.HighLatencyMs ? "BrushGreen" : "BrushOrange";
                }
                else
                {
                    text = Text.Get(testing ? "Settings.ServerTesting" : "Settings.ServerUntested");
                    brush = "BrushGray5";
                }
                void Show()
                {
                    label.Text = text;
                    label.SetResourceReference(TextBlock.ForegroundProperty, brush);
                }
                if (animate && label.Text != text)
                    PageMotion.ExchangeInPlace(label, Show);
                else
                    Show();
            }

            BtnTestServers.IsEnabled = !testing && EasyTierPackage.IsSupportedSystem;
            string status;
            if (testing)
                status = Text.Get("Settings.ServersTesting");
            else if (_testError != null)
                status = Text.Format("Settings.ServersTestFailed", _testError);
            else if (PublicNodes.TestedAt.HasValue)
                status = Text.Format("Settings.ServersTestedAt", PublicNodes.TestedAt.Value.ToString("HH:mm", CultureInfo.InvariantCulture));
            else
                status = _componentMissing ? Text.Get("Settings.ServersFirstTest") : "";
            if (animate)
                PageMotion.ChangeStatus(LabServers, status);
            else
                LabServers.Text = status;
        }

        /// <summary>Measures the servers when the page opens, unless the last results are recent.</summary>
        private async void TestServersIfStale()
        {
            if (PublicNodes.IsTesting || !EasyTierPackage.IsSupportedSystem
                || PublicNodes.TestedAt.HasValue && DateTime.Now - PublicNodes.TestedAt.Value < PublicNodes.Freshness
                && PublicNodes.CustomUrls.All(url => PublicNodes.TryGetLatency(url, out _)))
                return;

            // Only tests when the component is installed.
            _componentMissing = !await Task.Run(() => EasyTierPackage.IsInstalled());
            if (_componentMissing)
                UpdateServers();
            else
                await TestServersAsync();
        }

        private async void BtnTestServers_Click(object sender, RoutedEventArgs e)
        {
            await TestServersAsync();
        }

        /// <summary>Address of the docs page on hosting a node, in the display language.</summary>
        private static string SelfHostGuideUrl
        {
            get
            {
                const string docs = "https://mccampfire.top/";
                switch (Text.Language)
                {
                    case AppLanguage.English:
                        return docs + "en/guide/self-hosted-node";
                    case AppLanguage.TraditionalChinese:
                        return docs + "zh-hant/guide/self-hosted-node";
                    case AppLanguage.Cantonese:
                        return docs + "yue/guide/self-hosted-node";
                    default:
                        return docs + "guide/self-hosted-node";
                }
            }
        }

        /// <summary>Raised when the user wants to submit a node for the public list.</summary>
        public event EventHandler NodeSubmitRequested;

        private void BtnSelfHostSubmit_Click(object sender, RoutedEventArgs e)
        {
            NodeSubmitRequested?.Invoke(this, EventArgs.Empty);
        }

        private void BtnSelfHostGuide_Click(object sender, RoutedEventArgs e)
        {
            string url = SelfHostGuideUrl;
            try
            {
                Browser.Open(url);
            }
            catch (Exception ex) when (ex is System.ComponentModel.Win32Exception || ex is InvalidOperationException)
            {
                _ = Dialogs.Of(this).ErrorAsync(Text.Get("Dialog.BrowserFailedTitle"), Text.Format("Dialog.BrowserFailed", url, ex.Message));
            }
        }

        private async Task TestServersAsync()
        {
            _testError = null;
            try
            {
                await PublicNodes.RefreshListAsync();
                await PublicNodes.TestAsync();
                _componentMissing = false;
            }
            catch (Exception ex)
            {
                _testError = ex.Message;
            }
            UpdateServers();
        }

        private async void Server_Click(object sender, RoutedEventArgs e)
        {
            var enabled = _servers.Where(r => r.Check.IsChecked == true).Select(r => r.Node).ToList();
            if (enabled.Count == 0 && LinkSettings.ParseNodes(TxtNodes.Text, out _).Count == 0)
            {
                ((CheckBox)sender).IsChecked = true;
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.NoNodesTitle"), Text.Get("Settings.NoNodes"));
                return;
            }
            LinkSettings.SetEnabledNodes(enabled);
            PublicNodes.Evaluate();
            Changed();
        }

        private async void TxtNodes_LostFocus(object sender, KeyboardFocusChangedEventArgs e)
        {
            if (LinkSettings.CustomNodes == TxtNodes.Text.Trim())
                return;

            var nodes = LinkSettings.ParseNodes(TxtNodes.Text, out var invalid);
            if (nodes.Count == 0 && !LinkSettings.UsePublicNodes)
            {
                TxtNodes.Text = LinkSettings.CustomNodes;
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.NoNodesTitle"), Text.Get("Settings.NoNodes"));
                return;
            }

            LinkSettings.CustomNodes = TxtNodes.Text;
            BuildCustomRows();
            PublicNodes.Evaluate();
            UpdateServers(false);
            if (nodes.Any(url => !PublicNodes.TryGetLatency(url, out _)))
                TestServersIfStale();
            Changed();
            if (invalid.Count > 0)
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.InvalidNodesTitle"),
                    Text.Format("Settings.InvalidNodes", string.Join("\n", invalid)));
        }

        // ======================== Privacy ========================

        private async void ChkHideAddress_Click(object sender, RoutedEventArgs e)
        {
            bool hide = ChkHideAddress.IsChecked == true;
            if (hide)
            {
                bool confirmed = await Dialogs.Of(this).ConfirmAsync(Text.Get("Settings.HideAddressConfirmTitle"),
                    Text.Get("Settings.HideAddressConfirm"), Text.Get("Settings.Enable"));
                if (!confirmed)
                {
                    ChkHideAddress.IsChecked = false;
                    return;
                }
            }

            LinkSettings.HideAddress = hide;
            Load();
            Changed();
        }

        private async void BtnResetIdentity_Click(object sender, RoutedEventArgs e)
        {
            var dialogs = Dialogs.Of(this);
            if (IsRoomActive?.Invoke() == true)
            {
                await dialogs.ErrorAsync(Text.Get("Settings.RoomActiveTitle"), Text.Get("Settings.RoomActive"));
                return;
            }
            if (!await dialogs.ConfirmAsync(Text.Get("Settings.ResetIdentity"), Text.Get("Settings.ResetIdentityConfirm"),
                    Text.Get("Settings.Reset")))
                return;

            LinkSettings.ResetMachineId();
            Load();
            Changed();
            await dialogs.AlertAsync(Text.Get("Settings.ResetIdentity"), Text.Get("Settings.ResetIdentityDone"));
        }

        private async void BtnClearHeads_Click(object sender, RoutedEventArgs e)
        {
            var dialogs = Dialogs.Of(this);
            try
            {
                string folder = Path.Combine(LinkSettings.DataDirectory, "heads");
                if (Directory.Exists(folder))
                    Directory.Delete(folder, true);
                await dialogs.AlertAsync(Text.Get("Settings.ClearHeads"), Text.Get("Settings.ClearHeadsDone"));
            }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException)
            {
                await dialogs.ErrorAsync(Text.Get("Settings.ClearHeads"), Text.Format("Settings.ActionFailed", ex.Message));
            }
        }

        // ======================== General ========================

        private async void BtnOpenBackups_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                Directory.CreateDirectory(WorldBackup.Directory);
                Process.Start("explorer.exe", "\"" + WorldBackup.Directory + "\"");
            }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException || ex is System.ComponentModel.Win32Exception)
            {
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.OpenBackups"), Text.Format("Settings.ActionFailed", ex.Message));
            }
        }

        private async void BtnOpenData_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                Directory.CreateDirectory(AppSettings.DataDirectory);
                Process.Start("explorer.exe", "\"" + AppSettings.DataDirectory + "\"");
            }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException || ex is System.ComponentModel.Win32Exception)
            {
                await Dialogs.Of(this).ErrorAsync(Text.Get("Settings.OpenData"), Text.Format("Settings.ActionFailed", ex.Message));
            }
        }

        private async void BtnRemoveComponent_Click(object sender, RoutedEventArgs e)
        {
            var dialogs = Dialogs.Of(this);
            if (IsRoomActive?.Invoke() == true)
            {
                await dialogs.ErrorAsync(Text.Get("Settings.RoomActiveTitle"), Text.Get("Settings.RoomActive"));
                return;
            }
            if (!await dialogs.ConfirmAsync(Text.Get("Settings.RemoveComponent"), Text.Get("Settings.RemoveComponentConfirm"),
                    Text.Get("Settings.Remove")))
                return;

            try
            {
                EasyTierPackage.Uninstall();
                await dialogs.AlertAsync(Text.Get("Settings.RemoveComponent"), Text.Get("Settings.RemoveComponentDone"));
            }
            catch (Exception ex) when (ex is IOException || ex is UnauthorizedAccessException)
            {
                await dialogs.ErrorAsync(Text.Get("Settings.RemoveComponent"), Text.Format("Settings.ActionFailed", ex.Message));
            }
        }
    }
}
