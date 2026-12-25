using System;
using System.Collections;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using Campfire.Localization;

namespace Campfire.Controls
{
    /// <summary>
    /// Transitions for parts that are refreshed again and again, such as the room pages. A call names the state a part
    /// should have and plays only when that state differs from the one shown.
    /// </summary>
    internal static class LinkMotion
    {
        private static readonly IEasingFunction Soft = new QuadraticEase { EasingMode = EasingMode.EaseOut };
        private static int _still;

        /// <summary>Runs a change without the transitions of this class.</summary>
        public static void AtOnce(Action change)
        {
            _still++;
            try
            {
                change();
            }
            finally
            {
                _still--;
            }
        }

        /// <summary>Whether a change of an element is animated now: it is on screen and what holds it is fully shown.</summary>
        public static bool CanPlay(UIElement element)
        {
            if (_still > 0 || !Motion.Enabled || !element.IsVisible)
                return false;
            for (var parent = VisualTreeHelper.GetParent(element); parent != null; parent = VisualTreeHelper.GetParent(parent))
            {
                if (parent is UIElement holder && holder.Opacity < 1)
                    return false;
            }
            return true;
        }

        /// <summary>
        /// Runs <paramref name="change"/>, which alters, shows or hides <paramref name="element"/>: the old look fades out where
        /// it was. With <paramref name="fadeIn"/> the new look fades in; without it the new look is there from the start.
        /// </summary>
        /// <param name="incoming">The part that fades in, asked for after the change; the whole element when left out.</param>
        public static void Exchange(FrameworkElement element, Action change, bool fadeIn = true, Func<UIElement> incoming = null)
        {
            var parent = VisualTreeHelper.GetParent(element) as FrameworkElement;
            bool visible = CanPlay(element);
            var root = visible || !element.IsVisible && parent != null && CanPlay(parent) ? PresentationSource.FromVisual(parent)?.RootVisual : null;
            if (root == null)
            {
                change();
                return;
            }
            var picture = visible ? Ghost.Capture(element) : null;
            var place = picture == null ? Rect.Empty : element.TransformToAncestor(root).TransformBounds(new Rect(element.RenderSize));
            change();
            element.UpdateLayout();
            // The picture belongs to the parent once the element is hidden.
            var owner = element.IsVisible ? element : parent;
            if (picture != null && owner.IsVisible)
                Ghost.Leave(owner, picture, root.TransformToDescendant(owner).TransformBounds(place), 150);
            if (fadeIn && element.IsVisible)
                FadeIn(incoming?.Invoke() ?? element, picture == null ? 0 : 50);
        }

        private static void FadeIn(UIElement element, int delay)
        {
            double rest = (double)element.GetAnimationBaseValue(UIElement.OpacityProperty);
            var fade = new DoubleAnimationUsingKeyFrames { FillBehavior = rest > 0 ? FillBehavior.Stop : FillBehavior.HoldEnd };
            fade.KeyFrames.Add(new DiscreteDoubleKeyFrame(0, At(0)));
            fade.KeyFrames.Add(new DiscreteDoubleKeyFrame(0, At(delay)));
            fade.KeyFrames.Add(new EasingDoubleKeyFrame(rest > 0 ? rest : 1, At(delay + 170), Soft));
            element.BeginAnimation(UIElement.OpacityProperty, fade);
        }

        private static KeyTime At(int milliseconds) => KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(milliseconds));

        // ======================== Looks ========================

        /// <summary>Changes the text of a label, and its color when <paramref name="brush"/> names one. The height of a wrapped text follows.</summary>
        public static void SetText(TextBlock label, string text, string brush = null)
        {
            text = text ?? "";
            bool translated = IsTranslated(label), reads = label.Text != text, colors = brush != null && brush != (string)label.GetValue(BrushProperty);
            if (!reads && !colors)
                return;
            void Apply()
            {
                label.Text = text;
                if (!colors)
                    return;
                label.SetValue(BrushProperty, brush);
                label.SetResourceReference(TextBlock.ForegroundProperty, brush);
            }
            if (translated)
                Apply();
            else
                Rewrite(label, Apply, reads);
        }

        /// <summary>Runs a change of what a label shows; the height of a wrapped text follows.</summary>
        public static void Rewrite(TextBlock label, Action change, bool fadeIn = true)
        {
            double height = CanPlay(label) && label.TextWrapping != TextWrapping.NoWrap ? label.ActualHeight : 0;
            Exchange(label, change, fadeIn);
            Motion.Glide(label, height);
        }

        /// <summary>Changes the color of a dot to a brush of the theme.</summary>
        public static void SetFill(Shape dot, string brush)
        {
            if (brush == (string)dot.GetValue(BrushProperty))
                return;
            dot.SetValue(BrushProperty, brush);
            Exchange(dot, () => dot.SetResourceReference(Shape.FillProperty, brush), false);
        }

        /// <summary>Changes the header of a card.</summary>
        public static void SetHeader(HeaderedContentControl card, string text)
        {
            bool translated = IsTranslated(card);
            if (Equals(card.Header, text))
                return;
            if (!translated && card.Template?.FindName("LabHeader", card) is FrameworkElement label)
                Exchange(label, () => card.Header = text);
            else
                card.Header = text;
        }

        /// <summary>Changes the text of a button, whether it can be used and its style; what is left out stays.</summary>
        public static void SetButton(Button button, string text = null, bool? enabled = null, string style = null, FontWeight? weight = null)
        {
            bool translated = IsTranslated(button), reads = text != null && !Equals(button.Content, text);
            var look = style == null ? button.Style : (Style)button.FindResource(style);
            if (!reads && look == button.Style && (enabled ?? button.IsEnabled) == button.IsEnabled && (weight ?? button.FontWeight) == button.FontWeight)
                return;
            void Apply()
            {
                button.Style = look;
                if (weight != null)
                    button.FontWeight = weight.Value;
                if (enabled != null)
                    button.IsEnabled = enabled.Value;
                if (reads)
                    button.Content = text;
            }
            if (translated && reads)
                Apply();
            else
                Exchange(button, Apply, reads, () => Presenter(button));
        }

        /// <summary>Changes the text of a box.</summary>
        public static void SetBox(TextBox box, string text)
        {
            if (box.Text != text)
                Exchange(box.Template?.FindName("PART_ContentHost", box) as FrameworkElement ?? box, () => box.Text = text);
        }

        /// <summary>Picks an entry of a box that shows its choice in one line.</summary>
        public static void SetChoice(ComboBox box, int index)
        {
            if (box.SelectedIndex != index)
                Exchange(Presenter(box) ?? box, () => box.SelectedIndex = index);
        }

        /// <summary>Turns a control on or off that is drawn paler while it is off.</summary>
        public static void Dim(Control control, bool enabled)
        {
            if (control.IsEnabled == enabled)
                return;
            bool play = CanPlay(control);
            double before = control.Opacity;
            control.IsEnabled = enabled;
            if (play)
                control.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(before, (double)control.GetAnimationBaseValue(UIElement.OpacityProperty),
                    TimeSpan.FromMilliseconds(160)) { EasingFunction = Soft, FillBehavior = FillBehavior.Stop });
        }

        /// <summary>The first part in the template of a control that shows its content.</summary>
        private static FrameworkElement Presenter(DependencyObject parent)
        {
            for (int i = 0; i < VisualTreeHelper.GetChildrenCount(parent); i++)
            {
                var child = VisualTreeHelper.GetChild(parent, i);
                if ((child as ContentPresenter ?? Presenter(child)) is FrameworkElement found)
                    return found;
            }
            return null;
        }

        /// <summary>The brush key an element was colored with last.</summary>
        private static readonly DependencyProperty BrushProperty = DependencyProperty.RegisterAttached("Brush", typeof(string), typeof(LinkMotion));

        /// <summary>The display language an element was filled in with last.</summary>
        private static readonly DependencyProperty SpokenProperty = DependencyProperty.RegisterAttached("Spoken", typeof(object), typeof(LinkMotion));

        /// <summary>Notes the display language of an element; whether it was filled in with another one before.</summary>
        private static bool IsTranslated(DependencyObject element)
        {
            object before = element.GetValue(SpokenProperty);
            element.SetValue(SpokenProperty, Text.Language);
            return before != null && !before.Equals(Text.Language);
        }

        // ======================== Shown and hidden ========================

        /// <summary>Shows or hides a part, such as a button; it fades and takes effect at once.</summary>
        public static void SetShown(FrameworkElement element, bool shown)
        {
            if (shown != (element.Visibility == Visibility.Visible))
                Exchange(element, () => element.Visibility = shown ? Visibility.Visible : Visibility.Collapsed);
        }

        private static readonly DependencyProperty OpenProperty = DependencyProperty.RegisterAttached("Open", typeof(bool?), typeof(LinkMotion));

        /// <summary>
        /// Opens or closes a hint or a row by its height. On a page that is still arriving it drops in like the cards. Asking
        /// for the present state changes nothing, also while the part is moving.
        /// </summary>
        public static void SetOpen(FrameworkElement element, bool open)
        {
            bool visible = element.Visibility == Visibility.Visible;
            if (((bool?)element.GetValue(OpenProperty) ?? visible) == open)
                return;
            element.SetValue(OpenProperty, open);
            var parent = VisualTreeHelper.GetParent(element) as FrameworkElement;
            bool play = parent != null && CanPlay(parent);
            bool arriving = play && parent is Panel panel && panel.Children.OfType<HeaderedContentControl>().Any(card => card.IsVisible && card.Opacity < 1);
            if (play && !arriving || open && visible)
            {
                Motion.Unfold(element, open);
                return;
            }
            element.BeginAnimation(UIElement.OpacityProperty, null);
            element.Opacity = 1;
            element.Visibility = open ? Visibility.Visible : Visibility.Collapsed;
            if (open && arriving)
                Motion.Appear(element);
        }

        /// <summary>The picture an image shows. One that arrives later fades in.</summary>
        public static readonly DependencyProperty PictureProperty = DependencyProperty.RegisterAttached("Picture", typeof(ImageSource), typeof(LinkMotion),
            new PropertyMetadata(null, (sender, e) =>
            {
                var image = (Image)sender;
                image.Source = (ImageSource)e.NewValue;
                if (e.OldValue == null && image.IsLoaded && CanPlay(image))
                    FadeIn(image, 0);
            }));

        public static void SetPicture(Image image, ImageSource value) => image.SetValue(PictureProperty, value);

        public static ImageSource GetPicture(Image image) => (ImageSource)image.GetValue(PictureProperty);

        // ======================== Lists ========================

        /// <summary>Changes what a part contains; its height glides to the new size. Without transitions on a page that is still arriving.</summary>
        public static void Resize(FrameworkElement part, Action change)
        {
            double height = CanPlay(part) ? HeightOf(part) : 0;
            change();
            Motion.Glide(part, height);
        }

        /// <summary>The height an element has now, also while it is animated.</summary>
        public static double HeightOf(FrameworkElement part) => double.IsNaN(part.Height) ? part.ActualHeight : part.Height;

        /// <summary>Shows other entries in a list with <see cref="ListMotion"/>; without transitions on a page that is still arriving.</summary>
        public static void Refill(ItemsControl list, IEnumerable rows, Func<object, object> key, bool glide = true)
        {
            if (CanPlay(list))
                ListMotion.Change(list, rows, key, glide);
            else
                list.ItemsSource = rows;
        }

        /// <inheritdoc cref="Refill(ItemsControl, IEnumerable, Func{object, object}, bool)"/>
        public static void Refill(Panel list, Action rebuild, bool glide = true)
        {
            if (CanPlay(list))
                ListMotion.Change(list, rebuild, glide);
            else
                rebuild();
        }
    }

    /// <summary>What a <see cref="StateMark"/> stands for.</summary>
    internal enum MarkState
    {
        Waiting,
        Running,
        Done,
        Note,
        Warning,
        Failed,
    }

    /// <summary>
    /// The mark in front of a step: a dot, a spinner while the step runs, or a green check. The old mark fades out while
    /// the new one fades in; a result grows from its center.
    /// </summary>
    internal sealed class StateMark : Grid
    {
        public static readonly DependencyProperty StateProperty = DependencyProperty.Register("State", typeof(MarkState), typeof(StateMark),
            new PropertyMetadata(MarkState.Waiting, (sender, e) => ((StateMark)sender).Change((MarkState)e.NewValue)));

        private readonly Ellipse _dot = new Ellipse { Width = 7, Height = 7 };
        private readonly Control _spinner = new Control();
        private readonly Border _check = new Border { CornerRadius = new CornerRadius(8) };

        public StateMark()
        {
            Width = Height = 16;
            _spinner.SetResourceReference(StyleProperty, "PclSpinner");
            _check.SetResourceReference(Border.BackgroundProperty, "BrushGreen");
            var tick = new Path
            {
                Data = Geometry.Parse("M4.6,8.2 L7,10.4 L11.4,5.8"),
                StrokeThickness = 1.6,
                StrokeStartLineCap = PenLineCap.Round,
                StrokeEndLineCap = PenLineCap.Round,
                StrokeLineJoin = PenLineJoin.Round,
                Stretch = Stretch.None,
                Width = 16,
                Height = 16,
            };
            tick.SetResourceReference(Shape.StrokeProperty, "BrushOnAccent");
            _check.Child = tick;
            Children.Add(_dot);
            Children.Add(_spinner);
            Children.Add(_check);
            Show(MarkState.Waiting);
        }

        public MarkState State
        {
            get => (MarkState)GetValue(StateProperty);
            set => SetValue(StateProperty, value);
        }

        private void Change(MarkState state)
        {
            bool play = LinkMotion.CanPlay(this);
            LinkMotion.Exchange(this, () => Show(state));
            if (play && state != MarkState.Waiting && state != MarkState.Running)
                Motion.Pop(state == MarkState.Done ? _check : (FrameworkElement)_dot, 0.3);
        }

        private void Show(MarkState state)
        {
            _spinner.Visibility = state == MarkState.Running ? Visibility.Visible : Visibility.Collapsed;
            _check.Visibility = state == MarkState.Done ? Visibility.Visible : Visibility.Collapsed;
            _dot.Visibility = state != MarkState.Running && state != MarkState.Done ? Visibility.Visible : Visibility.Collapsed;
            _dot.SetResourceReference(Shape.FillProperty, state == MarkState.Failed ? "BrushLampRed" : state == MarkState.Warning ? "BrushLampYellow"
                : state == MarkState.Note ? "BrushGray4" : "BrushGray7");
        }
    }
}
