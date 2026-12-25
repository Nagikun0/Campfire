using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using Campfire.Controls;
using Campfire.Online;
using Campfire.Themes;
using Microsoft.Web.WebView2.Core;

namespace Campfire.Pages
{
    /// <summary>Shows the Cloudflare Turnstile check and returns its one-time token.</summary>
    public partial class CaptchaWindow : Window
    {
        private const string RuntimePage = "https://developer.microsoft.com/microsoft-edge/webview2/";
        private static Task<CoreWebView2Environment> _environment;

        private readonly string _siteKey, _action;
        private readonly string _page = OnlineService.BaseUrl + "/";
        private CoreWebView2Controller _view;
        private bool _loading, _closed;
        private string _token;

        private CaptchaWindow(string siteKey, string action)
        {
            _siteKey = siteKey;
            _action = action;
            InitializeComponent();
            SourceInitialized += async (sender, args) => await LoadAsync();
            Closed += (sender, args) =>
            {
                _closed = true;
                _view?.Close();
            };
        }

        /// <summary>Shows the check above <paramref name="owner"/>; returns null when it is cancelled.</summary>
        public static string Ask(Window owner, string siteKey, string action)
        {
            if (!Regex.IsMatch(siteKey, @"^[\w-]+$")) return null;
            var window = new CaptchaWindow(siteKey, action) { Owner = owner };
            window.Resources.MergedDictionaries.Add(owner.Resources);
            window.ShowDialog();
            return window._token;
        }

        private static async Task<CoreWebView2Environment> CreateEnvironmentAsync()
        {
            string folder = Path.Combine(AppSettings.DataDirectory, "WebView2");
            string architecture = RuntimeInformation.ProcessArchitecture.ToString();
            string loader = Path.Combine(folder, architecture);
            Directory.CreateDirectory(loader);
            using (var source = typeof(CaptchaWindow).Assembly.GetManifestResourceStream("Campfire.WebView2Loader." + architecture + ".dll"))
            using (var target = File.Create(Path.Combine(loader, "WebView2Loader.dll")))
                source.CopyTo(target);
            CoreWebView2Environment.SetLoaderDllFolderPath(loader);
            return await CoreWebView2Environment.CreateAsync(null, Path.Combine(folder, "Data"));
        }

        private async Task LoadAsync()
        {
            if (_loading) return;
            _loading = true;
            Motion.ChangeText(Summary, Localization.Text.Get("Account.captcha_summary"));
            FriendsMotion.Spread(Install, false);
            _view?.Close();
            _view = null;
            try
            {
                if (_environment == null || _environment.IsFaulted) _environment = CreateEnvironmentAsync();
                var environment = await _environment;
                if (_closed) return;
                var options = environment.CreateCoreWebView2ControllerOptions();
                options.IsInPrivateModeEnabled = true;
                var view = await environment.CreateCoreWebView2ControllerAsync(new WindowInteropHelper(this).Handle, options);
                if (_closed)
                {
                    view.Close();
                    return;
                }
                _view = view;
                var color = ((SolidColorBrush)FindResource("BrushSurface")).Color;
                view.DefaultBackgroundColor = System.Drawing.Color.FromArgb(color.R, color.G, color.B);
                Place();
                Prepare(environment, view.CoreWebView2);
            }
            catch (WebView2RuntimeNotFoundException)
            {
                Motion.ChangeText(Summary, Localization.Text.Get("Account.captcha_runtime"));
                FriendsMotion.Spread(Install, true);
            }
            catch (Exception e) when (e is COMException || e is IOException || e is UnauthorizedAccessException || e is InvalidOperationException
                || e is DllNotFoundException || e is BadImageFormatException)
            {
                Failed();
            }
            finally { _loading = false; }
        }

        private void Prepare(CoreWebView2Environment environment, CoreWebView2 web)
        {
            web.Settings.AreDevToolsEnabled = false;
            web.Settings.AreDefaultContextMenusEnabled = false;
            web.Settings.AreHostObjectsAllowed = false;
            web.Settings.IsStatusBarEnabled = false;
            web.AddWebResourceRequestedFilter(_page, CoreWebView2WebResourceContext.Document);
            web.WebResourceRequested += (sender, args) =>
            {
                var content = new MemoryStream(Encoding.UTF8.GetBytes(Html()));
                args.Response = environment.CreateWebResourceResponse(content, 200, "OK", "Content-Type: text/html; charset=utf-8");
            };
            web.NavigationStarting += (sender, args) => args.Cancel = args.Uri != _page;
            web.NewWindowRequested += (sender, args) =>
            {
                args.Handled = true;
                if (args.Uri.StartsWith("https://www.cloudflare.com/", StringComparison.Ordinal)) Browser.Open(args.Uri);
            };
            web.WebMessageReceived += (sender, args) =>
            {
                if (args.Source != _page) return;
                string message = args.TryGetWebMessageAsString();
                if (!message.StartsWith("token:", StringComparison.Ordinal))
                {
                    Failed();
                    return;
                }
                _token = message.Substring(6);
                Dispatcher.BeginInvoke(new Action(Close));
            };
            web.Navigate(_page);
        }

        private string Html() => @"<!DOCTYPE html>
<html><head>
<meta name=""viewport"" content=""width=device-width,initial-scale=1"">
<style>html,body{margin:0;padding:0;background:transparent;overflow:hidden}body{padding-top:4px;text-align:center}#w{display:inline-block;width:100%}</style>
</head><body><div id=""w""></div>
<script>
const send = text => window.chrome.webview.postMessage(text);
function ready(){
  turnstile.render('#w',{
    sitekey:'" + _siteKey + @"',
    action:'" + _action + @"',
    theme:'" + (ThemeManager.IsDark ? "dark" : "light") + @"',
    size:'flexible',
    callback:token => send('token:' + token),
    'error-callback':() => { send('error'); return true },
    'timeout-callback':() => send('error'),
    'expired-callback':() => turnstile.reset()
  });
}
</script>
<script src=""https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=ready"" onerror=""send('error')"" async defer></script>
</body></html>";

        private void Failed() => Motion.ChangeText(Summary, Localization.Text.Get("Account.captcha_error"));

        /// <summary>Fits the web view into the reserved area.</summary>
        private void Place()
        {
            UpdateLayout();
            var scale = PresentationSource.FromVisual(this).CompositionTarget.TransformToDevice;
            var corner = scale.Transform(Surface.TranslatePoint(new Point(), this));
            var size = scale.Transform(new Vector(Surface.ActualWidth, Surface.ActualHeight));
            _view.Bounds = new System.Drawing.Rectangle((int)corner.X, (int)corner.Y, (int)size.X, (int)size.Y);
        }

        protected override void OnRenderSizeChanged(SizeChangedInfo info)
        {
            base.OnRenderSizeChanged(info);
            if (_view != null) Place();
        }

        private async void Retry_Click(object sender, RoutedEventArgs e) => await LoadAsync();

        private void Install_Click(object sender, RoutedEventArgs e)
        {
            try { Browser.Open(RuntimePage); }
            catch (Exception ex) when (ex is System.ComponentModel.Win32Exception || ex is InvalidOperationException) { }
        }

        private void Title_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
        {
            if (e.ButtonState == MouseButtonState.Pressed) DragMove();
        }
    }
}
