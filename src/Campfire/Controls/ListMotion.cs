using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    /// <summary>Animations for lists whose entries come and go. Without animations the end state is applied at once.</summary>
    internal static class ListMotion
    {
        private const int Step = 30, MostSteps = 9;
        private static readonly IEasingFunction Fluent = Frozen(new CubicEase { EasingMode = EasingMode.EaseOut });
        private static readonly IEasingFunction Soft = Frozen(new QuadraticEase { EasingMode = EasingMode.EaseOut });
        private static readonly IEasingFunction Bounce = Frozen(new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.6 });
        private static readonly ConditionalWeakTable<ScrollViewer, Scrolling> Scrolls = new ConditionalWeakTable<ScrollViewer, Scrolling>();

        /// <summary>The wait before the entry at <paramref name="index"/> of a group of new entries starts, in milliseconds.</summary>
        public static int Delay(int index) => Math.Min(index, MostSteps) * Step;

        /// <summary>Fades an entry in while it rises to its place.</summary>
        public static void Enter(FrameworkElement entry, int index = 0)
        {
            if (!Motion.Enabled)
                return;
            int delay = Delay(index);
            var shift = new TranslateTransform();
            entry.RenderTransform = shift;
            var fade = Frames(0, delay, 1, 200, Soft);
            var rise = Frames(14, delay, 0, 320, Fluent);
            fade.FillBehavior = rise.FillBehavior = FillBehavior.Stop;
            entry.BeginAnimation(UIElement.OpacityProperty, fade);
            shift.BeginAnimation(TranslateTransform.YProperty, rise);
        }

        /// <summary>Colors the area behind the first child of <paramref name="holder"/> for a moment.</summary>
        public static void Highlight(Grid holder)
        {
            if (!Motion.Enabled)
                return;
            var glow = new Border { Margin = new Thickness(-8, -6, -8, -6), CornerRadius = new CornerRadius(6), Opacity = 0, IsHitTestVisible = false };
            glow.SetResourceReference(Border.BackgroundProperty, "Brush7");
            holder.Children.Insert(0, glow);
            var shine = new DoubleAnimationUsingKeyFrames();
            shine.KeyFrames.Add(new EasingDoubleKeyFrame(1, At(260), Soft));
            shine.KeyFrames.Add(new DiscreteDoubleKeyFrame(1, At(1100)));
            shine.KeyFrames.Add(new EasingDoubleKeyFrame(0, At(1900), Soft));
            shine.Completed += (sender, e) => holder.Children.Remove(glow);
            glow.BeginAnimation(UIElement.OpacityProperty, shine);
        }

        /// <summary>Shrinks an icon a little and lets it spring back.</summary>
        public static void Pop(FrameworkElement icon)
        {
            if (!Motion.Enabled)
                return;
            if (!(icon.RenderTransform is ScaleTransform scale) || scale.IsFrozen)
            {
                icon.RenderTransformOrigin = new Point(0.5, 0.5);
                icon.RenderTransform = scale = new ScaleTransform();
            }
            var pop = new DoubleAnimationUsingKeyFrames();
            pop.KeyFrames.Add(new EasingDoubleKeyFrame(0.65, At(90), Soft));
            pop.KeyFrames.Add(new EasingDoubleKeyFrame(1, At(430), new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 1.1 }));
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, pop);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, pop);
        }

        /// <summary>Moves a label from where it is to <paramref name="top"/> while it fades to <paramref name="opacity"/>.</summary>
        public static void Slide(FrameworkElement label, double top, double opacity, Action done = null)
        {
            if (!(label.RenderTransform is TranslateTransform shift) || shift.IsFrozen)
                label.RenderTransform = shift = new TranslateTransform();
            var fade = new DoubleAnimation(opacity, TimeSpan.FromMilliseconds(180)) { EasingFunction = Soft };
            if (done != null)
                fade.Completed += (sender, e) => done();
            label.BeginAnimation(UIElement.OpacityProperty, fade);
            shift.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(top, TimeSpan.FromMilliseconds(280)) { EasingFunction = Bounce });
        }

        /// <summary>Fades an element from its present opacity to another.</summary>
        public static void Fade(UIElement element, double opacity, int milliseconds, int delay = 0)
        {
            if (Motion.Enabled)
            {
                element.BeginAnimation(UIElement.OpacityProperty,
                    new DoubleAnimation(opacity, TimeSpan.FromMilliseconds(milliseconds)) { BeginTime = TimeSpan.FromMilliseconds(delay), EasingFunction = Soft });
                return;
            }
            element.BeginAnimation(UIElement.OpacityProperty, null);
            element.Opacity = opacity;
        }

        // ======================== Changes ========================

        /// <summary>Names the entry that a row of a list shows. Two rows with equal keys show the same entry.</summary>
        public static readonly DependencyProperty KeyProperty =
            DependencyProperty.RegisterAttached("Key", typeof(object), typeof(ListMotion), new PropertyMetadata(null));

        public static void SetKey(FrameworkElement row, object value) => row.SetValue(KeyProperty, value);

        public static object GetKey(FrameworkElement row) => row.GetValue(KeyProperty);

        /// <summary>
        /// Runs <paramref name="rebuild"/>, which fills <paramref name="list"/> again. Rows that stay glide to their new places,
        /// new rows fade in one after the other, rows that are gone fade out, and the height of the list follows. Rows are
        /// matched by their <see cref="KeyProperty"/>.
        /// </summary>
        /// <param name="glide">Whether the height of the list is animated.</param>
        public static void Change(Panel list, Action rebuild, bool glide = true)
        {
            Change(list, () => list.Children.OfType<FrameworkElement>().Select(row => new KeyValuePair<object, FrameworkElement>(GetKey(row), row)), rebuild, glide);
        }

        /// <summary>Like <see cref="Change(Panel, Action, bool)"/> for a list with a template; <paramref name="key"/> names the entry of a row.</summary>
        public static void Change(ItemsControl list, IEnumerable rows, Func<object, object> key, bool glide = true)
        {
            Change(list, () => Enumerable.Range(0, list.Items.Count)
                .Select(i => new KeyValuePair<object, FrameworkElement>(key(list.Items[i]), list.ItemContainerGenerator.ContainerFromIndex(i) as FrameworkElement)),
                () => list.ItemsSource = rows, glide);
        }

        private static void Change(FrameworkElement list, Func<IEnumerable<KeyValuePair<object, FrameworkElement>>> read, Action rebuild, bool glide)
        {
            if (!Motion.Enabled || !list.IsVisible)
            {
                rebuild();
                return;
            }

            var seen = VisiblePart(list);
            var picture = Ghost.Capture(list, seen);
            double height = Motion.HeightOf(list);
            var before = new Dictionary<object, Rect>();
            foreach (var row in read())
            {
                if (row.Key != null && row.Value != null && row.Value.IsVisible)
                    before[row.Key] = PlaceOf(row.Value, list);
            }

            rebuild();
            list.BeginAnimation(FrameworkElement.HeightProperty, null);
            list.UpdateLayout();
            var rows = read().Where(row => row.Value != null && row.Value.IsVisible).ToList();
            foreach (var row in rows.Where(row => row.Value.RenderTransform is TranslateTransform))
                row.Value.RenderTransform = Transform.Identity;

            int added = 0;
            foreach (var row in rows)
            {
                if (row.Key == null || !before.TryGetValue(row.Key, out var old))
                {
                    Enter(row.Value, added++);
                    continue;
                }
                before.Remove(row.Key);
                MoveFrom(row.Value, old.TopLeft - PlaceOf(row.Value, list).TopLeft);
            }

            if (picture != null)
            {
                var gone = new List<KeyValuePair<ImageSource, Rect>>();
                foreach (var place in before.Values)
                {
                    var part = Rect.Intersect(place, seen);
                    if (!part.IsEmpty && part.Width >= 1 && part.Height >= 1 && Crop(picture, part, seen) is BitmapSource crop)
                        gone.Add(new KeyValuePair<ImageSource, Rect>(crop, part));
                }
                Ghost.Leave(list, gone, 150, glide);
            }
            if (glide)
                Motion.Glide(list, height);
        }

        /// <summary>Lets a row glide to its place from a point <paramref name="offset"/> away.</summary>
        private static void MoveFrom(FrameworkElement row, Vector offset)
        {
            if (offset.Length < 0.5)
                return;
            var shift = new TranslateTransform();
            row.RenderTransform = shift;
            shift.BeginAnimation(TranslateTransform.XProperty, Move(offset.X));
            shift.BeginAnimation(TranslateTransform.YProperty, Move(offset.Y));
        }

        private static DoubleAnimation Move(double from)
        {
            return new DoubleAnimation(from, 0, TimeSpan.FromMilliseconds(280)) { EasingFunction = Fluent, FillBehavior = FillBehavior.Stop };
        }

        private static Rect PlaceOf(FrameworkElement row, FrameworkElement list)
        {
            return row.TransformToAncestor(list).TransformBounds(new Rect(row.RenderSize));
        }

        /// <summary>The part of an element that its scroll area shows.</summary>
        private static Rect VisiblePart(FrameworkElement element)
        {
            var part = new Rect(element.RenderSize);
            for (var parent = VisualTreeHelper.GetParent(element); parent != null; parent = VisualTreeHelper.GetParent(parent))
            {
                if (parent is ScrollContentPresenter view)
                    return Rect.Intersect(part, view.TransformToDescendant(element).TransformBounds(new Rect(view.RenderSize)));
            }
            return part;
        }

        private static BitmapSource Crop(BitmapSource picture, Rect part, Rect whole)
        {
            double x = picture.PixelWidth / whole.Width, y = picture.PixelHeight / whole.Height;
            int left = (int)Math.Round((part.X - whole.X) * x), top = (int)Math.Round((part.Y - whole.Y) * y);
            int width = Math.Min(picture.PixelWidth - left, (int)Math.Round(part.Width * x));
            int height = Math.Min(picture.PixelHeight - top, (int)Math.Round(part.Height * y));
            return left < 0 || top < 0 || width < 1 || height < 1 ? null : new CroppedBitmap(picture, new Int32Rect(left, top, width, height));
        }

        // ======================== Scrolling ========================

        /// <summary>Ends a smooth scroll at the present offset.</summary>
        public static void StopScrolling(ScrollViewer scroll) => Scrolls.GetOrCreateValue(scroll).Stop?.Invoke();

        /// <summary>
        /// Scrolls smoothly to the offset that <paramref name="target"/> returns; it is asked again before every frame and
        /// receives the offset at the start. The mouse wheel, a press or another call ends the movement.
        /// </summary>
        public static void ScrollTo(ScrollViewer scroll, Func<double, double> target, int milliseconds = 360)
        {
            var state = Scrolls.GetOrCreateValue(scroll);
            state.Stop?.Invoke();
            double start = scroll.VerticalOffset;
            if (!Motion.Enabled || !scroll.IsVisible)
            {
                scroll.UpdateLayout();
                scroll.ScrollToVerticalOffset(target(start));
                return;
            }

            var watch = Stopwatch.StartNew();
            EventHandler frame = null;
            MouseWheelEventHandler wheel = (sender, e) => state.Stop?.Invoke();
            MouseButtonEventHandler press = (sender, e) => state.Stop?.Invoke();
            state.Stop = () =>
            {
                CompositionTarget.Rendering -= frame;
                scroll.PreviewMouseWheel -= wheel;
                scroll.PreviewMouseDown -= press;
                state.Stop = null;
            };
            frame = (sender, e) =>
            {
                double part = Math.Min(1, watch.Elapsed.TotalMilliseconds / milliseconds);
                double end = Math.Max(0, Math.Min(scroll.ScrollableHeight, target(start)));
                scroll.ScrollToVerticalOffset(start + (end - start) * Fluent.Ease(part));
                if (part >= 1)
                    state.Stop?.Invoke();
            };
            CompositionTarget.Rendering += frame;
            scroll.PreviewMouseWheel += wheel;
            scroll.PreviewMouseDown += press;
        }

        // ======================== Helpers ========================

        private static DoubleAnimationUsingKeyFrames Frames(double from, int delay, double to, int milliseconds, IEasingFunction easing)
        {
            var animation = new DoubleAnimationUsingKeyFrames();
            animation.KeyFrames.Add(new DiscreteDoubleKeyFrame(from, At(0)));
            animation.KeyFrames.Add(new DiscreteDoubleKeyFrame(from, At(delay)));
            animation.KeyFrames.Add(new EasingDoubleKeyFrame(to, At(delay + milliseconds), easing));
            return animation;
        }

        private static KeyTime At(int milliseconds) => KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(milliseconds));

        private static IEasingFunction Frozen(EasingFunctionBase easing)
        {
            easing.Freeze();
            return easing;
        }

        private sealed class Scrolling
        {
            public Action Stop;
        }
    }
}
