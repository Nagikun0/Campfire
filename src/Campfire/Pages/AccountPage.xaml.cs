using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;
using Microsoft.Win32;

namespace Campfire.Pages
{
    public partial class AccountPage : UserControl
    {
        private readonly AccountService _account = new AccountService();
        private readonly DispatcherTimer _clock = new DispatcherTimer { Interval = TimeSpan.FromSeconds(6) };
        private string _mode = "login", _avatar = "";
        private bool _busy;
        private int _formDepth;
        /// <summary>The form on screen; another one replaces the whole look of the card.</summary>
        private string _view;
        private bool _turned, _counting;
        private string _shownAvatar = "";
        private DateTime _resendAt;
        /// <summary>The wait before a running request is announced.</summary>
        private readonly DispatcherTimer _waiting = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(200) };
        /// <summary>Whether the number of saved posts has been requested since the page was opened or the service connected.</summary>
        private bool _savedAsked;
        private readonly DispatcherTimer _resend = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) };

        public AccountPage()
        {
            InitializeComponent();
            _resend.Tick += (sender, args) => ShowResend();
            NewEmail.TextChanged += EditChanged;
            NewCode.TextChanged += EditChanged;
            _clock.Tick += (sender, args) => StopConfirm();
            _waiting.Tick += (sender, args) => ShowState(Label("busy"));
            Nickname.TextChanged += EditChanged;
            NewHandle.TextChanged += EditChanged;
            CurrentPassword.PasswordChanged += EditChanged;
            NewPassword.PasswordChanged += EditChanged;
            RepeatPassword.PasswordChanged += EditChanged;
            Shelves.Visibility = Show(FriendService.IsAvailable);
            FriendService.Changed += ShowShelves;
            FriendService.PointsChanged += (earned, next) => ShowLevel();
            Text.LanguageChanged += (sender, e) => ShowLevel();
            _midnight.Tick += (sender, e) => { _midnight.Stop(); _pointsAsked = false; ShowShelves(); };
            FriendService.SavedPostsChanged += ShowShelves;
            ForumDrafts.Changed += ShowShelves;
            Render();
        }

        /// <summary>Raised with the board of the community that the user wants to open.</summary>
        internal event EventHandler<string> ForumRequested;

        /// <summary>Shows how many drafts and saved posts the account has.</summary>
        private void ShowShelves()
        {
            int? unread = FriendService.InteractionCount;
            InteractionShelf.Visibility = Show(unread.HasValue);
            InteractionBadge.Content = unread > 0 ? FriendsPage.Badge(unread.Value) : null;
            var state = FriendService.State;
            bool available = state == FriendsState.Online && FriendService.Community;
            RefreshFollowPrivacy();
            LevelCard.Visibility = Show(available);
            ProfileBlock.Visibility = Show(available);
            if (!available || !IsVisible)
            {
                _pointsAsked = false;
                _midnight.Stop();
            }
            else if (!_pointsAsked)
            {
                _pointsAsked = true;
                var now = DateTime.UtcNow.AddHours(8);
                _midnight.Interval = now.Date.AddDays(1).AddSeconds(1) - now;
                _midnight.Start();
                ShowLevel();
                _ = RequestLevelAsync(false);
            }
            bool member = state == FriendsState.Online || state == FriendsState.Connecting;
            Motion.ChangeText(DraftsCount, member ? ForumDrafts.All?.Count.ToString() ?? "" : "");
            Motion.ChangeText(SavedCount, member ? FriendService.SavedPosts?.ToString() ?? "" : "");
            if (state != FriendsState.Online)
                _savedAsked = false;
            else if (IsVisible && IsHitTestVisible && !_savedAsked && FriendService.SavedPosts == null)
            {
                _savedAsked = true;
                _ = FriendService.SavedForumPostsAsync(0);
            }
        }

        private string _privacyUser;
        private int _privacyRequest;

        private async void RefreshFollowPrivacy()
        {
            var user = IsVisible && _mode == "login" && FriendService.State == FriendsState.Online &&
                FriendService.Community && FriendService.Me?.Id == _account.UserId ? _account.UserId : null;
            if (_privacyUser == user) return;
            _privacyUser = user;
            int request = ++_privacyRequest;
            FollowPrivacy.Visibility = Visibility.Collapsed;
            if (user == null) return;
            var (error, profile) = await FriendService.ProfileAsync(user);
            if (request != _privacyRequest) return;
            var stats = profile?.Social;
            if (stats == null && error == null) return;
            FollowPrivacy.Visibility = Visibility.Visible;
            FollowPrivacy.IsEnabled = true;
            RetryPrivacy.Visibility = Show(stats == null);
            ShowFollowers.Visibility = ShowFollowing.Visibility = Show(stats != null);
            ShowFollowers.IsChecked = stats?.ShowFollowers;
            ShowFollowing.IsChecked = stats?.ShowFollowing;
        }

        private void RetryPrivacy_Click(object sender, RoutedEventArgs e)
        {
            _privacyUser = null;
            RefreshFollowPrivacy();
        }

        private async void FollowPrivacy_Click(object sender, RoutedEventArgs e)
        {
            if (_privacyUser == null || _privacyUser != FriendService.Me?.Id) return;
            int request = ++_privacyRequest;
            var toggle = (CheckBox)sender;
            bool allow = toggle.IsChecked == true;
            FollowPrivacy.IsEnabled = false;
            var (error, stats) = await FriendService.ShowListAsync(toggle == ShowFollowers, allow);
            if (request != _privacyRequest) return;
            FollowPrivacy.IsEnabled = true;
            if (error != null)
            {
                toggle.IsChecked = !allow;
                ShowState(ForumPage.Problem(error));
                return;
            }
            ShowFollowers.IsChecked = stats.ShowFollowers;
            ShowFollowing.IsChecked = stats.ShowFollowing;
        }

        private readonly DispatcherTimer _midnight = new DispatcherTimer();
        private bool _pointsAsked, _loadingLevel;
        private void Profile_Click(object sender, RoutedEventArgs e) => ((MainWindow)Window.GetWindow(this)).Drawer.Open(FriendService.Me);
        private async void CheckIn_Click(object sender, RoutedEventArgs e) => await RequestLevelAsync(true);

        private async Task RequestLevelAsync(bool claim)
        {
            if (_loadingLevel) return;
            _loadingLevel = true;
            CheckIn.IsEnabled = false;
            string error = await FriendService.CheckInAsync(claim);
            _loadingLevel = false;
            ShowLevel();
            if (error != null)
            {
                Streak.Text = ForumPage.Problem(error);
                CheckIn.IsEnabled = true;
            }
        }

        private void ShowLevel()
        {
            var data = FriendService.Progress;
            bool done = data?.Checked == true;
            string label = Text.Get(done ? "Community.Done" : "Community.Check");
            CheckIn.ToolTip = label;
            ToolTipService.SetShowOnDisabled(CheckIn, true);
            System.Windows.Automation.AutomationProperties.SetName(CheckIn, label);
            string bottle = done ? "checkin_empty" : "checkin_experience";
            CheckIcon.Source = new BitmapImage(new Uri("pack://application:,,,/Campfire;component/Assets/Levels/" + bottle + ".png"));
            CheckDone.Visibility = Show(done);
            CheckIn.IsEnabled = !_loadingLevel && !done && data != null;
            Level.Content = data == null ? null : LevelMark.Label(data.Level, 13);
            ProfileBlock.Content = data == null ? null : LevelMark.Block(data.Level, 20);
            Points.Text = data == null ? Text.Get("Forum.Loading") : "";
            Experience.Value = data == null ? 0 : data.Next <= data.Start ? 1 : (data.Points - data.Start) / (double)(data.Next - data.Start);
            Experience.Amount = data == null ? "" : data.Next == 0 ? data.Points.ToString() : data.Points + "/" + data.Next;
            System.Windows.Automation.AutomationProperties.SetName(Experience, data == null ? "" : data.Next == 0
                ? Text.Format("Community.Max", data.Points) : Text.Format("Community.Progress", data.Points, data.Next));
            Streak.Text = data == null ? "" : Text.Format("Community.Streak", data.Streak);
        }

        private void Shelf_Click(object sender, RoutedEventArgs e)
        {
            var state = FriendService.State;
            if (state == FriendsState.Online || state == FriendsState.Connecting)
                ForumRequested?.Invoke(this, (string)((Button)sender).Tag);
            else if (Identifier.IsVisible)
                Identifier.Focus();
            else if (Handle.IsVisible)
                Handle.Focus();
        }

        private static string Label(string key) => Text.Get("Account." + key);
        private static Visibility Show(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

        private async void VisibilityChanged(object sender, DependencyPropertyChangedEventArgs e)
        {
            _savedAsked = false;
            ShowShelves();
            if (IsVisible)
            {
                if (!_busy && _mode == "login" && FirstForm != "login")
                    Turn(() =>
                    {
                        _mode = FirstForm;
                        Draw();
                    });
                if (!_busy) await RunAsync("me");
            }
            else
            {
                StopConfirm();
                Turn(() =>
                {
                    ClearForm();
                    Draw();
                });
            }
        }

        private void StopConfirm()
        {
            _clock.Stop();
            FriendsMotion.ChangeContent(AllDevices, Label("logout_all"));
        }

        /// <summary>Shows the seconds left until another code can be requested.</summary>
        private void ShowResend()
        {
            int left = (int)Math.Ceiling((_resendAt - DateTime.UtcNow).TotalSeconds);
            // The seconds change at once, the switch between the two texts is animated.
            bool animate = left > 0 != _counting && !_turned;
            _counting = left > 0;
            foreach (var button in new[] { ResetSend, NewSend })
            {
                FriendsMotion.ChangeContent(button, left > 0 ? Text.Format("Account.resend_in", left) : Label("send_code"), animate);
                FriendsMotion.Enable(button, left <= 0);
            }
            if (left > 0) _resend.Start();
            else _resend.Stop();
        }

        /// <summary>Shows a line below the form, or closes it for an empty text.</summary>
        private void ShowState(string text)
        {
            _waiting.Stop();
            bool shown = text.Length > 0;
            if (!shown && !_turned)
            {
                StateLine.Set(false);
                return;
            }
            if (StateLine.IsOpen && !_turned)
                Motion.Resize(State, () => Motion.ChangeText(State, text));
            else
                State.Text = text;
            StateLine.Set(shown, !_turned);
        }

        /// <summary>Runs a change that ends with <see cref="Draw"/>. A new form fades in over the old one while the card follows its height.</summary>
        private void Turn(Action change)
        {
            string before = _view;
            int depth = _formDepth;
            Body.Change(() =>
            {
                change();
                return _view != before;
            });
            if (_view != before)
                Motion.EnterPage(Fields, _formDepth != depth ? Math.Sign(_formDepth - depth) : _account.HasSession ? 1 : -1, animate: IsVisible);
        }

        private void Render(string message = null) => Turn(() => Draw(message));

        private void Toggle(FrameworkElement part, bool shown) => FriendsMotion.Spread(part, shown, !_turned);

        private void SetText(TextBlock label, string text)
        {
            if (_turned)
                label.Text = text;
            else
                Motion.ChangeText(label, text);
        }

        /// <summary>The form shown first: registration until an account has been used on this computer.</summary>
        private string FirstForm => _account.HasSession || AppSettings.Get("account.used") == "1" ? "login" : "register";

        private void ClearForm()
        {
            _mode = FirstForm;
            ResetEmail.Clear();
            ResetCode.Clear();
            NewEmail.Clear();
            NewCode.Clear();
            Password.Clear();
            Confirm.Clear();
            Identifier.Clear();
            Handle.Clear();
            NewName.Clear();
            Nickname.Clear();
            NewHandle.Clear();
            CurrentPassword.Clear();
            NewPassword.Clear();
            RepeatPassword.Clear();
            DeviceList.ItemsSource = null;
            Chosen.Source = null;
            FriendsMotion.Spread(Chosen, false, false);
            _avatar = "";
        }

        private void Draw(string message = null)
        {
            bool login = _mode == "login";
            string view = (!_account.HasSession ? "guest " : _account.UserId == null ? "session " : "member ") + _mode;
            _turned = view != _view;
            _view = view;
            Guest.Visibility = Show(!_account.HasSession);
            bool profile = login && _account.UserId != null;
            Member.Visibility = Show(profile);
            RefreshFollowPrivacy();
            Session.Visibility = Show(login && _account.HasSession);
            Toggle(Retry, !profile || message == "network" || message == "unavailable");
            EditPassword.Visibility = EditEmail.Visibility = Show(profile);
            var deletion = _account.DeletionAt;
            Toggle(DeleteAccount, profile && deletion == null);
            DeletionCard.Set(profile && deletion != null, !_turned);
            if (deletion != null) SetText(DeletionState, Text.Format("Account.delete_pending", deletion.Value.ToString("yyyy-MM-dd HH:mm")));
            bool linked = !string.IsNullOrEmpty(_account.Email);
            FriendsMotion.ChangeContent(EditEmail, Label(linked ? "change_email" : "bind_email"), !_turned);
            Toggle(RemoveEmail, profile && linked);
            NoEmail.Set(profile && !linked, !_turned);
            if (linked) SetText(ProfileEmail, Label("email_label") + "   " + _account.Email);
            EmailLine.Set(linked, !_turned);
            var reset = _account.Reset;
            Toggle(RequestReset, profile && reset == null);
            ResetCard.Set(profile && reset != null, !_turned);
            if (reset != null) Toggle(OpenReset, reset.Ready && reset.Current);
            if (reset != null)
            {
                bool open = reset.Ready && reset.Current;
                SetText(ResetState, Text.Format("Account.device_reset_" + (open ? "ready" : reset.Current ? "pending" : "other"),
                    (open ? reset.ClosesAt : reset.ReadyAt).ToString("yyyy-MM-dd HH:mm")));
            }
            SetText(Profile, _account.Nickname ?? "");
            SetText(ProfileId, Label("handle_label") + "   " + _account.Handle);
            Created.Visibility = Show(_account.CreatedAt.HasValue);
            Created.Text = Label("created") + "   " + _account.CreatedAt?.ToString("yyyy-MM-dd");
            Toggle(DefaultAvatar, !string.IsNullOrEmpty(_account.Avatar));
            bool rename = _mode == "rename", handle = _mode == "handle", password = _mode == "password";
            bool email = _mode == "email", remove = _mode == "email_remove", renew = _mode == "device_reset_finish", delete = _mode == "delete";
            Editor.Visibility = Show(rename || handle || password || email || remove || renew || delete);
            EditorTitle.Text = Label(delete ? "delete" : rename ? "edit_name" : handle ? "edit_id" : renew ? "device_reset_open" : remove ? "remove_email"
                : email ? (linked ? "change_email" : "bind_email") : "change_password");
            EditorNote.Text = Label(delete ? "delete_note" : email ? "email_note" : remove ? "remove_email_note" : "password_note");
            EditorNote.Visibility = Show(password || email || remove || renew || delete);
            EmailEditor.Visibility = Show(email);
            SaveEdit.Content = Label(delete ? "delete" : remove ? "remove_email" : "save");
            Nickname.Visibility = Show(rename);
            IdEditor.Visibility = Show(handle);
            CurrentPassword.Visibility = Show(handle || password || email || remove || delete);
            PasswordEditor.Visibility = Show(password || renew);
            FriendsMotion.Enable(SaveEdit, CanSaveEdit());
            Devices.Visibility = Show(_mode == "sessions");
            Identifier.Visibility = Register.Visibility = Forgot.Visibility = Show(login);
            Back.Visibility = Show(!login);
            Back.Content = Label(_mode == "register" ? "have_account" : "back");
            Repeat.Visibility = Show(!login);
            Recovery.Visibility = Show(_mode == "reset");
            Registration.Visibility = Show(_mode == "register");
            Password.Hint = Label(_mode == "reset" ? "new_password" : "password_label");
            if (Guest.Visibility == Visibility.Visible) Submit.Content = Label(_mode);
            ShowState(message == null ? "" : Label(Text.Has("Account." + message) ? message : "unavailable"));
            if (!_clock.IsEnabled) StopConfirm();
            ShowResend();
            _formDepth = login ? 0 : 1;
            _turned = false;
        }

        /// <summary>Runs the human verification; returns its token, or null after showing the reason.</summary>
        private async Task<string> VerifyAsync(string action)
        {
            string problem = await RequestAsync("captcha", new Dictionary<string, object>());
            if (problem != null)
            {
                Render(problem);
                return null;
            }
            ShowState("");
            return CaptchaWindow.Ask(Window.GetWindow(this), _account.SiteKey, action);
        }

        private async void Agreement_Click(object sender, RoutedEventArgs e) =>
            await Dialogs.Of(this).AlertAsync(Label("agreement_name"), Label("agreement_body"));

        private static bool ValidEmail(string email) => Regex.IsMatch(email.Trim(), @"^[^\s@]+@[^\s@.]+(\.[^\s@.]+)+$");

        private async void SendCode_Click(object sender, RoutedEventArgs e)
        {
            if (_busy) return;
            bool reset = sender == ResetSend;
            string mode = _mode, email = (reset ? ResetEmail : NewEmail).Text.Trim();
            if (!ValidEmail(email)) { Render("email"); return; }
            var body = new Dictionary<string, object> { ["email"] = email };
            if (reset)
            {
                body["captcha"] = await VerifyAsync("reset");
                if (body["captcha"] == null) return;
            }
            else
            {
                if (CurrentPassword.Password.Length == 0) { Render("wrong_current"); return; }
                body["password"] = CurrentPassword.Password;
            }
            string message = await RequestAsync(reset ? "reset_code" : "email_code", body);
            if (message == null) _resendAt = DateTime.UtcNow.AddSeconds(120);
            Turn(() =>
            {
                if (message == "expired" || message == "banned") ClearForm();
                if (message == "credentials")
                {
                    CurrentPassword.Clear();
                    message = "wrong_current";
                }
                Draw(message ?? (reset ? "code_requested" : "code_sent"));
            });
            if (message == null && _mode == mode) (reset ? ResetCode : NewCode).Focus();
        }

        private async void RequestReset_Click(object sender, RoutedEventArgs e)
        {
            if (_busy) return;
            StopConfirm();
            if (await Dialogs.Of(this).ConfirmAsync(Label("device_reset"), Label("device_reset_note"), Label("device_reset_start")) && _mode == "login")
                await RunAsync("device_reset");
        }

        private async void Mode_Click(object sender, RoutedEventArgs e)
        {
            if (_busy) return;
            var target = (string)((Button)sender).Tag;
            StopConfirm();
            string typed = _mode == "login" ? Identifier.Text.Trim() : "";
            Turn(() =>
            {
                ClearForm();
                _mode = target;
                if (target == "register" && Regex.IsMatch(typed, "^[a-zA-Z][a-zA-Z0-9_]{3,19}$")) Handle.Text = typed;
                if (target == "rename") Nickname.Text = _account.Nickname;
                if (target == "handle") NewHandle.Text = _account.Handle;
                Draw();
            });
            if (target == "sessions") await RunAsync("sessions");
        }

        private static bool ValidPassword(string password)
        {
            int length = password.Count(ch => !char.IsLowSurrogate(ch));
            return length >= 8 && length <= 64 && password.Any(char.IsLetter) && Regex.IsMatch(password, "[0-9]");
        }

        private void EditChanged(object sender, RoutedEventArgs e) => FriendsMotion.Enable(SaveEdit, CanSaveEdit());

        private bool CanSaveEdit()
        {
            switch (_mode)
            {
                case "rename":
                    return !string.IsNullOrWhiteSpace(Nickname.Text) && Nickname.Text.Trim() != _account.Nickname;
                case "handle":
                    return !string.IsNullOrWhiteSpace(NewHandle.Text) && CurrentPassword.Password.Length > 0
                        && !string.Equals(NewHandle.Text.Trim(), _account.Handle, StringComparison.OrdinalIgnoreCase);
                case "email":
                    return NewEmail.Text.Trim().Length > 0 && NewCode.Text.Trim().Length == 6;
                case "email_remove":
                case "delete":
                    return CurrentPassword.Password.Length > 0;
                case "device_reset_finish":
                    return NewPassword.Password.Length > 0 && RepeatPassword.Password.Length > 0;
                case "password":
                    return CurrentPassword.Password.Length > 0 && NewPassword.Password.Length > 0 && RepeatPassword.Password.Length > 0;
                default:
                    return false;
            }
        }

        private string EditProblem()
        {
            if (_mode == "rename")
            {
                string value = Nickname.Text.Trim().Normalize(NormalizationForm.FormKC);
                if (value.Length == 0 || value.Count(ch => !char.IsLowSurrogate(ch)) > 20) return "nickname";
                if (value.IndexOf(_account.Handle, StringComparison.OrdinalIgnoreCase) >= 0) return "name_private";
            }
            if (_mode == "handle")
            {
                string value = NewHandle.Text.Trim().ToLowerInvariant();
                if (!Regex.IsMatch(value, "^[a-z][a-z0-9_]{3,19}$")) return "handle";
                if (_account.Nickname.IndexOf(value, StringComparison.OrdinalIgnoreCase) >= 0) return "name_private";
            }
            if (_mode == "email" && !ValidEmail(NewEmail.Text)) return "email";
            if (_mode == "password" || _mode == "device_reset_finish")
            {
                if (NewPassword.Password != RepeatPassword.Password) return "mismatch";
                if (!ValidPassword(NewPassword.Password)) return "password";
                if (NewPassword.Password == CurrentPassword.Password) return "different";
            }
            return null;
        }

        private async Task SubmitGuestAsync()
        {
            bool register = _mode == "register";
            string handle = Handle.Text.Trim();
            if (register && !Regex.IsMatch(handle, "^[a-zA-Z][a-zA-Z0-9_]{3,19}$")) { Render("handle"); return; }
            if (register && NewName.Text.Normalize(NormalizationForm.FormKC).IndexOf(handle, StringComparison.OrdinalIgnoreCase) >= 0)
            { Render("name_private"); return; }
            if (!register && !ValidEmail(ResetEmail.Text)) { Render("email"); return; }
            if (!register && !Regex.IsMatch(ResetCode.Text.Trim(), "^[0-9]{6}$")) { Render("code"); return; }
            if (Password.Password != Confirm.Password) { Render("mismatch"); return; }
            if (!ValidPassword(Password.Password)) { Render("password"); return; }
            string token = register ? await VerifyAsync("register") : null;
            if (register && token == null) return;
            await RunAsync(_mode, token);
        }

        /// <summary>Reads the middle square of a picture in avatar size.</summary>
        internal static BitmapImage LoadAvatar(Stream stream)
        {
            var frame = BitmapFrame.Create(stream, BitmapCreateOptions.DelayCreation, BitmapCacheOption.None);
            int size = Math.Min(frame.PixelWidth, frame.PixelHeight);
            var crop = new Int32Rect((frame.PixelWidth - size) / 2, (frame.PixelHeight - size) / 2, size, size);
            stream.Position = 0;
            var image = new BitmapImage();
            image.BeginInit();
            image.CacheOption = BitmapCacheOption.OnLoad;
            image.StreamSource = stream;
            image.SourceRect = crop;
            image.DecodePixelWidth = 128;
            image.DecodePixelHeight = 128;
            image.EndInit();
            image.Freeze();
            return image;
        }

        /// <summary>The picture as Base64 JPEG, or <c>null</c> when it is too large.</summary>
        internal static string EncodeAvatar(BitmapSource image)
        {
            using (var output = new MemoryStream())
            {
                var jpeg = new JpegBitmapEncoder { QualityLevel = 82 };
                jpeg.Frames.Add(BitmapFrame.Create(image));
                jpeg.Save(output);
                return output.Length > 24576 ? null : Convert.ToBase64String(output.ToArray());
            }
        }

        private async void Choose_Click(object sender, RoutedEventArgs e)
        {
            var picker = new OpenFileDialog { Filter = "PNG / JPEG|*.png;*.jpg;*.jpeg" };
            if (_busy || picker.ShowDialog() != true) return;
            string encoded;
            try
            {
                using (var input = picker.OpenFile())
                {
                    var image = LoadAvatar(input);
                    encoded = EncodeAvatar(image);
                    if (encoded == null) { Render("avatar"); return; }
                    if (sender != ChangeAvatar)
                    {
                        _avatar = encoded;
                        Motion.Exchange(Chosen, () => Chosen.Source = image);
                        FriendsMotion.Spread(Chosen, true);
                        Render();
                        return;
                    }
                }
            }
            catch (Exception) { Render("avatar"); return; }
            await RunAsync("avatar", encoded);
        }

        private async void DefaultAvatar_Click(object sender, RoutedEventArgs e)
        {
            await RunAsync("avatar", "");
        }

        private static string DeviceName(LoginDevice device)
        {
            string platform = device.Platform == "android" ? "Android" : device.Platform == "windows" ? "Windows" : Label("device_unknown");
            return string.Join(" · ", new[] { device.Model, string.IsNullOrEmpty(device.SystemName) ? platform : device.SystemName }
                .Where(x => !string.IsNullOrEmpty(x)));
        }

        /// <summary>A line of the device list.</summary>
        private sealed class DeviceRow
        {
            public LoginDevice Device { get; set; }
            public string Name { get; set; }
            public string Time { get; set; }
        }

        private void RefreshDeviceList()
        {
            ListMotion.Change(DeviceList, _account.Devices.Select(device => new DeviceRow
            {
                Device = device,
                Name = DeviceName(device),
                Time = string.Join(" · ", new[] { Label("logged_in_at") + "   " + device.SignedInAt.ToString("yyyy-MM-dd HH:mm:ss"),
                    device.Place, string.IsNullOrEmpty(device.Version) ? null : "v" + device.Version }.Where(x => !string.IsNullOrEmpty(x)))
            }).ToArray(), row => ((DeviceRow)row).Device.Id, false);
        }

        private async void Revoke_Click(object sender, RoutedEventArgs e)
        {
            if (_busy || !(((Button)sender).Tag is LoginDevice device) || device.Current) return;
            StopConfirm();
            string details = Text.Format("Account.revoke_confirm", DeviceName(device), device.SignedInAt.ToString("yyyy-MM-dd HH:mm:ss"));
            if (await Dialogs.Of(this).ConfirmAsync(Label("revoke"), details, Label("revoke"))
                && _mode == "sessions" && _account.Devices.Contains(device))
                await RunAsync("revoke", device.Id);
        }

        private async void Action_Click(object sender, RoutedEventArgs e)
        {
            if (_busy) return;
            string action = (string)((Button)sender).Tag ?? _mode;
            if (sender == SaveEdit)
            {
                if (!CanSaveEdit()) return;
                string issue = EditProblem();
                if (issue != null) { Render(issue); return; }
            }
            if (action == "logout_all" && !_clock.IsEnabled)
            {
                _clock.Start();
                FriendsMotion.ChangeContent(AllDevices, Label("confirm_all"));
                return;
            }
            StopConfirm();
            if (action == "register" || action == "reset") await SubmitGuestAsync();
            else await RunAsync(action);
        }

        /// <summary>Sends a request with the form locked.</summary>
        private async Task<string> RequestAsync(string action, Dictionary<string, object> body)
        {
            _busy = true;
            FriendsMotion.Enable(Fields, false);
            if (StateLine.IsOpen) ShowState(Label("busy"));
            else _waiting.Start();
            try { return await _account.RequestAsync(action, body); }
            finally
            {
                _busy = false;
                _waiting.Stop();
                FriendsMotion.Enable(Fields, true);
            }
        }

        private async Task RunAsync(string action, string value = null)
        {
            if (_busy) return;
            var body = new Dictionary<string, object>();
            switch (action)
            {
                case "login":
                    body["identifier"] = Identifier.Text;
                    body["password"] = Password.Password;
                    break;
                case "register":
                    body["handle"] = Handle.Text;
                    body["nickname"] = NewName.Text;
                    body["avatar"] = _avatar;
                    body["password"] = Password.Password;
                    body["captcha"] = value;
                    break;
                case "reset":
                    body["email"] = ResetEmail.Text.Trim();
                    body["code"] = ResetCode.Text.Trim();
                    body["password"] = Password.Password;
                    break;
                case "rename":
                    body["nickname"] = Nickname.Text.Trim();
                    break;
                case "handle":
                    body["handle"] = NewHandle.Text.Trim().ToLowerInvariant();
                    body["password"] = CurrentPassword.Password;
                    break;
                case "password":
                    body["password"] = CurrentPassword.Password;
                    body["nextPassword"] = NewPassword.Password;
                    break;
                case "email":
                    body["email"] = NewEmail.Text.Trim();
                    body["code"] = NewCode.Text.Trim();
                    break;
                case "email_remove":
                case "delete":
                    body["password"] = CurrentPassword.Password;
                    break;
                case "device_reset_finish":
                    body["password"] = NewPassword.Password;
                    break;
                case "avatar":
                    body["avatar"] = value;
                    break;
                case "revoke":
                    body["sessionId"] = value;
                    break;
            }

            bool hadSession = _account.HasSession;
            string message = await RequestAsync(action, body);
            Turn(() => Finish(action, message, hadSession));
        }

        /// <summary>Shows the result of a request.</summary>
        private void Finish(string action, string message, bool hadSession)
        {
            if (_account.HasSession && AppSettings.Get("account.used") != "1")
                AppSettings.Set("account.used", "1");
            if (action == "login" && (message == "credentials" || message == "password"))
                message = FirstForm == "login" ? "credentials" : "credentials_new";
            if (message == "credentials" && (action == "password" || action == "handle" || action == "email_remove" || action == "delete"))
            {
                CurrentPassword.Clear();
                message = "wrong_current";
            }
            if (message == null && (action == "sessions" || action == "revoke"))
            {
                if (_mode == "sessions") RefreshDeviceList();
                if (action == "revoke") message = "revoked";
            }
            else if (message == null || message == "expired" || (hadSession && !_account.HasSession))
            {
                ClearForm();
                if (message == null && _account.RegionChanged) message = "region_changed";
                if (message == null && action == "rename") message = "saved";
                if (message == null && action == "email") message = "email_bound";
                if (message == null && action == "email_remove") message = "email_removed";
                if (message == null && action == "delete") message = "delete_requested";
                if (message == null && action == "delete_cancel") message = "delete_cancelled";
                if (message == null && action == "device_reset_cancel") message = "device_reset_cancelled";
                if (message == null && (action == "password" || action == "device_reset_finish")) message = "password_changed";
                if (message == null && (action == "handle" || action == "avatar")) message = "updated";
            }
            if (_shownAvatar != (_account.Avatar ?? ""))
            {
                _shownAvatar = _account.Avatar ?? "";
                BitmapImage picture = null;
                if (_shownAvatar.Length > 0)
                {
                    try
                    {
                        using (var input = new MemoryStream(Convert.FromBase64String(_shownAvatar))) picture = LoadAvatar(input);
                    }
                    catch (Exception) { picture = null; }
                }
                FriendsMotion.ChangePicture(Avatar, picture);
            }
            Draw(message);
        }
    }
}
