using System;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace Campfire.Controls
{
    /// <summary>Changes of small page parts: status lines, notes and rows of round choices.</summary>
    internal static class PageMotion
    {
        /// <summary>Changes a status line. It fades in from nothing, from one text to the next, and out when the text is empty.</summary>
        public static void ChangeStatus(TextBlock label, string text)
        {
            text = text ?? "";
            if (label.Text == text)
                return;
            bool empty = label.Text.Length == 0;
            Motion.ChangeText(label, text);
            if (empty)
                FadeIn(label);
        }

        /// <summary>Changes a note of one or more lines; what is below it glides to the new height.</summary>
        public static void ChangeNote(TextBlock label, string text)
        {
            if (label.Text != text)
                Motion.Resize(label, () => Motion.ChangeText(label, text));
        }

        /// <summary>Runs <paramref name="rebuild"/>, which fills a row with other elements: the old ones fade out and the new ones grow in.</summary>
        public static void Refill(Panel row, Action rebuild)
        {
            var picture = Ghost.Capture(row);
            var place = new Rect(row.RenderSize);
            rebuild();
            if (!Motion.Enabled || !row.IsVisible)
                return;
            Ghost.Leave(row, picture, place, 140);
            Motion.Cascade(row.Children.OfType<FrameworkElement>().ToList());
            Motion.Glide(row, place.Height);
        }

        /// <summary>
        /// Like <see cref="Motion.Exchange"/> for an element that takes another width or place: the old look fades out where it was
        /// in <paramref name="owner"/>, by default the parent.
        /// </summary>
        public static void ExchangeInPlace(FrameworkElement element, Action change, FrameworkElement owner = null)
        {
            var picture = Ghost.Capture(element);
            owner = owner ?? VisualTreeHelper.GetParent(element) as FrameworkElement;
            if (picture == null || owner == null)
            {
                change();
                return;
            }
            var place = element.TransformToAncestor(owner).TransformBounds(new Rect(element.RenderSize));
            change();
            Ghost.Leave(owner, picture, place, 140);
            FadeIn(element);
        }

        /// <summary>Changes what a button shows: the new content fades in while the frame stays as it is.</summary>
        public static void ChangeContent(ContentControl button, object content)
        {
            if (Equals(button.Content, content))
                return;
            button.Content = content;
            if (PresenterOf(button) is ContentPresenter presenter)
                FadeIn(presenter);
        }

        private static ContentPresenter PresenterOf(DependencyObject element)
        {
            for (int i = 0; i < VisualTreeHelper.GetChildrenCount(element); i++)
            {
                var child = VisualTreeHelper.GetChild(element, i);
                if ((child as ContentPresenter ?? PresenterOf(child)) is ContentPresenter found)
                    return found;
            }
            return null;
        }

        /// <summary>Collapses an element; its look fades out in its place.</summary>
        public static void Vanish(FrameworkElement element)
        {
            if (element.Visibility != Visibility.Visible)
                return;
            var picture = Ghost.Capture(element);
            var parent = VisualTreeHelper.GetParent(element) as FrameworkElement;
            var place = picture == null || parent == null ? Rect.Empty : element.TransformToAncestor(parent).TransformBounds(new Rect(element.RenderSize));
            element.Visibility = Visibility.Collapsed;
            if (parent != null)
                Ghost.Leave(parent, picture, place, 120);
        }

        /// <summary>Fades an element in that has just been shown.</summary>
        public static void FadeIn(FrameworkElement element)
        {
            if (Motion.Enabled && element.IsVisible)
                element.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(160))
                {
                    EasingFunction = new QuadraticEase { EasingMode = EasingMode.EaseOut },
                    FillBehavior = FillBehavior.Stop,
                });
        }
    }
}
