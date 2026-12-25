using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;

namespace Campfire.Controls
{
    /// <summary>
    /// Shared animations. A page arrives card by card: each card drops in from slightly above and settles with a
    /// small bounce, a moment after the one before. Leaving, the cards sink a little and fade. Every animation can
    /// be turned off in the settings; the end state is then applied at once.
    /// </summary>
    internal static class Motion
    {
        private static readonly IEasingFunction Fluent =Frozen(new CubicEase { EasingMode = EasingMode.EaseOut });
        private static readonly IEasingFunction FluentIn = Frozen(new CubicEase { EasingMode = EasingMode.EaseIn });
        private static readonly IEasingFunction Soft = Frozen(new QuadraticEase { EasingMode = EasingMode.EaseOut });
        private static readonly IEasingFunction Settle = Frozen(new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.6 });
        private static readonly IEasingFunction Spring = Frozen(new BackEase { EasingMode = EasingMode.EaseOut, Amplitude = 0.45 });
        private static readonly ConditionalWeakTable<UIElement, Generation> Generations = new ConditionalWeakTable<UIElement, Generation>();
        /// <summary>Elements that are still visible while they close.</summary>
        private static readonly ConditionalWeakTable<UIElement, object> Folding = new ConditionalWeakTable<UIElement, object>();
        private static readonly object Mark = new object();
        private static bool? _enabled;

        public static bool Enabled
        {
            get => _enabled ?? (_enabled = AppSettings.Get("ui.motion") != "0").Value;
            set
            {
                _enabled = value;
                AppSettings.Set("ui.motion", value ? null : "0");
            }
        }

        /// <summary>
        /// Marks a scroll area that holds a page's cards: the elements beside it, such as a button bar, arrive and
        /// leave with the cards.
        /// </summary>
        public static readonly DependencyProperty CardScrollProperty =
            DependencyProperty.RegisterAttached("CardScroll", typeof(bool), typeof(Motion), new PropertyMetadata(false));

        public static void SetCardScroll(ScrollViewer scroll, bool value) => scroll.SetValue(CardScrollProperty, value);

        public static bool GetCardScroll(ScrollViewer scroll) => (bool)scroll.GetValue(CardScrollProperty);

        // ======================== Pages ========================

        /// <summary>
        /// Shows a page. Its cards drop in one after another; a page without cards drops in as a whole.
        /// <paramref name="direction"/> is kept for elements without cards, which slide in from that side.
        /// </summary>
        public static void EnterPage(FrameworkElement page, int direction, bool animate = true)
        {
            Next(page);
            page.IsHitTestVisible = true;
            page.Visibility = Visibility.Visible;
            page.BeginAnimation(UIElement.OpacityProperty, null);
            page.Opacity = 1;
            animate &= Enabled;
            (page as IPageMotion)?.Entering(animate);
            if (!animate)
            {
                foreach (var item in Items(page) ?? new List<FrameworkElement> { page })
                    Reset(item);
                return;
            }

            var items = Items(page);
            if (items == null)
            {
                // Small things such as a title: a short slide from the side they come from.
                var shift = Translate(page);
                page.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, Ms(160)) { EasingFunction = Soft });
                shift.BeginAnimation(TranslateTransform.YProperty, null);
                shift.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(18 * direction, 0, Ms(380)) { EasingFunction = Settle });
                return;
            }

            // The cards stay hidden for two frames, then fall in.
            int generation = Current(page);
            foreach (var item in items)
            {
                item.BeginAnimation(UIElement.OpacityProperty, null);
                item.Opacity = 0;
            }
            AfterFrames(2, () =>
            {
                if (Current(page) != generation)
                    return;
                for (int i = 0; i < items.Count; i++)
                    Drop(items[i], TimeSpan.FromMilliseconds(i * 25));
            });
        }

        /// <summary>The cards of a page sink a little and fade, one shortly after another; then the page hides.</summary>
        public static void LeavePage(FrameworkElement page, int direction, bool animate = true)
        {
            int generation = Next(page);
            if (!animate || !Enabled || page.Visibility != Visibility.Visible)
            {
                page.Visibility = Visibility.Hidden;
                return;
            }
            (page as IPageMotion)?.Leaving();

            page.IsHitTestVisible = false;
            var items = Items(page);
            TimeSpan total;
            if (items == null)
            {
                page.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, Ms(90)) { EasingFunction = FluentIn });
                var shift = Translate(page);
                shift.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(-10 * direction, Ms(90)) { EasingFunction = FluentIn });
                total = TimeSpan.FromMilliseconds(90);
            }
            else
            {
                for (int i = 0; i < items.Count; i++)
                {
                    var delay = TimeSpan.FromMilliseconds(i * 15);
                    items[i].BeginAnimation(UIElement.OpacityProperty, Hold(1, 0, delay, 70, FluentIn));
                    Translate(items[i]).BeginAnimation(TranslateTransform.YProperty, Hold(0, 6, delay, 70, FluentIn));
                }
                total = TimeSpan.FromMilliseconds((items.Count - 1) * 15 + 70);
            }

            // The page itself only hides once its last card is gone.
            After(total, () =>
            {
                if (Current(page) != generation)
                    return;
                page.Visibility = Visibility.Hidden;
                page.IsHitTestVisible = true;
                page.BeginAnimation(UIElement.OpacityProperty, null);
                page.Opacity = 1;
                foreach (var item in items ?? new List<FrameworkElement> { page })
                    Reset(item);
            });
        }

        /// <summary>
        /// Switches between two parts of a page that share one place. Without <paramref name="animate"/> the switch
        /// happens at once.
        /// </summary>
        public static void Swap(FrameworkElement from, FrameworkElement to, int direction = 1, bool animate = true)
        {
            if (from == to)
                return;
            if (from != null)
                LeavePage(from, direction, animate);
            if (to != null)
                EnterPage(to, direction, animate);
        }

        // ======================== Title bar ========================

        private const int TitleOut = 100;

        /// <summary>A title bar part fades out while drifting toward the side it leaves to, then hides.</summary>
        public static void LeaveTitle(FrameworkElement part, int direction)
        {
            int generation = Next(part);
            if (!Enabled || part.Visibility != Visibility.Visible)
            {
                part.Visibility = Visibility.Hidden;
                Reset(part);
                return;
            }

            part.IsHitTestVisible = false;
            FadeTitleOut(part, direction);
            After(TimeSpan.FromMilliseconds(TitleOut + 60), () =>
            {
                if (Current(part) != generation)
                    return;
                part.Visibility = Visibility.Hidden;
                part.IsHitTestVisible = true;
                Reset(part);
            });
        }

        /// <summary>
        /// A title bar part comes in after the part it replaces has faded: it fades in and slides a short way to
        /// rest without overshooting.
        /// </summary>
        public static void EnterTitle(FrameworkElement part, int direction)
        {
            Next(part);
            part.IsHitTestVisible = true;
            part.Visibility = Visibility.Visible;
            if (!Enabled)
            {
                Reset(part);
                return;
            }
            SlideTitleIn(part, direction, TimeSpan.FromMilliseconds(TitleOut));
        }

        /// <summary>Replaces a title's text: the old text fades out, then the new text slides in.</summary>
        public static void ChangeTitle(TextBlock label, string text, int direction)
        {
            int generation = Next(label);
            if (!Enabled || label.Visibility != Visibility.Visible || !label.IsVisible)
            {
                label.Text = text;
                Reset(label);
                return;
            }

            FadeTitleOut(label, direction);
            After(TimeSpan.FromMilliseconds(TitleOut), () =>
            {
                if (Current(label) != generation)
                    return;
                label.Text = text;
                SlideTitleIn(label, direction, TimeSpan.Zero);
            });
        }

        /// <summary>Fades out within <see cref="TitleOut"/>, most of the fade in its first half.</summary>
        private static void FadeTitleOut(FrameworkElement part, int direction)
        {
            part.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, Ms(TitleOut - 20)) { EasingFunction = Soft });
            Translate(part).BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(-8 * direction, Ms(TitleOut - 20)) { EasingFunction = Soft });
        }

        private static void SlideTitleIn(FrameworkElement part, int direction, TimeSpan delay)
        {
            part.BeginAnimation(UIElement.OpacityProperty, Hold(0, 1, delay, 180, Soft));
            var shift = Translate(part);
            shift.BeginAnimation(TranslateTransform.YProperty, null);
            shift.Y = 0;
            shift.BeginAnimation(TranslateTransform.XProperty, Hold(12 * direction, 0, delay, 260, Fluent));
        }

        /// <summary>The items of a side navigation slide in from the left, one after another.</summary>
        public static void EnterNavigation(Panel navigation, bool animate = true)
        {
            int generation = Next(navigation);
            var items = navigation.Children.OfType<FrameworkElement>().Where(c => c.Visibility == Visibility.Visible).ToList();
            if (!animate || !Enabled)
            {
                items.ForEach(Reset);
                return;
            }

            // The items start moving two frames after the page appears.
            foreach (var item in items)
            {
                item.BeginAnimation(UIElement.OpacityProperty, null);
                item.Opacity = 0;
            }
            AfterFrames(2, () =>
            {
                if (Current(navigation) != generation)
                    return;
                for (int i = 0; i < items.Count; i++)
                {
                    var delay = TimeSpan.FromMilliseconds(i * 30);
                    items[i].BeginAnimation(UIElement.OpacityProperty, Hold(0, 1, delay, 100, Soft));
                    // A short glide and a longer slide that lands with a bounce, played together.
                    var (glide, land) = Layers(items[i]);
                    glide.BeginAnimation(TranslateTransform.XProperty, Hold(-5, 0, delay, 200, Fluent));
                    land.BeginAnimation(TranslateTransform.XProperty, Hold(-25, 0, delay, 300, Settle));
                }
            });
        }

        /// <summary>The items of a side navigation fade while sliding back to the left, all together.</summary>
        public static void LeaveNavigation(Panel navigation)
        {
            Next(navigation);
            if (!Enabled)
                return;
            foreach (var item in navigation.Children.OfType<FrameworkElement>().Where(c => c.Visibility == Visibility.Visible))
            {
                item.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, Ms(70)) { EasingFunction = FluentIn });
                var (glide, land) = Layers(item);
                glide.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(-8, Ms(70)) { EasingFunction = FluentIn });
                land.BeginAnimation(TranslateTransform.XProperty, null);
                land.X = 0;
            }
        }

        /// <summary>
        /// The background of a side bar grows out of the left edge. Leaving, it folds back into the edge.
        /// </summary>
        public static void EnterSideBar(FrameworkElement bar, bool animate = true)
        {
            int generation = Next(bar);
            var scale = SideScale(bar);
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
            if (!animate || !Enabled)
            {
                scale.ScaleX = 1;
                return;
            }

            scale.ScaleX = 0;
            AfterFrames(2, () =>
            {
                if (Current(bar) == generation)
                    scale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(0, 1, Ms(260)) { EasingFunction = Fluent });
            });
        }

        /// <inheritdoc cref="EnterSideBar"/>
        public static void LeaveSideBar(FrameworkElement bar)
        {
            Next(bar);
            if (Enabled)
                SideScale(bar).BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(0, Ms(70)) { EasingFunction = FluentIn });
        }

        private static ScaleTransform SideScale(FrameworkElement bar)
        {
            if (bar.RenderTransform is ScaleTransform scale && !scale.IsFrozen)
                return scale;
            bar.RenderTransformOrigin = new Point(0, 0.5);
            scale = new ScaleTransform();
            bar.RenderTransform = scale;
            return scale;
        }

        // ======================== Elements ========================

        /// <summary>Makes a collapsed element visible; it drops in like a card.</summary>
        public static void Reveal(FrameworkElement element)
        {
            if (element.Visibility == Visibility.Visible)
                return;
            element.Visibility = Visibility.Visible;
            if (Enabled)
                Drop(element, TimeSpan.Zero);
        }

        /// <summary>Shows an element with <see cref="Reveal"/>, or collapses it at once.</summary>
        public static void Show(FrameworkElement element, bool shown)
        {
            if (shown)
                Reveal(element);
            else
                element.Visibility = Visibility.Collapsed;
        }

        private const int ProgressStep = 130;
        private static readonly ConditionalWeakTable<RangeBase, ProgressAim> Aims = new ConditionalWeakTable<RangeBase, ProgressAim>();

        /// <summary>
        /// Moves a progress bar to a new value in steady steps; a value that arrives during a step is where the next one leads.
        /// Without <paramref name="animate"/> the bar shows the value at once.
        /// </summary>
        public static void Progress(RangeBase bar, double value, bool animate = true)
        {
            var aim = Aims.GetOrCreateValue(bar);
            aim.Value = value;
            if (!animate || !Enabled || value < bar.Value)
            {
                aim.Run++;
                aim.IsMoving = false;
                bar.BeginAnimation(RangeBase.ValueProperty, null);
                bar.Value = value;
            }
            else if (!aim.IsMoving && value > bar.Value)
            {
                StepProgress(bar, aim);
            }
        }

        private static void StepProgress(RangeBase bar, ProgressAim aim)
        {
            double value = aim.Value;
            int run = ++aim.Run;
            aim.IsMoving = true;
            var step = new DoubleAnimation(value, Ms(ProgressStep));
            step.Completed += (sender, e) =>
            {
                if (aim.Run != run)
                    return;
                if (aim.Value > value)
                    StepProgress(bar, aim);
                else
                    aim.IsMoving = false;
            };
            bar.BeginAnimation(RangeBase.ValueProperty, step);
        }

        /// <summary>Plays a small bounce, for example when something is selected or completed.</summary>
        public static void Pop(FrameworkElement element, double from = 0.6)
        {
            if (!Enabled)
                return;
            element.RenderTransformOrigin = new Point(0.5, 0.5);
            if (!(element.RenderTransform is ScaleTransform scale) || scale.IsFrozen)
            {
                scale = new ScaleTransform();
                element.RenderTransform = scale;
            }
            var grow = new DoubleAnimation(from, 1, Ms(360)) { EasingFunction = Spring };
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, grow);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, grow);
        }

        // ======================== Parts of a page ========================

        /// <summary>Drops an element in like a card.</summary>
        public static void Appear(FrameworkElement element)
        {
            if (Enabled)
                Drop(element, TimeSpan.Zero);
        }

        /// <summary>
        /// Replaces one pane by another in the same place: the old one drifts out to one side, the new one slides in from the
        /// other. A switch during another one goes on from where the panes are.
        /// </summary>
        public static void SwitchPane(FrameworkElement from, FrameworkElement to, int direction, bool animate = true)
        {
            int generation = Next(from);
            Next(to);
            to.IsHitTestVisible = true;
            if (!animate || !Enabled)
            {
                HidePane(from);
                to.Visibility = Visibility.Visible;
                Reset(to);
                return;
            }

            var enter = Translate(to);
            bool resting = to.Visibility != Visibility.Visible;
            var delay = TimeSpan.FromMilliseconds(resting ? 60 : 0);
            to.BeginAnimation(UIElement.OpacityProperty, Hold(resting ? 0 : to.Opacity, 1, delay, 180, Soft));
            enter.BeginAnimation(TranslateTransform.XProperty, Hold(resting ? 28 * direction : enter.X, 0, delay, 300, Fluent));
            to.Visibility = Visibility.Visible;

            from.IsHitTestVisible = false;
            Fade(from, 0, 100);
            Translate(from).BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(-16 * direction, Ms(120)) { EasingFunction = Soft });
            After(TimeSpan.FromMilliseconds(120), () =>
            {
                if (Current(from) == generation)
                    HidePane(from);
            });
        }

        private static void HidePane(FrameworkElement pane)
        {
            pane.Visibility = Visibility.Collapsed;
            pane.IsHitTestVisible = true;
            Reset(pane);
        }

        /// <summary>Opens or closes an element by its height and outer distances while it fades.</summary>
        public static void Unfold(FrameworkElement element, bool shown)
        {
            bool visible = element.Visibility == Visibility.Visible;
            if (shown == (visible && !Folding.TryGetValue(element, out _)))
                return;
            int generation = Next(element);
            double height = visible ? HeightOf(element) : 0, opacity = visible ? element.Opacity : 0;
            double rest = (double)element.GetAnimationBaseValue(UIElement.OpacityProperty);
            if (rest <= 0)
                element.Opacity = rest = 1;
            var margin = element.Margin;
            element.Visibility = Visibility.Visible;
            StopHeight(element);
            element.BeginAnimation(FrameworkElement.MarginProperty, null);
            var open = element.Margin;
            var closed = new Thickness(open.Left, 0, open.Right, 0);
            Folding.Remove(element);
            if (!shown)
                Folding.Add(element, Mark);
            void Finish()
            {
                Folding.Remove(element);
                StopHeight(element);
                element.BeginAnimation(FrameworkElement.MarginProperty, null);
                element.BeginAnimation(UIElement.OpacityProperty, null);
                if (!shown)
                    element.Visibility = Visibility.Collapsed;
            }
            if (!Enabled || !element.IsVisible)
            {
                Finish();
                return;
            }

            double target = 0;
            if (shown)
            {
                double width = (VisualTreeHelper.GetParent(element) as FrameworkElement)?.ActualWidth ?? double.PositiveInfinity;
                element.Measure(new Size(width > 0 ? width : double.PositiveInfinity, double.PositiveInfinity));
                target = Math.Max(0, element.DesiredSize.Height - open.Top - open.Bottom);
            }
            var time = Ms(shown ? 240 : 190);
            var fold = new DoubleAnimation(height, target, time) { EasingFunction = Fluent };
            fold.Completed += (sender, e) =>
            {
                if (Current(element) == generation)
                    Finish();
            };
            StartHeight(element, fold, height);
            element.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(opacity, shown ? rest : 0, Ms(shown ? 180 : 120)) { EasingFunction = Soft });
            if (open != closed)
                element.BeginAnimation(FrameworkElement.MarginProperty,
                    new ThicknessAnimation(visible ? margin : closed, shown ? open : closed, time) { EasingFunction = Fluent });
        }

        /// <summary>
        /// Runs <paramref name="change"/>, which alters what <paramref name="part"/> contains, and lets the height of the part
        /// glide to the new size.
        /// </summary>
        public static void Resize(FrameworkElement part, Action change)
        {
            double before = HeightOf(part);
            change();
            Glide(part, before);
        }

        /// <summary>The heights that animations start from until their first frame.</summary>
        private static readonly ConditionalWeakTable<UIElement, StrongBox<double>> Starts = new ConditionalWeakTable<UIElement, StrongBox<double>>();

        /// <summary>The height an element takes up now, also while it is animated.</summary>
        public static double HeightOf(FrameworkElement part)
        {
            return !double.IsNaN(part.Height) ? part.Height : Starts.TryGetValue(part, out var start) ? start.Value : part.ActualHeight;
        }

        private static void StartHeight(FrameworkElement part, AnimationTimeline change, double from)
        {
            Starts.Remove(part);
            Starts.Add(part, new StrongBox<double>(from));
            part.BeginAnimation(FrameworkElement.HeightProperty, change);
        }

        private static void StopHeight(FrameworkElement part)
        {
            Starts.Remove(part);
            part.BeginAnimation(FrameworkElement.HeightProperty, null);
        }

        /// <summary>Lets the height of an element glide from <paramref name="before"/> to the size its content has now.</summary>
        public static void Glide(FrameworkElement part, double before)
        {
            if (!Enabled || !part.IsVisible || before <= 0 || Folding.TryGetValue(part, out _))
                return;
            int generation = Next(part);
            StopHeight(part);
            part.UpdateLayout();
            double after = part.ActualHeight;
            if (Math.Abs(after - before) < 1)
                return;
            var glide = new DoubleAnimation(before, after, Ms(240)) { EasingFunction = Fluent };
            glide.Completed += (sender, e) =>
            {
                if (Current(part) == generation)
                    StopHeight(part);
            };
            StartHeight(part, glide, before);
        }

        /// <summary>
        /// Runs <paramref name="change"/>, which alters the look of <paramref name="element"/>: the old look fades out while the
        /// new one fades in.
        /// </summary>
        public static void Exchange(FrameworkElement element, Action change)
        {
            var picture = Ghost.Capture(element);
            var place = new Rect(element.RenderSize);
            change();
            if (picture == null || !element.IsVisible)
                return;
            Ghost.Leave(element, picture, place, 140);
            double rest = (double)element.GetAnimationBaseValue(UIElement.OpacityProperty);
            var fade = Hold(0, rest > 0 ? rest : 1, TimeSpan.FromMilliseconds(50), 170, Soft);
            fade.FillBehavior = rest > 0 ? FillBehavior.Stop : FillBehavior.HoldEnd;
            element.BeginAnimation(UIElement.OpacityProperty, fade);
        }

        /// <summary>Changes the text of a label with <see cref="Exchange"/>. The new text is set at once.</summary>
        public static void ChangeText(TextBlock label, string text)
        {
            text = text ?? "";
            if (label.Text != text)
                Exchange(label, () => label.Text = text);
        }

        /// <summary>Shows or hides a small element, such as a badge: it grows from its center and shrinks back.</summary>
        public static void PopIn(FrameworkElement element, bool shown)
        {
            bool visible = element.Visibility == Visibility.Visible;
            if (shown == visible && !Folding.TryGetValue(element, out _) || !shown && !visible)
                return;
            int generation = Next(element);
            Folding.Remove(element);
            element.Visibility = Visibility.Visible;
            var scale = CenterScale(element);
            if (!Enabled || !element.IsVisible)
            {
                scale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, null);
                element.BeginAnimation(UIElement.OpacityProperty, null);
                element.Opacity = 1;
                element.Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
                return;
            }
            double size = visible ? scale.ScaleX : 0.3;
            var grow = new DoubleAnimation(size, shown ? 1 : 0.3, Ms(shown ? 320 : 140)) { EasingFunction = shown ? Spring : FluentIn };
            var fade = new DoubleAnimation(visible ? element.Opacity : 0, shown ? 1 : 0, Ms(shown ? 120 : 140)) { EasingFunction = Soft };
            if (!shown)
            {
                Folding.Add(element, Mark);
                fade.Completed += (sender, e) =>
                {
                    if (Current(element) != generation)
                        return;
                    Folding.Remove(element);
                    element.Visibility = Visibility.Collapsed;
                };
            }
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, grow);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, grow);
            element.BeginAnimation(UIElement.OpacityProperty, fade);
        }

        /// <summary>Fades an element from its present opacity to another.</summary>
        public static void Fade(UIElement element, double opacity, int milliseconds)
        {
            if (Enabled)
            {
                element.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(opacity, Ms(milliseconds)) { EasingFunction = Soft });
                return;
            }
            element.BeginAnimation(UIElement.OpacityProperty, null);
            element.Opacity = opacity;
        }

        /// <summary>Scales an element around its center from its present size to another.</summary>
        public static void Scale(FrameworkElement element, double size, int milliseconds)
        {
            var scale = CenterScale(element);
            var animation = Enabled ? new DoubleAnimation(size, Ms(milliseconds)) { EasingFunction = size < 1 ? Fluent : Spring } : null;
            scale.BeginAnimation(ScaleTransform.ScaleXProperty, animation);
            scale.BeginAnimation(ScaleTransform.ScaleYProperty, animation);
            if (!Enabled)
                scale.ScaleX = scale.ScaleY = size;
        }

        /// <summary>Lets small elements grow in one shortly after another.</summary>
        public static void Cascade(IEnumerable<FrameworkElement> elements)
        {
            if (!Enabled)
                return;
            int index = 0;
            foreach (var element in elements)
            {
                var delay = TimeSpan.FromMilliseconds(30 + 22 * index++);
                var scale = CenterScale(element);
                var grow = Hold(0.5, 1, delay, 260, Spring);
                element.BeginAnimation(UIElement.OpacityProperty, Hold(0, 1, delay, 120, Soft));
                scale.BeginAnimation(ScaleTransform.ScaleXProperty, grow);
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, grow);
            }
        }

        private static ScaleTransform CenterScale(FrameworkElement element)
        {
            if (element.RenderTransform is ScaleTransform scale && !scale.IsFrozen)
                return scale;
            element.RenderTransformOrigin = new Point(0.5, 0.5);
            scale = new ScaleTransform();
            element.RenderTransform = scale;
            return scale;
        }

        /// <summary>Shows a short message in a label: it fades in while rising a little. An empty text fades the old one out.</summary>
        public static void ShowMessage(TextBlock label, string text)
        {
            if (string.IsNullOrEmpty(text) && label.Text.Length == 0)
                return;
            int generation = Next(label);
            if (!Enabled || !label.IsVisible)
            {
                label.Text = text ?? "";
                Reset(label);
                return;
            }
            if (string.IsNullOrEmpty(text))
            {
                Fade(label, 0, 120);
                After(TimeSpan.FromMilliseconds(120), () =>
                {
                    if (Current(label) != generation)
                        return;
                    label.Text = "";
                    Reset(label);
                });
                return;
            }
            bool empty = label.Text.Length == 0;
            var shift = Translate(label);
            double opacity = empty ? 0 : label.Opacity, offset = empty ? 6 : shift.Y;
            label.Text = text;
            label.BeginAnimation(UIElement.OpacityProperty, Hold(opacity, 1, TimeSpan.Zero, 160, Soft));
            shift.BeginAnimation(TranslateTransform.YProperty, Hold(offset, 0, TimeSpan.Zero, 240, Fluent));
        }

        /// <summary>Shows a spinner in the place of a button's text while <paramref name="busy"/>.</summary>
        public static void ShowBusy(FrameworkElement text, FrameworkElement spinner, bool busy)
        {
            int generation = Next(spinner);
            Fade(text, busy ? 0 : 1, 140);
            Fade(spinner, busy ? 1 : 0, 140);
            Scale(spinner, busy ? 1 : 0.6, 220);
            if (busy)
                spinner.Visibility = Visibility.Visible;
            else if (!Enabled)
                spinner.Visibility = Visibility.Collapsed;
            else
                After(TimeSpan.FromMilliseconds(140), () =>
                {
                    if (Current(spinner) == generation)
                        spinner.Visibility = Visibility.Collapsed;
                });
        }

        // ======================== Card entrance ========================

        /// <summary>
        /// Drops one element in after <paramref name="delay"/>: it starts 16 pixels high and transparent, fades in
        /// quickly and comes down with a soft landing that overshoots a little.
        /// </summary>
        private static void Drop(FrameworkElement item, TimeSpan delay)
        {
            item.BeginAnimation(UIElement.OpacityProperty, Hold(0, 1, delay, 100, Soft));
            if (!CanTranslate(item))
                return;
            // Two movements run at the same time and add up: a short glide and a longer one that lands with a
            // small bounce.
            var (glide, land) = Layers(item);
            glide.BeginAnimation(TranslateTransform.YProperty, Hold(-5, 0, delay, 250, Fluent));
            land.BeginAnimation(TranslateTransform.YProperty, Hold(-11, 0, delay, 350, Settle));
        }

        /// <summary>Holds <paramref name="from"/> during <paramref name="delay"/>, then eases to <paramref name="to"/>.</summary>
        private static AnimationTimeline Hold(double from, double to, TimeSpan delay, int milliseconds, IEasingFunction easing)
        {
            var animation = new DoubleAnimationUsingKeyFrames();
            animation.KeyFrames.Add(new DiscreteDoubleKeyFrame(from, KeyTime.FromTimeSpan(TimeSpan.Zero)));
            animation.KeyFrames.Add(new DiscreteDoubleKeyFrame(from, KeyTime.FromTimeSpan(delay)));
            animation.KeyFrames.Add(new EasingDoubleKeyFrame(to, KeyTime.FromTimeSpan(delay + TimeSpan.FromMilliseconds(milliseconds)), easing));
            return animation;
        }

        /// <summary>
        /// The cards of a page: the visible siblings of its first card, followed by whatever sits next to that
        /// column (such as a row of buttons under it). <c>null</c> when the page has no card.
        /// </summary>
        private static List<FrameworkElement> Items(FrameworkElement page)
        {
            var card = FindFirstCard(page);
            if (card == null || !(VisualTreeHelper.GetParent(card) is Panel column))
                return null;
            var items = column.Children.OfType<FrameworkElement>().Where(c => c.Visibility == Visibility.Visible).ToList();
            FrameworkElement holder = column;
            var scroll = ScrollAround(column, page);
            if (scroll != null && GetCardScroll(scroll))
                holder = scroll;
            if (VisualTreeHelper.GetParent(holder) is Panel outer)
            {
                items.AddRange(outer.Children.OfType<FrameworkElement>()
                    .Where(c => c != holder && c.Visibility == Visibility.Visible));
            }
            return items;
        }

        /// <summary>The nearest scroll area around <paramref name="element"/> inside <paramref name="page"/>, or <c>null</c>.</summary>
        private static ScrollViewer ScrollAround(DependencyObject element, DependencyObject page)
        {
            for (var parent = VisualTreeHelper.GetParent(element); parent != null && parent != page; parent = VisualTreeHelper.GetParent(parent))
            {
                if (parent is ScrollViewer scroll)
                    return scroll;
            }
            return null;
        }

        private static HeaderedContentControl FindFirstCard(DependencyObject parent)
        {
            int count = VisualTreeHelper.GetChildrenCount(parent);
            for (int i = 0; i < count; i++)
            {
                var child = VisualTreeHelper.GetChild(parent, i);
                if (child is UIElement element && element.Visibility != Visibility.Visible)
                    continue;
                if (child is HeaderedContentControl card)
                    return card;
                var found = FindFirstCard(child);
                if (found != null)
                    return found;
            }
            return null;
        }

        // ======================== Timing ========================

        /// <summary>Runs <paramref name="action"/> once <paramref name="frames"/> more frames have been drawn.</summary>
        private static void AfterFrames(int frames, Action action)
        {
            int seen = 0;
            EventHandler handler = null;
            handler = (sender, e) =>
            {
                if (++seen < frames)
                    return;
                CompositionTarget.Rendering -= handler;
                action();
            };
            CompositionTarget.Rendering += handler;
        }

        private static void After(TimeSpan delay, Action action)
        {
            var timer = new DispatcherTimer(DispatcherPriority.Background) { Interval = delay };
            timer.Tick += (sender, e) =>
            {
                timer.Stop();
                action();
            };
            timer.Start();
        }

        // ======================== Helpers ========================

        /// <summary>Elements that use their render transform for something else are only faded.</summary>
        private static bool CanTranslate(UIElement element)
        {
            return element.RenderTransform == null || element.RenderTransform == Transform.Identity
                   || element.RenderTransform is TranslateTransform || IsLayerGroup(element.RenderTransform);
        }

        private static bool IsLayerGroup(Transform transform)
        {
            return transform is TransformGroup group && !group.IsFrozen && group.Children.Count == 2
                   && group.Children[0] is TranslateTransform && group.Children[1] is TranslateTransform;
        }

        /// <summary>The element's two movement layers; their offsets add up.</summary>
        private static (TranslateTransform First, TranslateTransform Second) Layers(UIElement element)
        {
            if (IsLayerGroup(element.RenderTransform))
            {
                var children = ((TransformGroup)element.RenderTransform).Children;
                return ((TranslateTransform)children[0], (TranslateTransform)children[1]);
            }
            var first = new TranslateTransform();
            var second = new TranslateTransform();
            if (CanTranslate(element))
                element.RenderTransform = new TransformGroup { Children = { first, second } };
            return (first, second);
        }

        private static TranslateTransform Translate(UIElement element)
        {
            return Layers(element).First;
        }

        private static void Reset(UIElement element)
        {
            element.BeginAnimation(UIElement.OpacityProperty, null);
            element.Opacity = 1;
            if (!IsLayerGroup(element.RenderTransform))
                return;
            foreach (TranslateTransform shift in ((TransformGroup)element.RenderTransform).Children)
            {
                shift.BeginAnimation(TranslateTransform.XProperty, null);
                shift.BeginAnimation(TranslateTransform.YProperty, null);
                shift.X = 0;
                shift.Y = 0;
            }
        }

        private static int Next(UIElement element)
        {
            return ++Generations.GetOrCreateValue(element).Value;
        }

        private static int Current(UIElement element)
        {
            return Generations.GetOrCreateValue(element).Value;
        }

        private static Duration Ms(int milliseconds)
        {
            return new Duration(TimeSpan.FromMilliseconds(milliseconds));
        }

        private static IEasingFunction Frozen(EasingFunctionBase easing)
        {
            easing.Freeze();
            return easing;
        }

        private sealed class Generation
        {
            public int Value;
        }

        /// <summary>The value a progress bar moves to.</summary>
        private sealed class ProgressAim
        {
            public double Value;
            public int Run;
            public bool IsMoving;
        }
    }

    /// <summary>A page with parts outside its cards, such as a side bar, that move along when it enters or leaves.</summary>
    internal interface IPageMotion
    {
        /// <summary>The page is being shown; <paramref name="animate"/> is false when it appears at once.</summary>
        void Entering(bool animate);

        /// <summary>The page starts leaving; it hides once its cards are gone.</summary>
        void Leaving();
    }
}
