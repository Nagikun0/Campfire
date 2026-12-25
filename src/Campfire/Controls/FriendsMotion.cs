using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    /// <summary>Animations of the friends and account pages. Without animations the end state is applied at once.</summary>
    internal static class FriendsMotion
    {
        private static readonly IEasingFunction Fluent = Frozen(new CubicEase { EasingMode = EasingMode.EaseOut });
        private static readonly IEasingFunction Soft = Frozen(new QuadraticEase { EasingMode = EasingMode.EaseOut });
        private static readonly ConditionalWeakTable<UIElement, Width> Widths = new ConditionalWeakTable<UIElement, Width>();

        /// <summary>The key of the brush that <see cref="Paint"/> set last.</summary>
        private static readonly DependencyProperty PaintedProperty =
            DependencyProperty.RegisterAttached("Painted", typeof(string), typeof(FriendsMotion), new PropertyMetadata(null));

        private static bool Plays(UIElement element) => Motion.Enabled && element.IsVisible;

        // ======================== Opacity ========================

        /// <summary>Fades an element from its present opacity to another; no animation stays behind.</summary>
        public static void Fade(UIElement element, double opacity, int milliseconds = 180)
        {
            double before = element.Opacity;
            element.BeginAnimation(UIElement.OpacityProperty, null);
            element.Opacity = opacity;
            if (Plays(element) && before != opacity)
                element.BeginAnimation(UIElement.OpacityProperty, Ease(before, opacity, milliseconds, Soft));
        }

        /// <summary>Fades an element in.</summary>
        public static void Appear(UIElement element, int milliseconds = 180)
        {
            if (Plays(element))
                element.BeginAnimation(UIElement.OpacityProperty, Ease(0, 1, milliseconds, Soft));
        }

        // ======================== Height and width ========================

        /// <summary><see cref="Motion.Unfold"/>; without <paramref name="animate"/> a running change ends and the state is set at once.</summary>
        public static void Unfold(FrameworkElement element, bool shown, bool animate)
        {
            if (animate)
            {
                Motion.Unfold(element, shown);
                return;
            }
            if (element.HasAnimatedProperties)
            {
                Motion.EnterPage(element, 0, false);
                element.BeginAnimation(FrameworkElement.HeightProperty, null);
                element.BeginAnimation(FrameworkElement.MarginProperty, null);
            }
            element.Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
        }

        /// <summary>Opens or closes an element by its width and side distances while it fades.</summary>
        public static void Spread(FrameworkElement element, bool shown, bool animate = true)
        {
            var state = Widths.GetOrCreateValue(element);
            bool visible = element.Visibility == Visibility.Visible;
            if (shown == (visible && !state.Closing))
            {
                if (!animate)
                    StopWidth(element, state);
                return;
            }

            double width = visible ? element.ActualWidth : 0, opacity = visible ? element.Opacity : 0;
            var margin = element.Margin;
            StopWidth(element, state);
            var open = element.Margin;
            var closed = new Thickness(0, open.Top, 0, open.Bottom);
            int run = state.Run;
            element.Visibility = Visibility.Visible;
            if (!animate || !Plays(element))
            {
                element.Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
                return;
            }

            state.Closing = !shown;
            double target = 0, rest = element.Opacity;
            if (shown)
            {
                element.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
                target = Math.Max(0, element.DesiredSize.Width - open.Left - open.Right);
            }
            int time = shown ? 240 : 180;
            var change = new DoubleAnimation(width, target, Ms(time)) { EasingFunction = Fluent };
            change.Completed += (sender, e) =>
            {
                if (state.Run != run)
                    return;
                StopWidth(element, state);
                element.Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
            };
            element.BeginAnimation(FrameworkElement.MinWidthProperty, new DoubleAnimation(0, 0, Ms(time)));
            element.BeginAnimation(FrameworkElement.WidthProperty, change);
            element.BeginAnimation(FrameworkElement.MarginProperty,
                new ThicknessAnimation(visible ? margin : closed, shown ? open : closed, Ms(time)) { EasingFunction = Fluent });
            element.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(opacity, shown ? rest : 0, Ms(shown ? 200 : 130)) { EasingFunction = Soft });
        }

        private static void StopWidth(FrameworkElement element, Width state)
        {
            state.Run++;
            state.Closing = false;
            if (!element.HasAnimatedProperties)
                return;
            element.BeginAnimation(FrameworkElement.WidthProperty, null);
            element.BeginAnimation(FrameworkElement.MinWidthProperty, null);
            element.BeginAnimation(FrameworkElement.MarginProperty, null);
            element.BeginAnimation(UIElement.OpacityProperty, null);
        }

        /// <summary>Lets the width of an element glide from <paramref name="before"/> to the size its content has now.</summary>
        public static void GlideWidth(FrameworkElement element, double before)
        {
            var state = Widths.GetOrCreateValue(element);
            if (!Plays(element) || before <= 0 || state.Closing)
                return;
            element.BeginAnimation(FrameworkElement.WidthProperty, null);
            element.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
            double after = element.DesiredSize.Width - element.Margin.Left - element.Margin.Right;
            if (Math.Abs(after - before) >= 1)
                element.BeginAnimation(FrameworkElement.WidthProperty, Ease(before, after, 200, Fluent));
        }

        /// <summary>Changes the size of a menu: its frame grows from the present size inside a holder that has the final size.</summary>
        public static void Grow(FrameworkElement frame, Action change)
        {
            var holder = VisualTreeHelper.GetParent(frame) as FrameworkElement;
            var before = frame.RenderSize;
            change();
            if (holder == null || !Plays(frame) || before.Width <= 0)
                return;
            holder.UpdateLayout();
            var after = frame.RenderSize;
            (holder.Width, holder.Height) = (holder.ActualWidth, holder.ActualHeight);
            var (across, down) = (frame.HorizontalAlignment, frame.VerticalAlignment);
            (frame.HorizontalAlignment, frame.VerticalAlignment) = (HorizontalAlignment.Left, VerticalAlignment.Top);
            var grow = Ease(before.Height, after.Height, 260, Fluent);
            grow.Completed += (sender, e) =>
            {
                holder.Width = holder.Height = double.NaN;
                (frame.HorizontalAlignment, frame.VerticalAlignment) = (across, down);
            };
            frame.BeginAnimation(FrameworkElement.WidthProperty, Ease(before.Width, after.Width, 260, Fluent));
            frame.BeginAnimation(FrameworkElement.HeightProperty, grow);
        }

        // ======================== Colors ========================

        /// <summary>
        /// Colors a part of an element with a brush of the theme, or with its own default for <c>null</c>. The color glides over
        /// from the present one.
        /// </summary>
        public static void Paint(FrameworkElement element, DependencyProperty property, string key, bool animate = true)
        {
            if ((string)element.GetValue(PaintedProperty) == (key ?? ""))
                return;
            element.SetValue(PaintedProperty, key ?? "");
            var before = ColorOf(element, property);
            void Apply()
            {
                if (key == null)
                    element.ClearValue(property);
                else
                    element.SetResourceReference(property, key);
            }
            Apply();
            if (animate && Plays(element) && before != null && ColorOf(element, property) is Color after)
                Shift(element, property, before.Value, after, Apply);
        }

        /// <summary>Enables or disables an element; the colors of the controls in it glide to the new look.</summary>
        public static void Enable(FrameworkElement scope, bool enabled)
        {
            if (scope.IsEnabled == enabled)
                return;
            if (!Plays(scope))
            {
                scope.IsEnabled = enabled;
                return;
            }
            var looks = ControlsIn(scope).Select(control => new Look(control)).ToList();
            scope.IsEnabled = enabled;
            foreach (var look in looks)
                look.Glide();
        }

        private static IEnumerable<Control> ControlsIn(DependencyObject parent)
        {
            if (parent is UIElement element && element.Visibility != Visibility.Visible)
                yield break;
            if (parent is Control control)
                yield return control;
            for (int i = 0, count = VisualTreeHelper.GetChildrenCount(parent); i < count; i++)
            {
                foreach (var found in ControlsIn(VisualTreeHelper.GetChild(parent, i)))
                    yield return found;
            }
        }

        private static Color? ColorOf(DependencyObject element, DependencyProperty property) => (element.GetValue(property) as SolidColorBrush)?.Color;

        /// <summary>Moves a color to another; a transparent end keeps the color of the other end.</summary>
        private static void Shift(FrameworkElement element, DependencyProperty property, Color from, Color to, Action done)
        {
            if (from.A == 0)
                from = Color.FromArgb(0, to.R, to.G, to.B);
            else if (to.A == 0)
                to = Color.FromArgb(0, from.R, from.G, from.B);
            if (from == to)
                return;
            var brush = new SolidColorBrush(from);
            element.SetValue(property, brush);
            var shift = new ColorAnimation(from, to, Ms(180)) { EasingFunction = Soft };
            shift.Completed += (sender, e) =>
            {
                if (ReferenceEquals(element.GetValue(property), brush))
                    done();
            };
            brush.BeginAnimation(SolidColorBrush.ColorProperty, shift);
        }

        // ======================== Texts and pictures ========================

        /// <summary>Shows a line of text that takes no space while there is nothing to say; <c>null</c> closes it.</summary>
        public static void Note(TextBlock label, string text, string brush, bool animate = true)
        {
            if (text == null)
            {
                Unfold(label, false, animate);
                return;
            }
            void Change()
            {
                label.Text = text;
                Paint(label, TextBlock.ForegroundProperty, brush, false);
            }
            if (label.Visibility != Visibility.Visible || !animate)
                Change();
            else if (label.Text != text || (string)label.GetValue(PaintedProperty) != brush)
                Motion.Resize(label, () => Motion.Exchange(label, Change));
            Unfold(label, true, animate);
        }

        /// <summary>Like <see cref="Motion.Exchange"/> for an element that may move or change its size within <paramref name="owner"/>.</summary>
        public static void Exchange(FrameworkElement element, Action change, FrameworkElement owner)
        {
            var picture = Ghost.Capture(element);
            var place = picture == null ? new Rect() : new Rect(element.TranslatePoint(new Point(), owner), element.RenderSize);
            change();
            if (picture == null || !element.IsVisible)
                return;
            Ghost.Leave(owner, picture, place, 140);
            element.BeginAnimation(UIElement.OpacityProperty, Late(0, 1, 50, 170));
        }

        /// <summary>Changes the text of a button: the old text fades out while the new one fades in, and the width follows.</summary>
        public static void ChangeContent(ContentControl control, object content, bool animate = true)
        {
            if (Equals(control.Content, content))
                return;
            var part = animate && Plays(control) ? Find<ContentPresenter>(control) : null;
            var picture = part == null ? null : Ghost.Capture(part);
            if (picture == null)
            {
                control.Content = content;
                return;
            }
            double width = control.ActualWidth;
            var place = new Rect(part.TranslatePoint(new Point(), control), part.RenderSize);
            control.Content = content;
            Ghost.Leave(control, picture, place, 140);
            part.BeginAnimation(UIElement.OpacityProperty, Late(0, 1, 50, 170));
            GlideWidth(control, width);
        }

        /// <summary>Shows another picture: it fades in over the old one; without a new one the old one fades out.</summary>
        public static void ChangePicture(Image image, ImageSource source)
        {
            var before = image.Source;
            if (before == source)
                return;
            image.Source = source;
            if (!Plays(image) || !(VisualTreeHelper.GetParent(image) is Panel panel))
                return;
            if (before != null)
            {
                var old = new Image { Source = before, Stretch = image.Stretch, IsHitTestVisible = false };
                RenderOptions.SetBitmapScalingMode(old, BitmapScalingMode.HighQuality);
                panel.Children.Insert(panel.Children.IndexOf(image) + (source == null ? 1 : 0), old);
                var leave = new DoubleAnimation(1, source == null ? 0 : 1, Ms(220)) { EasingFunction = Soft };
                leave.Completed += (sender, e) => panel.Children.Remove(old);
                old.BeginAnimation(UIElement.OpacityProperty, leave);
            }
            if (source != null)
                Appear(image, 220);
        }

        /// <summary>Takes a child out of a panel; its picture fades out above <paramref name="owner"/>.</summary>
        public static void Remove(Panel panel, FrameworkElement child, FrameworkElement owner)
        {
            var picture = Ghost.Capture(child);
            var place = picture == null ? new Rect() : new Rect(child.TranslatePoint(new Point(), owner), child.RenderSize);
            panel.Children.Remove(child);
            Ghost.Leave(owner, picture, place, 140);
        }

        /// <summary>Cuts a part out of a picture of an element with the size <paramref name="whole"/>.</summary>
        public static ImageSource Cut(BitmapSource picture, Rect part, Size whole)
        {
            double x = picture.PixelWidth / whole.Width, y = picture.PixelHeight / whole.Height;
            int left = Math.Max(0, (int)Math.Round(part.X * x)), top = Math.Max(0, (int)Math.Round(part.Y * y));
            int width = Math.Min(picture.PixelWidth - left, (int)Math.Round(part.Width * x));
            int height = Math.Min(picture.PixelHeight - top, (int)Math.Round(part.Height * y));
            return width < 1 || height < 1 ? null : new CroppedBitmap(picture, new Int32Rect(left, top, width, height));
        }

        // ======================== Rows ========================

        /// <summary>Brings the children of a panel into an order; children that are already in place are not touched.</summary>
        public static void Arrange(Panel panel, IReadOnlyList<FrameworkElement> wanted)
        {
            var children = panel.Children;
            var keep = new HashSet<UIElement>(wanted);
            for (int i = children.Count - 1; i >= 0; i--)
            {
                if (!keep.Contains(children[i]))
                    children.RemoveAt(i);
            }
            for (int i = 0; i < wanted.Count; i++)
            {
                if (i < children.Count && children[i] == wanted[i])
                    continue;
                children.Remove(wanted[i]);
                children.Insert(i, wanted[i]);
            }
        }

        /// <summary>
        /// Shows rows that stay the same elements in another order, with <see cref="ListMotion.Change(Panel, Action, bool)"/>. The
        /// rows carry their <see cref="ListMotion.KeyProperty"/>.
        /// </summary>
        public static void Reorder(Panel panel, IReadOnlyList<FrameworkElement> wanted, bool animate = true, bool glide = true)
        {
            if (panel.Children.Count == wanted.Count && wanted.Select((row, i) => panel.Children[i] == row).All(same => same))
                return;
            void Rebuild()
            {
                foreach (var row in wanted)
                    row.ClearValue(UIElement.RenderTransformProperty);
                Arrange(panel, wanted);
            }
            if (animate)
                ListMotion.Change(panel, Rebuild, glide);
            else
                Rebuild();
        }

        /// <summary>Lets a row glide to its place from a point <paramref name="offset"/> below it.</summary>
        public static void GlideFrom(FrameworkElement row, double offset)
        {
            if (Math.Abs(offset) < 0.5)
            {
                row.ClearValue(UIElement.RenderTransformProperty);
                return;
            }
            var shift = new TranslateTransform();
            row.RenderTransform = shift;
            shift.BeginAnimation(TranslateTransform.YProperty, Ease(offset, 0, 280, Fluent));
        }

        // ======================== Helpers ========================

        public static T Find<T>(DependencyObject parent) where T : DependencyObject
        {
            for (int i = 0, count = VisualTreeHelper.GetChildrenCount(parent); i < count; i++)
            {
                var child = VisualTreeHelper.GetChild(parent, i);
                if ((child as T ?? Find<T>(child)) is T found)
                    return found;
            }
            return null;
        }

        /// <summary>An animation whose end value is the resting value of the property.</summary>
        internal static DoubleAnimation Ease(double from, double to, int milliseconds, IEasingFunction easing) =>
            new DoubleAnimation(from, to, Ms(milliseconds)) { EasingFunction = easing, FillBehavior = FillBehavior.Stop };

        /// <summary>Like <see cref="Ease"/>, with a wait at the start value.</summary>
        internal static DoubleAnimationUsingKeyFrames Late(double from, double to, int delay, int milliseconds)
        {
            var animation = new DoubleAnimationUsingKeyFrames { FillBehavior = FillBehavior.Stop };
            animation.KeyFrames.Add(new DiscreteDoubleKeyFrame(from, KeyTime.FromTimeSpan(TimeSpan.Zero)));
            animation.KeyFrames.Add(new DiscreteDoubleKeyFrame(from, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(delay))));
            animation.KeyFrames.Add(new EasingDoubleKeyFrame(to, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(delay + milliseconds)), Soft));
            return animation;
        }

        internal static Duration Ms(int milliseconds) => new Duration(TimeSpan.FromMilliseconds(milliseconds));

        internal static IEasingFunction Frozen(EasingFunctionBase easing)
        {
            easing.Freeze();
            return easing;
        }

        private sealed class Width
        {
            public int Run;
            public bool Closing;
        }

        /// <summary>The colors of a control before it is enabled or disabled.</summary>
        private sealed class Look
        {
            private static readonly DependencyProperty[] Parts = { Control.ForegroundProperty, Control.BorderBrushProperty };
            private readonly Control _control;
            private readonly Color?[] _colors;
            private readonly double _opacity;

            public Look(Control control)
            {
                _control = control;
                _colors = Parts.Select(part => ColorOf(control, part)).ToArray();
                _opacity = control.Opacity;
                foreach (var part in Parts.Where(IsMoving))
                    control.ClearValue(part);
            }

            public void Glide()
            {
                for (int i = 0; i < Parts.Length; i++)
                {
                    var part = Parts[i];
                    if (_control.ReadLocalValue(part) == DependencyProperty.UnsetValue && _colors[i] is Color before && ColorOf(_control, part) is Color after)
                        Shift(_control, part, before, after, () => _control.ClearValue(part));
                }
                if (_control.Opacity != _opacity)
                    _control.BeginAnimation(UIElement.OpacityProperty, Ease(_opacity, _control.Opacity, 180, Soft));
            }

            private bool IsMoving(DependencyProperty part) => _control.ReadLocalValue(part) is SolidColorBrush brush && !brush.IsFrozen && brush.HasAnimatedProperties;
        }
    }

    /// <summary>One line of text whose changes are animated in place: the old text fades out while the new one fades in; a number can roll.</summary>
    internal sealed class LiveText : Grid
    {
        private static readonly IEasingFunction Fluent = FriendsMotion.Frozen(new CubicEase { EasingMode = EasingMode.EaseOut });
        private readonly Canvas _old = new Canvas { IsHitTestVisible = false };
        private readonly Action<TextBlock> _style;
        private TextBlock _label;
        private string _brush;

        /// <param name="brush">Key of the text color, or <c>null</c> for the inherited one.</param>
        /// <param name="style">Sets the font and place of a label.</param>
        public LiveText(string text, string brush, Action<TextBlock> style)
        {
            _style = style;
            Children.Add(_old);
            Children.Add(_label = Label(text, brush));
        }

        public string Text => _label.Text;

        /// <summary>Shows another text; <paramref name="way"/> is how far it rolls up, or down when negative.</summary>
        public void Set(string text, string brush, double way = 0)
        {
            text = text ?? "";
            if (text == _label.Text && brush == _brush)
                return;
            var before = _label;
            bool plays = Motion.Enabled && IsVisible && before.Text.Length > 0;
            var corner = VisualTreeHelper.GetOffset(before);
            double opacity = before.Opacity;
            Children.Remove(before);
            Children.Add(_label = Label(text, brush));
            if (!plays)
            {
                _old.Children.Clear();
                return;
            }

            before.Width = before.ActualWidth;
            Canvas.SetLeft(before, corner.X - before.Margin.Left);
            Canvas.SetTop(before, corner.Y - before.Margin.Top);
            _old.Children.Add(before);
            var leave = new DoubleAnimation(opacity, 0, FriendsMotion.Ms(140));
            leave.Completed += (sender, e) => _old.Children.Remove(before);
            before.BeginAnimation(OpacityProperty, leave);
            _label.BeginAnimation(OpacityProperty, FriendsMotion.Late(0, 1, way == 0 ? 50 : 0, 170));
            if (way == 0)
                return;
            var (gone, come) = (new TranslateTransform(), new TranslateTransform());
            before.RenderTransform = gone;
            _label.RenderTransform = come;
            gone.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(0, -way, FriendsMotion.Ms(240)) { EasingFunction = Fluent });
            come.BeginAnimation(TranslateTransform.YProperty, FriendsMotion.Ease(way, 0, 240, Fluent));
        }

        private TextBlock Label(string text, string brush)
        {
            _brush = brush;
            var label = new TextBlock { Text = text ?? "" };
            _style(label);
            if (brush != null)
                label.SetResourceReference(TextBlock.ForegroundProperty, brush);
            return label;
        }
    }

    /// <summary>
    /// Has the height of its content. After a jump caused by <see cref="Change"/> the height glides from the old size, and the
    /// old look fades out above the new one.
    /// </summary>
    internal sealed class GlideBox : Decorator
    {
        /// <summary>The height that is still added to the height of the content.</summary>
        private static readonly DependencyProperty RestProperty = DependencyProperty.Register("Rest", typeof(double), typeof(GlideBox),
            new FrameworkPropertyMetadata(0.0, FrameworkPropertyMetadataOptions.AffectsMeasure));
        private static readonly IEasingFunction Fluent = FriendsMotion.Frozen(new CubicEase { EasingMode = EasingMode.EaseOut });
        private readonly Image _picture = new Image { IsHitTestVisible = false, Stretch = Stretch.Fill };

        public GlideBox()
        {
            AddVisualChild(_picture);
        }

        /// <summary>Runs <paramref name="change"/>, which returns whether the content was replaced by another one.</summary>
        public void Change(Func<bool> change)
        {
            bool live = Motion.Enabled && IsVisible && ActualHeight > 0;
            var size = RenderSize;
            var before = live ? Ghost.Capture(this) : null;
            bool replaced = change();
            BeginAnimation(RestProperty, null);
            if (!live || !IsVisible)
            {
                _picture.Source = null;
                return;
            }

            UpdateLayout();
            if (replaced && before != null)
            {
                (_picture.Width, _picture.Height) = (size.Width, size.Height);
                _picture.Source = before;
                var leave = new DoubleAnimation(1, 0, FriendsMotion.Ms(140));
                leave.Completed += (sender, e) =>
                {
                    if (_picture.Source != before)
                        return;
                    _picture.Source = null;
                    _picture.BeginAnimation(OpacityProperty, null);
                    InvalidateMeasure();
                };
                _picture.BeginAnimation(OpacityProperty, leave);
                InvalidateMeasure();
            }
            double rest = size.Height - ActualHeight;
            if (Math.Abs(rest) >= 1)
                BeginAnimation(RestProperty, FriendsMotion.Ease(rest, 0, 260, Fluent));
        }

        /// <summary>Runs a change that only alters the height.</summary>
        public void Change(Action change) => Change(() =>
        {
            change();
            return false;
        });

        /// <summary>Lets the height glide from the one on screen to the one the content has now.</summary>
        public void Glide()
        {
            double before = ActualHeight;
            BeginAnimation(RestProperty, null);
            if (!Motion.Enabled || !IsVisible || before <= 0)
                return;
            UpdateLayout();
            if (Math.Abs(before - ActualHeight) >= 1)
                BeginAnimation(RestProperty, FriendsMotion.Ease(before - ActualHeight, 0, 240, Fluent));
        }

        protected override int VisualChildrenCount => base.VisualChildrenCount + 1;

        protected override Visual GetVisualChild(int index) => index < base.VisualChildrenCount ? base.GetVisualChild(index) : _picture;

        protected override Size MeasureOverride(Size constraint)
        {
            _picture.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
            if (Child == null)
                return new Size();
            Child.Measure(new Size(constraint.Width, double.PositiveInfinity));
            return new Size(Child.DesiredSize.Width, Math.Max(0, Child.DesiredSize.Height + (double)GetValue(RestProperty)));
        }

        protected override Size ArrangeOverride(Size size)
        {
            Child?.Arrange(new Rect(0, 0, size.Width, Child.DesiredSize.Height));
            _picture.Arrange(new Rect(_picture.DesiredSize));
            return size;
        }

        protected override Geometry GetLayoutClip(Size size)
        {
            return (double)GetValue(RestProperty) != 0 || _picture.Source != null
                ? new RectangleGeometry(new Rect(-20, -20, RenderSize.Width + 40, RenderSize.Height + 20)) : null;
        }
    }
}
