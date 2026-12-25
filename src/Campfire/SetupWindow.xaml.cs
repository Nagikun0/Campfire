using System;
using System.ComponentModel;
using System.Windows;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Pages;
using Campfire.Themes;

namespace Campfire
{
    /// <summary>The first page of a new Campfire, where the data location is chosen before anything is saved.</summary>
    public partial class SetupWindow : Window
    {
        private string _target;
        private bool _leaving;
        private bool _left;

        public SetupWindow()
        {
            ThemeManager.Initialize(Resources);
            InitializeComponent();
            ShowTarget(DataLocation.DefaultDirectory);
        }

        /// <summary>Whether the user went on; otherwise Campfire ends.</summary>
        public bool Confirmed { get; private set; }

        private void ShowTarget(string target)
        {
            _target = target;
            if (TxtPath.Text != target && TxtPath.Template?.FindName("PART_ContentHost", TxtPath) is FrameworkElement content)
                Motion.Exchange(content, () => TxtPath.Text = target);
            else
                TxtPath.Text = target;
            Motion.Unfold(LabError, false);
            Motion.PopIn(BtnReset, !DataLocation.SamePath(target, DataLocation.DefaultDirectory));

            long? free = DataLocation.FreeSpace(target);
            Motion.ChangeText(LabInfo, DataLocation.HasData(target) ? Text.Get("Setup.Existing")
                : free.HasValue ? Text.Format("Setup.FreeSpace", MapText.Size(free.Value))
                : "");
        }

        private void ShowError(string key)
        {
            Motion.ChangeText(LabError, Text.Get(key));
            Motion.Unfold(LabError, true);
        }

        /// <summary>The window fades and grows in.</summary>
        private void Window_Loaded(object sender, RoutedEventArgs e)
        {
            if (!Motion.Enabled)
                return;
            PanRoot.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(200))
            {
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
            });
            Scale(new DoubleAnimation(0.95, 1, TimeSpan.FromMilliseconds(320))
            {
                EasingFunction = new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.3 },
            });
        }

        /// <summary>The window fades and shrinks away, then closes.</summary>
        private void Window_Closing(object sender, CancelEventArgs e)
        {
            if (_left || !Motion.Enabled || !IsVisible)
                return;
            e.Cancel = true;
            if (_leaving)
                return;
            _leaving = true;
            PanRoot.IsHitTestVisible = false;
            var ease = new CubicEase { EasingMode = EasingMode.EaseIn };
            var fade = new DoubleAnimation(0, TimeSpan.FromMilliseconds(140)) { EasingFunction = ease };
            fade.Completed += (s, args) =>
            {
                _left = true;
                Close();
            };
            Scale(new DoubleAnimation(0.96, TimeSpan.FromMilliseconds(140)) { EasingFunction = ease });
            PanRoot.BeginAnimation(OpacityProperty, fade);
        }

        private void Scale(DoubleAnimation animation)
        {
            var scale = (ScaleTransform)PanRoot.RenderTransform;
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, animation);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, animation);
        }

        private void BtnBrowse_Click(object sender, RoutedEventArgs e)
        {
            string picked = FolderPicker.Pick(new WindowInteropHelper(this).Handle, Text.Get("Storage.PickTitle"));
            if (picked != null)
                ShowTarget(DataLocation.ToDataFolder(picked));
        }

        private void BtnReset_Click(object sender, RoutedEventArgs e)
        {
            ShowTarget(DataLocation.DefaultDirectory);
        }

        private void BtnStart_Click(object sender, RoutedEventArgs e)
        {
            if (!DataLocation.SamePath(_target, DataLocation.DefaultDirectory))
            {
                string problem = DataLocation.Check(_target, DataLocation.DefaultDirectory);
                if (problem != null)
                {
                    ShowError(problem);
                    return;
                }
                try
                {
                    DataLocation.Record(_target, null);
                }
                catch (Exception ex) when (ex is System.IO.IOException || ex is UnauthorizedAccessException)
                {
                    ShowError("Storage.Error.NotWritable");
                    return;
                }
                AppSettings.UseDataDirectory(_target);
                // Takes over the animation setting of the chosen folder.
                if (AppSettings.Get("ui.motion") == "0")
                    Motion.Enabled = false;
            }
            Confirmed = true;
            Close();
        }

        private void BtnClose_Click(object sender, RoutedEventArgs e)
        {
            Close();
        }

        private void Title_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
        {
            if (e.ButtonState == MouseButtonState.Pressed)
                DragMove();
        }
    }
}
