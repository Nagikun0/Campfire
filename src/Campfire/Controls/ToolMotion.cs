using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    /// <summary>
    /// Transitions for the contents of the tool pages. While animations are off, or while the page is hidden, arriving
    /// or leaving, a change shows at once.
    /// </summary>
    internal static class ToolMotion
    {
        private const double DimOpacity = 0.45;
        private const int VeilTime = 160, GlideTime = 240;
        private static readonly IEasingFunction Fluent = Frozen(new CubicEase { EasingMode = EasingMode.EaseOut });
        private static readonly IEasingFunction Soft = Frozen(new QuadraticEase { EasingMode = EasingMode.EaseOut });
        private static readonly ConditionalWeakTable<UIElement, Record> Records = new ConditionalWeakTable<UIElement, Record>();
        private static bool _quiet;

        /// <summary>Runs a change without animations, such as the texts of another display language.</summary>
        public static void Quietly(Action change)
        {
            bool before = _quiet;
            _quiet = true;
            try
            {
                change();
            }
            finally
            {
                _quiet = before;
            }
        }

        /// <summary>Whether a change inside <paramref name="element"/> is animated now.</summary>
        public static bool CanAnimate(FrameworkElement element) => Strength(element) > 0;

        /// <summary>How strongly the elements around <paramref name="element"/> show it; 0 when it is not animated now.</summary>
        private static double Strength(FrameworkElement element)
        {
            return element == null || !element.IsVisible ? 0 : StrengthFrom(VisualTreeHelper.GetParent(element));
        }

        private static double StrengthFrom(DependencyObject parent)
        {
            if (_quiet || !Motion.Enabled)
                return 0;
            double strength = 1;
            for (; parent != null; parent = VisualTreeHelper.GetParent(parent))
            {
                if (!(parent is UIElement holder) || holder.Opacity >= 0.99)
                    continue;
                bool dimmed = holder is ComboBox || holder is ToggleButton || Records.TryGetValue(holder, out var record) && record.IsDim;
                if (!dimmed)
                    return 0;
                strength *= holder.Opacity;
            }
            return strength;
        }

        // ======================== Texts, buttons and hints ========================

        /// <summary>Changes the text of a label; the old text fades out while the new one fades in.</summary>
        public static void SetText(TextBlock label, string text)
        {
            text = text ?? "";
            if (label.Text != text)
                Dissolve(label, () => label.Text = text, label);
        }

        /// <summary>Moves a progress bar to a new value with <see cref="Motion.Progress"/>.</summary>
        public static void SetProgress(RangeBase bar, double value) => Motion.Progress(bar, value, CanAnimate(bar));

        /// <summary>Changes the title of a card like <see cref="SetText"/>.</summary>
        public static void SetHeader(HeaderedContentControl card, string text)
        {
            if (Equals(card.Header, text))
                return;
            if (card.Template?.FindName("LabHeader", card) is TextBlock label)
                Dissolve(label, () => card.Header = text, label);
            else
                card.Header = text;
        }

        /// <summary>Enables or disables a control and changes its caption, when one is given. Colors and caption cross over.</summary>
        public static void SetState(Control control, bool enabled, object caption = null)
        {
            var holder = control as ContentControl;
            if (control.IsEnabled == enabled && (caption == null || Equals(holder?.Content, caption)))
                return;
            Switch(control, () =>
            {
                control.IsEnabled = enabled;
                if (caption != null && holder != null)
                    holder.Content = caption;
            });
        }

        /// <summary>Runs <paramref name="change"/>, which alters the caption or the state of a control.</summary>
        public static void Switch(Control control, Action change)
        {
            var holder = control as ContentControl;
            object caption = holder?.Content;
            bool enabled = control.IsEnabled;
            // These controls dim as a whole; buttons change their colors.
            bool dims = control is ToggleButton || control is ComboBox;
            var part = dims ? Presenter(control) : control;
            var old = part == null ? null : Take(part);
            double opacity = OpacityNow(control), width = control.ActualWidth;

            change();

            bool renamed = !Equals(caption, holder?.Content);
            if (dims)
            {
                if (renamed && part != null)
                    Leave(part, old, part);
                if (enabled != control.IsEnabled)
                    Blend(control, opacity);
                return;
            }
            if (!renamed && enabled == control.IsEnabled)
                return;
            if (old != null && renamed)
                control.UpdateLayout();
            Leave(control, old, !renamed ? null : Math.Abs(width - control.ActualWidth) > 0.5 ? control : Presenter(control) ?? control);
        }

        /// <summary>Runs <paramref name="change"/>, which fills a drop-down again; another selected text fades in.</summary>
        public static void Refill(ComboBox box, Action change)
        {
            var part = Presenter(box);
            var old = part == null ? null : Take(part);
            string text = box.SelectionBoxItem?.ToString() ?? "";
            change();
            if (part != null && text != (box.SelectionBoxItem?.ToString() ?? ""))
                Leave(part, old, part);
        }

        /// <summary>Changes the text and the color of a hint bar; the old bar fades out over the new one.</summary>
        /// <param name="glide">Whether the height of the bar is animated here.</param>
        public static void SetHint(ContentControl hint, TextBlock label, Style style, string text, bool glide)
        {
            if (hint.Style == style && label.Text == text)
                return;
            double before = HeightNow(hint);
            Dissolve(hint, () =>
            {
                hint.Style = style;
                label.Text = text;
            }, null);
            if (glide)
                Glide(hint, before);
        }

        /// <summary>Shows a badge with a text, or hides it when <paramref name="text"/> is <c>null</c>.</summary>
        /// <param name="fill">Changes the rest of the badge along with the text.</param>
        public static void SetBadge(FrameworkElement badge, TextBlock label, string text, Action fill = null)
        {
            void Fill()
            {
                label.Text = text;
                fill?.Invoke();
            }

            var record = Of(badge);
            bool was = badge.Visibility == Visibility.Visible && !record.IsLeaving, shown = text != null;
            record.IsLeaving = badge.Visibility == Visibility.Visible && !shown;
            bool animate = VisualTreeHelper.GetParent(badge) is UIElement parent && parent.IsVisible && StrengthFrom(parent) > 0;
            if (shown && was && animate && label.Text != text)
                Dissolve(badge, Fill, badge);
            else if (shown)
                Fill();
            Motion.PopIn(badge, shown);
            if (animate)
                return;

            badge.BeginAnimation(UIElement.OpacityProperty, null);
            badge.Opacity = 1;
            if (badge.RenderTransform is ScaleTransform scale && !scale.IsFrozen)
            {
                scale.BeginAnimation(ScaleTransform.ScaleXProperty, null);
                scale.BeginAnimation(ScaleTransform.ScaleYProperty, null);
                scale.ScaleX = scale.ScaleY = 1;
            }
            badge.Visibility = shown ? Visibility.Visible : Visibility.Collapsed;
        }

        /// <summary>Empties a text box; the old text fades out.</summary>
        public static void Clear(TextBox box)
        {
            if (box.Text.Length > 0)
                Dissolve(box, () => box.Text = "", null);
        }

        // ======================== Showing and hiding ========================

        /// <summary>Fades an element in or out. It keeps its place until it is gone.</summary>
        /// <param name="hidden">How it is hidden in the end.</param>
        public static void Show(FrameworkElement element, bool shown, Visibility hidden = Visibility.Collapsed)
        {
            var record = Of(element);
            bool visible = element.Visibility == Visibility.Visible;
            if ((visible && !record.IsLeaving) == shown)
                return;
            int run = ++record.ShowRun;
            double from = visible ? OpacityNow(element) : 0;
            record.IsLeaving = false;
            element.IsHitTestVisible = true;
            double rest = Rest(element);
            if (!(VisualTreeHelper.GetParent(element) is UIElement parent) || !parent.IsVisible || StrengthFrom(parent) <= 0)
            {
                element.BeginAnimation(UIElement.OpacityProperty, null);
                element.Visibility = shown ? Visibility.Visible : hidden;
                return;
            }
            if (shown)
            {
                element.Visibility = Visibility.Visible;
                Animate(element, from, rest, 180, FillBehavior.Stop);
                return;
            }

            record.IsLeaving = true;
            element.IsHitTestVisible = false;
            Animate(element, from, 0, 140, FillBehavior.HoldEnd, () =>
            {
                if (record.ShowRun != run)
                    return;
                record.IsLeaving = false;
                element.Visibility = hidden;
                element.BeginAnimation(UIElement.OpacityProperty, null);
                element.IsHitTestVisible = true;
            });
        }

        /// <summary>Lets a card drop in, or fades it out.</summary>
        public static void ShowCard(FrameworkElement card, bool shown)
        {
            if (shown && !_quiet && card.Visibility != Visibility.Visible)
            {
                Of(card).ShowRun++;
                Motion.Reveal(card);
            }
            else
                Show(card, shown);
        }

        /// <summary>Dims contents that are about to be replaced, and lights them again.</summary>
        public static void Dim(FrameworkElement element, bool dim)
        {
            var record = Of(element);
            if (record.IsDim == dim)
                return;
            double from = OpacityNow(element);
            record.IsDim = dim && Strength(element) > 0;
            if (Strength(element) <= 0)
                element.BeginAnimation(UIElement.OpacityProperty, null);
            else if (dim)
                Animate(element, from, DimOpacity, 160, FillBehavior.HoldEnd);
            else
                Animate(element, from, Rest(element), 200, FillBehavior.Stop);
        }

        /// <summary>Puts a loaded picture on an element; it fades in over the present background.</summary>
        public static void SetPicture(Border target, ImageSource image)
        {
            var brush = new ImageBrush(image) { Stretch = Stretch.UniformToFill };
            if (!CanAnimate(target))
            {
                target.Child = null;
                target.Background = brush;
                return;
            }
            var cover = new Border { CornerRadius = target.CornerRadius, Background = brush };
            target.Child = cover;
            Animate(cover, 0, 1, 220, FillBehavior.HoldEnd, () =>
            {
                if (target.Child != cover)
                    return;
                target.Background = brush;
                target.Child = null;
            });
        }

        // ======================== Lists and areas ========================

        /// <summary>
        /// Runs <paramref name="change"/>, which alters what the children of <paramref name="panel"/> show or which of them are
        /// visible. Children that stay glide to their places, new ones fade in, others fade out, and the height follows. A
        /// child with another key counts as a new one.
        /// </summary>
        public static void Change(Panel panel, Action change)
        {
            var record = Of(panel);
            if (record.IsChanging || Strength(panel) <= 0)
            {
                change();
                if (!record.IsChanging)
                    StopGlide(panel);
                return;
            }
            NameChildren(panel);
            double before = HeightNow(panel);
            record.IsArea = true;
            record.HeightBefore = before;
            record.IsChanging = true;
            try
            {
                Rebuild(panel, () => Entries(panel), change);
            }
            finally
            {
                record.IsChanging = false;
            }
            Glide(panel, before);
        }

        /// <summary>Like <see cref="Change"/> for a part of an area that follows its height.</summary>
        public static void ChangeRows(Panel list, Action rebuild)
        {
            if (Strength(list) <= 0)
            {
                rebuild();
                return;
            }
            NameChildren(list);
            Rebuild(list, () => Entries(list), rebuild);
        }

        private static IEnumerable<KeyValuePair<object, FrameworkElement>> Entries(Panel panel)
        {
            return panel.Children.OfType<FrameworkElement>().Select(child => new KeyValuePair<object, FrameworkElement>(ListMotion.GetKey(child), child));
        }

        /// <summary>
        /// Runs <paramref name="rebuild"/> and moves the entries from their places on screen to the new ones; new entries fade
        /// in and a picture of the others fades out. Several changes within one frame count as one.
        /// </summary>
        private static void Rebuild(FrameworkElement list, Func<IEnumerable<KeyValuePair<object, FrameworkElement>>> read, Action rebuild)
        {
            var record = Of(list);
            var scene = record.Scene;
            if (scene == null)
            {
                var seen = VisiblePart(list);
                scene = new Scene { Seen = seen, Picture = Ghost.Capture(list, seen) };
                foreach (var row in read().Where(row => row.Key != null && row.Value != null && row.Value.IsVisible))
                    scene.Places[row.Key] = PlaceOf(row.Value, list);
                record.Scene = scene;
                AfterFrame(() =>
                {
                    if (record.Scene == scene)
                        record.Scene = null;
                });
            }

            rebuild();
            scene.Left?.Remove();
            scene.Left = null;
            if (!list.IsVisible)
                return;
            var rows = read().Where(row => row.Value != null && row.Value.IsVisible).ToList();
            foreach (var row in rows.Where(row => row.Value.RenderTransform is TranslateTransform))
                row.Value.RenderTransform = Transform.Identity;
            list.UpdateLayout();

            var gone = new Dictionary<object, Rect>(scene.Places);
            int added = 0;
            foreach (var row in rows)
            {
                if (row.Key == null || !gone.TryGetValue(row.Key, out var old))
                {
                    ListMotion.Enter(row.Value, added++);
                    continue;
                }
                gone.Remove(row.Key);
                MoveFrom(row.Value, old.TopLeft - PlaceOf(row.Value, list).TopLeft);
            }

            var parts = gone.Values.Select(place => Rect.Intersect(place, scene.Seen)).Where(part => !part.IsEmpty && part.Width >= 1 && part.Height >= 1).ToList();
            if (scene.Picture == null || parts.Count == 0 || !(AdornerLayer.GetAdornerLayer(list) is AdornerLayer layer))
                return;
            var shape = new GeometryGroup { FillRule = FillRule.Nonzero };
            foreach (var part in parts)
                shape.Children.Add(new RectangleGeometry(part));
            var drawing = new DrawingGroup { ClipGeometry = shape };
            drawing.Children.Add(new ImageDrawing(scene.Picture, scene.Seen));
            var picture = new DrawingImage(drawing);
            picture.Freeze();
            scene.Left = new Veil(list, layer, new Look { Picture = picture, Strength = Strength(list) }, drawing.Bounds);
            scene.Left.Start(() => { });
        }

        private static void MoveFrom(FrameworkElement row, Vector offset)
        {
            if (offset.Length < 0.5)
                return;
            var shift = new TranslateTransform();
            row.RenderTransform = shift;
            DoubleAnimation Move(double from) => new DoubleAnimation(from, 0, TimeSpan.FromMilliseconds(GlideTime)) { EasingFunction = Fluent, FillBehavior = FillBehavior.Stop };
            shift.BeginAnimation(TranslateTransform.XProperty, Move(offset.X));
            shift.BeginAnimation(TranslateTransform.YProperty, Move(offset.Y));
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

        /// <summary>Children without a key stand for themselves.</summary>
        private static void NameChildren(Panel panel)
        {
            foreach (var child in panel.Children.OfType<FrameworkElement>().Where(child => ListMotion.GetKey(child) == null))
                ListMotion.SetKey(child, child);
        }

        /// <summary>Gives a list with a template new rows.</summary>
        /// <param name="name">Names the entry a row shows.</param>
        /// <param name="look">Tells whether an entry looks different than before.</param>
        /// <param name="glide">Whether the height of the list is animated here.</param>
        /// <param name="parts">The parts of the template that cross over when the look of an entry changes.</param>
        public static void SetRows(ItemsControl list, IReadOnlyList<object> rows, Func<object, string> name, Func<object, string> look,
            bool glide, params string[] parts)
        {
            var old = list.Items.OfType<object>().ToList();
            string Full(object row) => name(row) + "\n" + look(row);
            if (Strength(list) <= 0 || old.Select(Full).SequenceEqual(rows.Select(Full)))
            {
                list.ItemsSource = rows;
                return;
            }

            double height = HeightNow(list);
            var keys = new Dictionary<object, string>();
            var before = Name(old, name, keys);
            var after = Name(rows, name, keys);
            var pictures = new List<(object Row, string Part, Look Look)>();
            foreach (var pair in before.Where(pair => after.TryGetValue(pair.Key, out var row) && look(row) != look(pair.Value)))
                pictures.AddRange(parts.Select(part => (after[pair.Key], part, Part(list, pair.Value, part) is FrameworkElement shown ? Take(shown) : null)));

            Rebuild(list, () => Enumerable.Range(0, list.Items.Count).Select(i => new KeyValuePair<object, FrameworkElement>(
                keys[list.Items[i]], list.ItemContainerGenerator.ContainerFromIndex(i) as FrameworkElement)), () => list.ItemsSource = rows);
            foreach (var picture in pictures)
            {
                if (!(Part(list, picture.Row, picture.Part) is FrameworkElement part))
                    continue;
                Leave(part, picture.Look, part);
                if (picture.Look != null && !(part is TextBlock))
                    Motion.Pop(part, 0.75);
            }
            if (glide)
                Glide(list, height);
        }

        /// <summary>The element inside the row of <paramref name="row"/> that the template calls <paramref name="part"/>.</summary>
        public static FrameworkElement Part(ItemsControl list, object row, string part)
        {
            return list.ItemContainerGenerator.ContainerFromItem(row) is ContentPresenter holder && holder.ContentTemplate != null
                   && VisualTreeHelper.GetChildrenCount(holder) > 0
                ? holder.ContentTemplate.FindName(part, holder) as FrameworkElement
                : null;
        }

        /// <summary>Gives every row a name of its own; equal names are counted.</summary>
        private static Dictionary<string, object> Name(IEnumerable<object> rows, Func<object, string> name, Dictionary<object, string> keys)
        {
            var result = new Dictionary<string, object>();
            foreach (var row in rows)
            {
                string key = name(row);
                for (int i = 2; result.ContainsKey(key); i++)
                    key = name(row) + "\n" + i;
                result[key] = row;
                keys[row] = key;
            }
            return result;
        }

        /// <summary>How much of an area is still hidden while its height grows.</summary>
        public static double Hidden(FrameworkElement part)
        {
            return Records.TryGetValue(part, out var record) && record.IsGliding ? Math.Max(0, record.GlideEnd - HeightNow(part)) : 0;
        }

        /// <summary>Lets the height of an element follow from <paramref name="before"/> to the size its content has now.</summary>
        private static void Glide(FrameworkElement part, double before)
        {
            var record = Of(part);
            StopGlide(part);
            if (Strength(part) <= 0)
                return;
            part.UpdateLayout();
            // Only the part of the way that the scroll area shows is animated.
            double after = part.ActualHeight, limit = ShownHeight(part);
            double start = Math.Min(before, limit), end = Math.Min(after, limit);
            if (limit <= 0 || Math.Abs(start - end) < 1)
                return;
            int run = record.GlideRun;
            record.IsGliding = true;
            record.GlideStart = start;
            record.GlideEnd = after;
            var glide = new DoubleAnimation(start, end, TimeSpan.FromMilliseconds(GlideTime)) { EasingFunction = Fluent };
            glide.Completed += (sender, e) =>
            {
                if (record.GlideRun == run)
                    StopGlide(part);
            };
            part.BeginAnimation(FrameworkElement.HeightProperty, glide);
        }

        private static void StopGlide(FrameworkElement part)
        {
            var record = Of(part);
            record.GlideRun++;
            if (!record.IsGliding)
                return;
            record.IsGliding = false;
            part.BeginAnimation(FrameworkElement.HeightProperty, null);
        }

        /// <summary>
        /// The height an element takes up now; before the first frame of its animation, the height that starts from. The
        /// actual height counts the content that is cut off as well.
        /// </summary>
        private static double HeightNow(FrameworkElement part)
        {
            var record = Of(part);
            return !record.IsGliding ? part.ActualHeight : double.IsNaN(part.Height) ? record.GlideStart : part.Height;
        }

        /// <summary>How much of the height of an element fits above the lower edge of its scroll area, with a little to spare.</summary>
        private static double ShownHeight(FrameworkElement part)
        {
            for (var parent = VisualTreeHelper.GetParent(part); parent != null; parent = VisualTreeHelper.GetParent(parent))
            {
                if (parent is ScrollContentPresenter view)
                    return view.TransformToDescendant(part) is GeneralTransform place
                        ? place.TransformBounds(new Rect(view.RenderSize)).Bottom + 40
                        : double.PositiveInfinity;
            }
            return double.PositiveInfinity;
        }

        // ======================== Crossing over ========================

        /// <summary>
        /// Runs <paramref name="change"/>; the look before it fades out over <paramref name="element"/> while
        /// <paramref name="arriving"/> fades in. Another change during that goes on from what is on screen.
        /// </summary>
        public static void Dissolve(FrameworkElement element, Action change, FrameworkElement arriving)
        {
            var old = Take(element);
            change();
            Leave(element, old, arriving);
        }

        /// <summary>Takes a picture of what an element shows now, or returns <c>null</c> when it is not animated now.</summary>
        private static Look Take(FrameworkElement element)
        {
            double strength = Strength(element);
            if (strength <= 0)
                return null;
            var veil = Records.TryGetValue(element, out var record) ? record.Veil : null;
            if (veil != null && veil.IsFresh)
                return veil.Look;
            var look = new Look
            {
                Picture = Ghost.Capture(element),
                Place = new Rect(element.RenderSize),
                Strength = strength,
                Left = VisualTreeHelper.GetOffset(element).X,
            };
            return veil == null ? look : Join(element, look, veil);
        }

        /// <summary>Adds the rest of an older look that is still fading out to a picture.</summary>
        private static Look Join(FrameworkElement element, Look look, Veil veil)
        {
            var place = look.Picture == null ? veil.Place : Rect.Union(look.Place, veil.Place);
            var dpi = VisualTreeHelper.GetDpi(element);
            int width = (int)Math.Ceiling(place.Width * dpi.DpiScaleX), height = (int)Math.Ceiling(place.Height * dpi.DpiScaleY);
            if (place.IsEmpty || width < 1 || height < 1)
                return look;
            var visual = new DrawingVisual();
            using (var context = visual.RenderOpen())
            {
                context.PushTransform(new TranslateTransform(-place.X, -place.Y));
                if (look.Picture != null)
                    context.DrawImage(look.Picture, look.Place);
                context.PushOpacity(Math.Min(1, veil.Opacity / look.Strength));
                context.DrawImage(veil.Look.Picture, veil.Place);
            }
            var picture = new RenderTargetBitmap(width, height, dpi.PixelsPerInchX, dpi.PixelsPerInchY, PixelFormats.Pbgra32);
            picture.Render(visual);
            picture.Freeze();
            look.Picture = picture;
            look.Place = place;
            return look;
        }

        /// <summary>Lets an earlier look fade out over an element.</summary>
        private static void Leave(FrameworkElement element, Look old, FrameworkElement arriving)
        {
            var record = Of(element);
            record.Veil?.Remove();
            record.Veil = null;
            if (old == null || !element.IsVisible)
                return;
            if (arriving != null)
            {
                StartFrom(arriving, 0);
                arriving.BeginAnimation(UIElement.OpacityProperty, ArrivalOf(arriving));
            }
            if (old.Picture == null || !(AdornerLayer.GetAdornerLayer(element) is AdornerLayer layer))
                return;

            element.UpdateLayout();
            var place = old.Place;
            place.X += old.Left - VisualTreeHelper.GetOffset(element).X;
            var veil = new Veil(element, layer, old, place);
            record.Veil = veil;
            veil.Start(() =>
            {
                if (record.Veil == veil)
                    record.Veil = null;
            });
        }

        private static DoubleAnimationUsingKeyFrames ArrivalOf(FrameworkElement element)
        {
            KeyTime At(int milliseconds) => KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(milliseconds));
            var fade = new DoubleAnimationUsingKeyFrames { FillBehavior = FillBehavior.Stop };
            fade.KeyFrames.Add(new DiscreteDoubleKeyFrame(0, At(0)));
            fade.KeyFrames.Add(new DiscreteDoubleKeyFrame(0, At(40)));
            fade.KeyFrames.Add(new EasingDoubleKeyFrame(Rest(element), At(220), Soft));
            return fade;
        }

        // ======================== Helpers ========================

        /// <summary>Lets the opacity of a control go on to its new value from an earlier one.</summary>
        private static void Blend(Control control, double from)
        {
            double rest = Rest(control);
            if (Strength(control) <= 0 || Math.Abs(from - rest) < 0.01)
                control.BeginAnimation(UIElement.OpacityProperty, null);
            else
                Animate(control, from, rest, 160, FillBehavior.Stop);
        }

        private static void Animate(FrameworkElement element, double from, double to, int milliseconds, FillBehavior end, Action done = null)
        {
            var fade = new DoubleAnimation(from, to, TimeSpan.FromMilliseconds(milliseconds)) { EasingFunction = Soft, FillBehavior = end };
            if (done != null)
                fade.Completed += (sender, e) => done();
            StartFrom(element, from);
            element.BeginAnimation(UIElement.OpacityProperty, fade);
        }

        /// <summary>Notes the opacity an animation starts from until its first frame.</summary>
        private static void StartFrom(UIElement element, double opacity)
        {
            var record = Of(element);
            int run = ++record.FadeRun;
            record.FadeStart = opacity;
            AfterFrame(() =>
            {
                if (record.FadeRun == run)
                    record.FadeStart = null;
            });
        }

        /// <summary>The opacity an element shows now; before the first frame of an animation, the one it starts from.</summary>
        private static double OpacityNow(UIElement element) => Of(element).FadeStart ?? element.Opacity;

        /// <summary>The opacity an element has without animations. An element left transparent by one becomes opaque.</summary>
        private static double Rest(UIElement element)
        {
            double rest = (double)element.GetAnimationBaseValue(UIElement.OpacityProperty);
            if (rest > 0)
                return rest;
            element.Opacity = 1;
            return 1;
        }

        /// <summary>The part of a control's template that shows its caption or selection.</summary>
        private static FrameworkElement Presenter(Control control)
        {
            FrameworkElement Find(DependencyObject parent)
            {
                for (int i = 0; i < VisualTreeHelper.GetChildrenCount(parent); i++)
                {
                    var child = VisualTreeHelper.GetChild(parent, i);
                    if (child is ContentPresenter presenter && presenter.TemplatedParent == control)
                        return presenter;
                    if (!(child is Control) && Find(child) is FrameworkElement found)
                        return found;
                }
                return null;
            }

            return Find(control);
        }

        private static Record Of(UIElement element) => Records.GetOrCreateValue(element);

        /// <summary>Runs <paramref name="action"/> when the next frame is drawn.</summary>
        private static void AfterFrame(Action action)
        {
            EventHandler handler = null;
            handler = (sender, e) =>
            {
                CompositionTarget.Rendering -= handler;
                action();
            };
            CompositionTarget.Rendering += handler;
        }

        private static IEasingFunction Frozen(EasingFunctionBase easing)
        {
            easing.Freeze();
            return easing;
        }

        /// <summary>What is going on with one element.</summary>
        private sealed class Record
        {
            public Veil Veil;
            public bool IsDim, IsLeaving, IsChanging, IsGliding, IsArea;
            public int ShowRun, FadeRun, GlideRun;
            public double GlideStart, GlideEnd, HeightBefore;
            public double? FadeStart;
            public Scene Scene;
        }

        /// <summary>What a list showed when the last frame was drawn.</summary>
        private sealed class Scene
        {
            public Rect Seen;
            public ImageSource Picture;
            public readonly Dictionary<object, Rect> Places = new Dictionary<object, Rect>();
            public Veil Left;
        }

        /// <summary>A picture of an element at one moment.</summary>
        private sealed class Look
        {
            public ImageSource Picture;
            public Rect Place;
            public double Strength, Left;
        }

        /// <summary>An earlier look of an element that fades out above it.</summary>
        private sealed class Veil : Adorner
        {
            private readonly AdornerLayer _layer;
            private readonly RectangleGeometry _shown = new RectangleGeometry(new Rect(-5000, -5000, 10000, 10000));

            public Veil(UIElement owner, AdornerLayer layer, Look look, Rect place) : base(owner)
            {
                _layer = layer;
                Look = look;
                Place = place;
                Opacity = look.Strength;
                IsHitTestVisible = false;
            }

            public Look Look { get; }

            public Rect Place { get; }

            /// <summary>Whether no frame has been drawn with it yet.</summary>
            public bool IsFresh { get; private set; } = true;

            public void Start(Action done)
            {
                Crop();
                _layer.Add(this);
                CompositionTarget.Rendering += Follow;
                var fade = new DoubleAnimation(Look.Strength, 0, TimeSpan.FromMilliseconds(VeilTime));
                fade.Completed += (sender, e) =>
                {
                    Remove();
                    done();
                };
                BeginAnimation(OpacityProperty, fade);
            }

            public void Remove()
            {
                CompositionTarget.Rendering -= Follow;
                if (VisualTreeHelper.GetParent(this) == _layer)
                    _layer.Remove(this);
            }

            /// <summary>Keeps the picture on its element while that moves.</summary>
            private void Follow(object sender, EventArgs e)
            {
                IsFresh = false;
                Crop();
                if (VisualTreeHelper.GetParent(this) == _layer)
                    _layer.Update(AdornedElement);
            }

            /// <summary>Cuts the picture off at the lower edge its area has now.</summary>
            private void Crop()
            {
                for (DependencyObject parent = AdornedElement; parent != null; parent = VisualTreeHelper.GetParent(parent))
                {
                    if (!(parent is FrameworkElement area) || !Records.TryGetValue(area, out var record) || !record.IsArea)
                        continue;
                    double bottom = area.TransformToDescendant(AdornedElement)?.Transform(new Point(0, record.IsChanging ? record.HeightBefore : HeightNow(area))).Y ?? 5000;
                    _shown.Rect = new Rect(-5000, -5000, 10000, Math.Max(0, 5000 + bottom));
                    return;
                }
            }

            protected override void OnRender(DrawingContext context)
            {
                context.PushClip(_shown);
                context.DrawImage(Look.Picture, Place);
                context.Pop();
            }
        }
    }
}
