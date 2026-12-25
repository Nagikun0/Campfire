using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Threading;

namespace Campfire.Controls
{
    /// <summary>
    /// Smooth state changes for control templates. A template uses these properties in place of those with the same name, and
    /// its triggers change them; the element then goes from its present look to the new one. The new look is applied at once
    /// while animations are off or the element is not on screen.
    /// </summary>
    internal static class ThemeMotion
    {
        private const int Time = 150;
        private static readonly IEasingFunction EaseOut = CreateEase();

        private static IEasingFunction CreateEase()
        {
            var ease = new QuadraticEase { EasingMode = EasingMode.EaseOut };
            ease.Freeze();
            return ease;
        }

        private static bool OnScreen(FrameworkElement part) => Motion.Enabled && part.IsLoaded && part.IsVisible;

        // ======================== Colors ========================

        public static readonly DependencyProperty ForegroundProperty = DependencyProperty.RegisterAttached("Foreground", typeof(Brush), typeof(ThemeMotion),
            new PropertyMetadata(null, OnForegroundChanged));
        public static readonly DependencyProperty BackgroundProperty = Follow("Background", Border.BackgroundProperty);
        public static readonly DependencyProperty BorderBrushProperty = Follow("BorderBrush", Border.BorderBrushProperty);
        public static readonly DependencyProperty FillProperty = Follow("Fill", Shape.FillProperty);
        public static readonly DependencyProperty StrokeProperty = Follow("Stroke", Shape.StrokeProperty);

        public static void SetForeground(DependencyObject part, Brush value) => part.SetValue(ForegroundProperty, value);

        public static Brush GetForeground(DependencyObject part) => (Brush)part.GetValue(ForegroundProperty);

        public static void SetBackground(DependencyObject part, Brush value) => part.SetValue(BackgroundProperty, value);

        public static Brush GetBackground(DependencyObject part) => (Brush)part.GetValue(BackgroundProperty);

        public static void SetBorderBrush(DependencyObject part, Brush value) => part.SetValue(BorderBrushProperty, value);

        public static Brush GetBorderBrush(DependencyObject part) => (Brush)part.GetValue(BorderBrushProperty);

        public static void SetFill(DependencyObject part, Brush value) => part.SetValue(FillProperty, value);

        public static Brush GetFill(DependencyObject part) => (Brush)part.GetValue(FillProperty);

        public static void SetStroke(DependencyObject part, Brush value) => part.SetValue(StrokeProperty, value);

        public static Brush GetStroke(DependencyObject part) => (Brush)part.GetValue(StrokeProperty);

        /// <summary>A property whose brush is passed on to <paramref name="target"/>.</summary>
        private static DependencyProperty Follow(string name, DependencyProperty target)
        {
            return DependencyProperty.RegisterAttached(name, typeof(Brush), typeof(ThemeMotion),
                new PropertyMetadata(null, (sender, e) => FadeBrush((FrameworkElement)sender, target, (Brush)e.NewValue)));
        }

        /// <summary>Fades a brush of an element from the color it shows now; the element holds the new brush itself afterwards.</summary>
        private static void FadeBrush(FrameworkElement part, DependencyProperty target, Brush brush)
        {
            if (!OnScreen(part) || !(part.GetValue(target) is SolidColorBrush old) || !(brush is SolidColorBrush wanted) || old.Color == wanted.Color)
            {
                part.SetValue(target, brush);
                return;
            }
            part.SetValue(target, Between(old.Color, wanted.Color, fading =>
            {
                if (part.GetValue(target) == fading)
                    part.SetValue(target, brush);
            }));
        }

        /// <summary>A brush that goes from one color to another; <paramref name="done"/> receives it at the end.</summary>
        private static SolidColorBrush Between(Color from, Color to, Action<SolidColorBrush> done)
        {
            if (from.A == 0)
                from = Color.FromArgb(0, to.R, to.G, to.B);
            else if (to.A == 0)
                to = Color.FromArgb(0, from.R, from.G, from.B);
            var brush = new SolidColorBrush(from);
            var fade = new ColorAnimation(to, TimeSpan.FromMilliseconds(Time)) { EasingFunction = EaseOut };
            fade.Completed += (sender, e) => done(brush);
            brush.BeginAnimation(SolidColorBrush.ColorProperty, fade);
            return brush;
        }

        /// <summary>The brush of a content element while its color fades.</summary>
        private static readonly DependencyProperty FadingProperty = DependencyProperty.RegisterAttached("Fading", typeof(SolidColorBrush), typeof(ThemeMotion));

        /// <summary>A text takes its color from the presenter; an element inside a control takes it from the control.</summary>
        private static void OnForegroundChanged(DependencyObject sender, DependencyPropertyChangedEventArgs e)
        {
            if ((sender as ContentPresenter)?.Content is FrameworkElement content)
                FadeInherited(content, e.OldValue as SolidColorBrush, e.NewValue as SolidColorBrush);
            FadeBrush((FrameworkElement)sender, TextElement.ForegroundProperty, (Brush)e.NewValue);
        }

        /// <summary>Fades the color a content element inherits; elements with a color of their own keep it.</summary>
        private static void FadeInherited(FrameworkElement content, SolidColorBrush old, SolidColorBrush wanted)
        {
            var running = (SolidColorBrush)content.GetValue(FadingProperty);
            if (running == null && DependencyPropertyHelper.GetValueSource(content, TextElement.ForegroundProperty).BaseValueSource > BaseValueSource.Inherited)
                return;
            void Finish(SolidColorBrush fading)
            {
                if (fading == null || content.GetValue(FadingProperty) != fading)
                    return;
                content.ClearValue(FadingProperty);
                content.ClearValue(TextElement.ForegroundProperty);
            }
            old = running ?? old;
            if (!OnScreen(content) || old == null || wanted == null || old.Color == wanted.Color)
            {
                Finish(running);
                return;
            }
            var brush = Between(old.Color, wanted.Color, Finish);
            content.SetValue(FadingProperty, brush);
            content.SetValue(TextElement.ForegroundProperty, brush);
        }

        // ======================== Visibility ========================

        public static readonly DependencyProperty OpacityProperty = DependencyProperty.RegisterAttached("Opacity", typeof(double), typeof(ThemeMotion),
            new PropertyMetadata(1.0, OnOpacityChanged));

        public static void SetOpacity(DependencyObject part, double value) => part.SetValue(OpacityProperty, value);

        public static double GetOpacity(DependencyObject part) => (double)part.GetValue(OpacityProperty);

        private static void OnOpacityChanged(DependencyObject sender, DependencyPropertyChangedEventArgs e)
        {
            var part = (FrameworkElement)sender;
            if (OnScreen(part))
            {
                Motion.Fade(part, (double)e.NewValue, Time);
                return;
            }
            part.BeginAnimation(UIElement.OpacityProperty, null);
            part.Opacity = (double)e.NewValue;
        }

        /// <summary>Whether an element that starts collapsed is shown, such as the hint in an empty text box. It keeps its place in the layout while it fades.</summary>
        public static readonly DependencyProperty ShownProperty = DependencyProperty.RegisterAttached("Shown", typeof(bool), typeof(ThemeMotion),
            new PropertyMetadata(false, OnShownChanged));

        public static void SetShown(DependencyObject part, bool value) => part.SetValue(ShownProperty, value);

        public static bool GetShown(DependencyObject part) => (bool)part.GetValue(ShownProperty);

        private static void OnShownChanged(DependencyObject sender, DependencyPropertyChangedEventArgs e)
        {
            var part = (FrameworkElement)sender;
            bool shown = (bool)e.NewValue;
            bool animate = Motion.Enabled && part.IsLoaded && VisualTreeHelper.GetParent(part) is UIElement parent && parent.IsVisible;
            if (!animate)
            {
                part.BeginAnimation(UIElement.OpacityProperty, null);
                part.Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
                return;
            }
            double from = part.Visibility == Visibility.Visible ? part.Opacity : 0;
            part.Visibility = Visibility.Visible;
            var fade = new DoubleAnimation(from, shown ? 1 : 0, TimeSpan.FromMilliseconds(shown ? Time : 70)) { EasingFunction = EaseOut };
            fade.Completed += (s, args) =>
            {
                if (GetShown(part) != shown)
                    return;
                part.BeginAnimation(UIElement.OpacityProperty, null);
                if (!shown)
                    part.Visibility = Visibility.Collapsed;
            };
            part.BeginAnimation(UIElement.OpacityProperty, fade);
        }

        /// <summary>Fades an element in each time it comes into view.</summary>
        public static readonly DependencyProperty FadesInProperty = DependencyProperty.RegisterAttached("FadesIn", typeof(bool), typeof(ThemeMotion),
            new PropertyMetadata(false, (sender, e) =>
            {
                var part = (UIElement)sender;
                part.IsVisibleChanged -= FadeIn;
                if ((bool)e.NewValue)
                    part.IsVisibleChanged += FadeIn;
            }));

        public static void SetFadesIn(DependencyObject part, bool value) => part.SetValue(FadesInProperty, value);

        public static bool GetFadesIn(DependencyObject part) => (bool)part.GetValue(FadesInProperty);

        private static void FadeIn(object sender, DependencyPropertyChangedEventArgs e)
        {
            if ((bool)e.NewValue && Motion.Enabled)
                ((UIElement)sender).BeginAnimation(UIElement.OpacityProperty,
                    new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(200)) { EasingFunction = EaseOut, FillBehavior = FillBehavior.Stop });
        }

        // ======================== Content ========================

        /// <summary>Content of a presenter; the old content fades out while the new one fades in.</summary>
        public static readonly DependencyProperty ContentProperty = DependencyProperty.RegisterAttached("Content", typeof(object), typeof(ThemeMotion),
            new PropertyMetadata(null, OnContentChanged));

        /// <summary>The picture of the old content while a change is under way.</summary>
        private static readonly DependencyProperty PictureProperty = DependencyProperty.RegisterAttached("Picture", typeof(BitmapSource), typeof(ThemeMotion));

        public static void SetContent(DependencyObject part, object value) => part.SetValue(ContentProperty, value);

        public static object GetContent(DependencyObject part) => part.GetValue(ContentProperty);

        private static void OnContentChanged(DependencyObject sender, DependencyPropertyChangedEventArgs e)
        {
            var part = (ContentPresenter)sender;
            if (OnScreen(part) && part.GetValue(PictureProperty) == null && Ghost.Capture(part) is BitmapSource picture)
            {
                object before = e.OldValue;
                var place = new Rect(part.RenderSize);
                part.SetValue(PictureProperty, picture);
                // Runs before the next frame, after all changes of the content that belong together.
                part.Dispatcher.BeginInvoke(DispatcherPriority.DataBind, new Action(() =>
                {
                    part.ClearValue(PictureProperty);
                    if (Equals(before, part.Content) || !OnScreen(part))
                        return;
                    Ghost.Leave(part, picture, place, 140);
                    part.BeginAnimation(UIElement.OpacityProperty,
                        new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(200)) { EasingFunction = EaseOut, FillBehavior = FillBehavior.Stop });
                }));
            }
            part.Content = e.NewValue;
        }

        // ======================== Popups ========================

        /// <summary>Opens or closes a popup: it slides open and fades out.</summary>
        public static readonly DependencyProperty IsOpenProperty = DependencyProperty.RegisterAttached("IsOpen", typeof(bool), typeof(ThemeMotion),
            new PropertyMetadata(false, (sender, e) =>
            {
                var popup = (Popup)sender;
                bool open = (bool)e.NewValue;
                popup.PopupAnimation = !Motion.Enabled ? PopupAnimation.None : open ? PopupAnimation.Slide : PopupAnimation.Fade;
                popup.IsOpen = open;
            }));

        public static void SetIsOpen(DependencyObject popup, bool value) => popup.SetValue(IsOpenProperty, value);

        public static bool GetIsOpen(DependencyObject popup) => (bool)popup.GetValue(IsOpenProperty);
    }
}
