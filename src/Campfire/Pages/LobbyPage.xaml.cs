using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Link.Lobby;
using Campfire.Localization;

namespace Campfire.Pages
{
    /// <summary>
    /// The public lobby: rooms other players listed, to join without asking for an invite code.
    /// </summary>
    public partial class LobbyPage : UserControl
    {
        /// <summary>A row of the list; it stays while its room is listed.</summary>
        private sealed class RoomRow : Button
        {
            public LobbyRoom Room;
            public string Look;
            public TextBlock Count;
            public TextBlock Age;
        }

        private enum ListState
        {
            None,
            Loading,
            Empty,
            NoMatch,
            Error,
            Closed,
            NoService,
        }

        /// <summary>A reload asked for with the button can be repeated only after this long.</summary>
        private static readonly TimeSpan RefreshCooldown = TimeSpan.FromSeconds(10);

        private readonly DispatcherTimer _cooldown;
        private DateTime _cooldownUntil = DateTime.MinValue;
        private readonly DispatcherTimer _typing;
        private readonly DispatcherTimer _watching;
        private readonly LobbyLive _live = new LobbyLive();
        private Dictionary<string, string> _hiddenHosts = LinkSettings.HiddenHosts;
        private IEnumerable<LobbyRoom> VisibleRooms => (_list?.Rooms ?? new LobbyRoom[0])
            .Where(room => string.IsNullOrEmpty(room.Creator) || !_hiddenHosts.ContainsKey(room.Creator));

        internal void UpdateHiddenHosts()
        {
            _hiddenHosts = LinkSettings.HiddenHosts;
            BtnHidden.Visibility = _hiddenHosts.Count == 0 ? Visibility.Collapsed : Visibility.Visible;
            FillVersions();
            RenderRooms();
        }

        private async void BtnHidden_Click(object sender, RoutedEventArgs e)
        {
            var hosts = _hiddenHosts.ToArray();
            if (hosts.Length == 0) return;
            var request = new DialogRequest
            {
                Title = Text.Get("Lobby.BlockedHosts"),
                Options = hosts.Select(pair => pair.Value).ToArray(),
                PrimaryText = Text.Get("Lobby.UnblockRooms"),
                SecondaryText = Text.Get("Dialog.Cancel")
            };
            if (await Dialogs.Of(this).ShowDialogAsync(request) != DialogChoice.Primary || request.SelectedOption < 0) return;
            _hiddenHosts.Remove(hosts[request.SelectedOption].Key);
            LinkSettings.HiddenHosts = _hiddenHosts;
            UpdateHiddenHosts();
        }

        private LobbyList _list;
        private List<string> _versionChoices = new List<string>();
        private DateTime _loadedAt = DateTime.MinValue;
        private TimeSpan _refreshInterval = TimeSpan.FromSeconds(30);
        private LobbyError _error;
        private ListState _state;
        private bool _loading;
        private bool _filling;
        private bool _counting;

        public LobbyPage()
        {
            InitializeComponent();
            // Counts the seconds left on the button.
            _cooldown = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
            _cooldown.Tick += (sender, e) =>
            {
                if (DateTime.UtcNow >= _cooldownUntil)
                    _cooldown.Stop();
                UpdateRefreshButton();
            };
            _typing = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(250) };
            _typing.Tick += (sender, e) =>
            {
                _typing.Stop();
                RenderRooms();
            };
            // Updates the ages of the rooms, and loads the list while it is not received live.
            _watching = new DispatcherTimer { Interval = TimeSpan.FromSeconds(60) };
            _watching.Tick += (sender, e) =>
            {
                if (_live.Latest == null)
                    _ = RefreshAsync(quiet: true);
                else
                    RenderRooms();
            };
            _live.Received += Show;
            UpdateHiddenHosts();
            RenderState();

            // The warm-up drawing at start does not load the list.
            IsVisibleChanged += (sender, e) =>
            {
                if (IsVisible && IsHitTestVisible)
                {
                    LinkMotion.AtOnce(RefreshIfStale);
                    _live.Start();
                    _watching.Start();
                }
                else
                {
                    _live.Stop();
                    _watching.Stop();
                }
            };
            Text.LanguageChanged += OnLanguageChanged;
            Unloaded += (sender, e) => Text.LanguageChanged -= OnLanguageChanged;
        }

        /// <summary>Raised when the user wants to open a room of their own.</summary>
        internal event EventHandler CreateRequested;

        /// <summary>Raised when a room is clicked, to show its details.</summary>
        internal event EventHandler<LobbyRoom> RoomRequested;

        /// <summary>Loads the list again soon, for example after a room turned out to be gone.</summary>
        internal void Invalidate()
        {
            _loadedAt = DateTime.MinValue;
        }

        // ======================== Loading ========================

        private void RefreshIfStale()
        {
            if (DateTime.UtcNow - _loadedAt >= _refreshInterval)
                _ = RefreshAsync();
        }

        /// <summary>Loads the list; a <paramref name="quiet"/> reload does not show that it runs or fails.</summary>
        private async Task RefreshAsync(bool asked = false, bool quiet = false)
        {
            if (_loading)
                return;
            if (!LobbyClient.IsAvailable)
            {
                TxtSearch.IsEnabled = CmbVersion.IsEnabled = BtnRefresh.IsEnabled = false;
                SetState(ListState.NoService);
                return;
            }

            _loading = true;
            UpdateRefreshButton();
            if (_list == null || _state != ListState.None && !quiet)
                SetState(ListState.Loading);
            try
            {
                var list = await LobbyClient.ListAsync();
                // The list received live is the newer one.
                Show(_live.Latest ?? list);
            }
            catch (LobbyException) when (_live.Latest != null)
            {
                Show(_live.Latest);
            }
            catch (LobbyException) when (quiet && _list != null && _state != ListState.Error)
            {
            }
            catch (LobbyException ex)
            {
                _error = ex.Kind;
                SetState(ex.Kind == LobbyError.NoService ? ListState.NoService : ListState.Error);
            }
            finally
            {
                _loading = false;
                // A reload within the wait time is skipped.
                if (asked)
                {
                    _cooldownUntil = DateTime.UtcNow + RefreshCooldown;
                    _cooldown.Stop();
                    _cooldown.Start();
                }
                UpdateRefreshButton();
            }
        }

        private void Show(LobbyList list)
        {
            _list = list;
            _refreshInterval = list.RefreshInterval;
            _loadedAt = DateTime.UtcNow;
            bool noticed = !string.IsNullOrWhiteSpace(list.Notice);
            if (noticed)
                LinkMotion.SetText(LabNotice, list.Notice);
            LinkMotion.SetOpen(HintNotice, noticed);
            FillVersions();
            RenderRooms();
        }

        private void UpdateRefreshButton()
        {
            double wait = (_cooldownUntil - DateTime.UtcNow).TotalSeconds;
            bool enabled = LobbyClient.IsAvailable && !_loading && wait <= 0;
            string text = wait > 0 ? Text.Format("Lobby.RefreshWait", (int)Math.Ceiling(wait)) : Text.Get("Lobby.Refresh");
            // The seconds count down without a transition.
            if (wait > 0 && _counting)
            {
                BtnRefresh.IsEnabled = enabled;
                BtnRefresh.Content = text;
            }
            else
            {
                LinkMotion.SetButton(BtnRefresh, text, enabled);
            }
            _counting = wait > 0;
        }

        // ======================== Rendering ========================

        private void RenderRooms()
        {
            if (_list == null)
                return;
            if (!_list.Enabled)
            {
                ShowRooms(new List<LobbyRoom>(), ListState.Closed);
                return;
            }

            string version = CmbVersion.SelectedIndex > 0 ? _versionChoices[CmbVersion.SelectedIndex - 1] : null;
            string query = TxtSearch.Text.Trim();
            var shown = VisibleRooms
                .Where(r => version == null || string.Equals(r.Version, version, StringComparison.OrdinalIgnoreCase))
                .Where(r => query.Length == 0 || Contains(r.Title, query) || Contains(r.Host, query) || Contains(r.Map, query))
                .ToList();
            ShowRooms(shown, !VisibleRooms.Any() ? ListState.Empty : shown.Count == 0 ? ListState.NoMatch : ListState.None);
        }

        /// <summary>Lists the rooms, keeping the rows of those listed before, and says below them what there is to say.</summary>
        private void ShowRooms(List<LobbyRoom> rooms, ListState state)
        {
            LinkMotion.Resize(PanRooms, () =>
            {
                var rows = ListRooms.Children.OfType<RoomRow>().ToList();
                if (!rows.Select(row => row.Room.Id).SequenceEqual(rooms.Select(room => room.Id)))
                    LinkMotion.Refill(ListRooms, () =>
                    {
                        ListRooms.Children.Clear();
                        foreach (var room in rooms)
                        {
                            var row = rows.Find(r => r.Room.Id == room.Id) ?? CreateRow(room);
                            rows.Remove(row);
                            ListRooms.Children.Add(row);
                        }
                    }, false);
                for (int i = 0; i < rooms.Count; i++)
                    UpdateRow((RoomRow)ListRooms.Children[i], rooms[i]);
                SetState(state);
            });
        }

        private static bool Contains(string text, string query)
        {
            return text != null && CultureInfo.CurrentCulture.CompareInfo.IndexOf(text, query, CompareOptions.IgnoreCase | CompareOptions.IgnoreWidth) >= 0;
        }

        private RoomRow CreateRow(LobbyRoom room)
        {
            var row = new RoomRow { Style = (Style)FindResource("PclEntry") };
            row.Click += (sender, e) => RoomRequested?.Invoke(this, row.Room);
            ListMotion.SetKey(row, room.Id);
            UpdateRow(row, room);
            return row;
        }

        /// <summary>Shows the latest state of a room in its row.</summary>
        private static void UpdateRow(RoomRow row, LobbyRoom room)
        {
            string look = string.Join("\n", Text.Language, room.Locked, room.Voice, room.Version, room.Title, room.Host, room.Map, string.Join(",", room.Tags));
            bool pictured = (row.Room?.Icon ?? new byte[0]).SequenceEqual(room.Icon ?? new byte[0]);
            row.Room = room;
            row.ToolTip = room.Title;
            if (row.Look != look || !pictured)
            {
                LinkMotion.Exchange(row, () => FillRow(row, room));
                row.Look = look;
                return;
            }
            LinkMotion.SetText(row.Count, LobbyText.Players(room));
            row.Age.Text = LobbyText.Ago(room.CreatedAt);
        }

        /// <summary>
        /// One room: its picture, then the title, host and map, and the version and tags as pills; the player count
        /// and how long it has been open sit on the right.
        /// </summary>
        private static void FillRow(RoomRow row, LobbyRoom room)
        {
            var title = new DockPanel();
            if (room.Locked)
                title.Children.Add(LobbyText.Lock(14));
            title.Children.Add(new TextBlock { FontSize = 14, Text = room.Title, TextTrimming = TextTrimming.CharacterEllipsis });

            var people = new StackPanel { Margin = new Thickness(0, 3, 0, 0), Orientation = Orientation.Horizontal };
            people.Children.Add(LobbyText.Field("Lobby.HostLabel", LobbyText.HostName(room)));
            if (room.Map.Length > 0)
            {
                var map = LobbyText.Field("Lobby.MapLabel", room.Map);
                map.Margin = new Thickness(16, 0, 0, 0);
                people.Children.Add(map);
            }

            var pills = LobbyText.Pills(room);
            pills.Margin = new Thickness(0, 5, 0, 0);

            var text = new StackPanel { Margin = new Thickness(12, 0, 12, 0), VerticalAlignment = VerticalAlignment.Center };
            text.Children.Add(title);
            text.Children.Add(people);
            text.Children.Add(pills);

            var count = new TextBlock { Text = LobbyText.Players(room), FontSize = 15, FontWeight = FontWeights.Bold, HorizontalAlignment = HorizontalAlignment.Right };
            count.SetResourceReference(TextBlock.ForegroundProperty, "Brush3");
            var countLabel = new TextBlock { Text = Text.Get("Lobby.PlayersLabel"), FontSize = 11, HorizontalAlignment = HorizontalAlignment.Right };
            countLabel.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray5");
            var age = new TextBlock { Margin = new Thickness(0, 6, 0, 0), Text = LobbyText.Ago(room.CreatedAt), FontSize = 11, HorizontalAlignment = HorizontalAlignment.Right };
            age.SetResourceReference(TextBlock.ForegroundProperty, "BrushGray5");
            var side = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
            side.Children.Add(count);
            side.Children.Add(countLabel);
            side.Children.Add(age);

            var grid = new Grid();
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            grid.ColumnDefinitions.Add(new ColumnDefinition());
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            grid.Children.Add(LobbyText.Picture(room, 52));
            Grid.SetColumn(text, 1);
            grid.Children.Add(text);
            Grid.SetColumn(side, 2);
            grid.Children.Add(side);

            row.Content = grid;
            row.Count = count;
            row.Age = age;
        }

        private void SetState(ListState state)
        {
            _state = state;
            RenderState();
        }

        private void RenderState()
        {
            string key = null;
            switch (_state)
            {
                case ListState.Loading:
                    key = "Lobby.Loading";
                    break;
                case ListState.Empty:
                    key = "Lobby.Empty";
                    break;
                case ListState.NoMatch:
                    key = "Lobby.NoMatch";
                    break;
                case ListState.Error:
                    key = "Lobby.Error";
                    break;
                case ListState.Closed:
                    key = "Lobby.Closed";
                    break;
                case ListState.NoService:
                    key = "Lobby.NoService";
                    break;
            }
            string text = key == null ? "" : _state == ListState.Error ? LobbyText.ListProblem(_error) : Text.Get(key);
            var shown = key == null ? Visibility.Collapsed : Visibility.Visible;
            var spins = _state == ListState.Loading ? Visibility.Visible : Visibility.Collapsed;
            var retries = _state == ListState.Error ? Visibility.Visible : Visibility.Collapsed;
            if (PanState.Visibility != shown || LabState.Text != text || SpinState.Visibility != spins || BtnRetry.Visibility != retries)
                LinkMotion.Resize(PanRooms, () => LinkMotion.Exchange(PanState, () =>
                {
                    PanState.Visibility = shown;
                    LabState.Text = text;
                    SpinState.Visibility = spins;
                    BtnRetry.Visibility = retries;
                    PanState.Margin = new Thickness(0, ListRooms.Children.Count > 0 ? 10 : 4, 0, 2);
                }));
            int total = _list != null && _list.Enabled ? VisibleRooms.Count() : 0;
            LinkMotion.SetHeader(CardRooms, total > 0 ? Text.Format("Lobby.HeaderCount", total) : Text.Get("Lobby.Header"));
        }

        /// <summary>Offers the versions found in the list, keeping what is chosen.</summary>
        private void FillVersions()
        {
            _filling = true;
            try
            {
                string version = CmbVersion.SelectedIndex > 0 ? _versionChoices[CmbVersion.SelectedIndex - 1] : null;
                _versionChoices = VisibleRooms
                    .Select(r => r.Version)
                    .Where(v => v.Length > 0)
                    .Concat(version == null ? Enumerable.Empty<string>() : new[] { version })
                    .Distinct(StringComparer.OrdinalIgnoreCase)
                    .OrderByDescending(v => Version.TryParse(v, out var parsed) ? parsed : new Version(0, 0))
                    .ThenBy(v => v, StringComparer.OrdinalIgnoreCase)
                    .ToList();
                CmbVersion.ItemsSource = new[] { Text.Get("Lobby.AllVersions") }.Concat(_versionChoices.Select(LobbyText.VersionName)).ToList();
                CmbVersion.SelectedIndex = version == null ? 0 : Math.Max(0, _versionChoices.IndexOf(version) + 1);
            }
            finally
            {
                _filling = false;
            }
        }

        // ======================== Events ========================

        private void BtnCreate_Click(object sender, RoutedEventArgs e)
        {
            CreateRequested?.Invoke(this, EventArgs.Empty);
        }

        private void BtnRefresh_Click(object sender, RoutedEventArgs e)
        {
            if (DateTime.UtcNow < _cooldownUntil)
                return;
            _ = RefreshAsync(true);
        }

        private void TxtSearch_TextChanged(object sender, TextChangedEventArgs e)
        {
            _typing.Stop();
            _typing.Start();
        }

        private void CmbVersion_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (!_filling)
                RenderRooms();
        }

        private void OnLanguageChanged(object sender, EventArgs e)
        {
            LinkMotion.AtOnce(() =>
            {
                FillVersions();
                RenderRooms();
                RenderState();
            });
        }
    }
}
