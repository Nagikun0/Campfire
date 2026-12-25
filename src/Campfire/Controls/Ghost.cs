using System;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Documents;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    /// <summary>Pictures of content that is gone. They fade out above the element that showed it.</summary>
    internal sealed class Ghost : Adorner
    {
        private const double MostPixels = 4000000;

        private readonly List<KeyValuePair<ImageSource, Rect>> _pictures;
        private readonly bool _within;

        private Ghost(UIElement owner, List<KeyValuePair<ImageSource, Rect>> pictures, bool within) : base(owner)
        {
            _pictures = pictures;
            _within = within;
            IsHitTestVisible = false;
        }

        /// <summary>
        /// Takes a picture of an element, or of the part <paramref name="area"/> of it. Returns <c>null</c> when
        /// animations are off or the element is not on screen.
        /// </summary>
        public static BitmapSource Capture(FrameworkElement element, Rect? area = null)
        {
            if (!Motion.Enabled || !element.IsVisible)
                return null;
            var part = area ?? new Rect(element.RenderSize);
            var dpi = VisualTreeHelper.GetDpi(element);
            double width = Math.Ceiling(part.Width * dpi.DpiScaleX), height = Math.Ceiling(part.Height * dpi.DpiScaleY);
            if (part.IsEmpty || width < 1 || height < 1 || width * height > MostPixels)
                return null;

            var visual = new DrawingVisual();
            using (var context = visual.RenderOpen())
            {
                // The view box counts from the parent of the element.
                var box = VisualTreeHelper.GetParent(element) is Visual parent ? element.TransformToAncestor(parent).TransformBounds(part) : part;
                var brush = new VisualBrush(element) { ViewboxUnits = BrushMappingMode.Absolute, Viewbox = box, Stretch = Stretch.Fill };
                context.DrawRectangle(brush, null, new Rect(part.Size));
            }
            var picture = new RenderTargetBitmap((int)width, (int)height, dpi.PixelsPerInchX, dpi.PixelsPerInchY, PixelFormats.Pbgra32);
            picture.Render(visual);
            picture.Freeze();
            return picture;
        }

        /// <summary>Shows a picture at <paramref name="place"/> of <paramref name="owner"/> and fades it out.</summary>
        public static void Leave(FrameworkElement owner, ImageSource picture, Rect place, int milliseconds)
        {
            if (picture != null)
                Leave(owner, new List<KeyValuePair<ImageSource, Rect>> { new KeyValuePair<ImageSource, Rect>(picture, place) }, milliseconds);
        }

        /// <summary>Shows several pictures over <paramref name="owner"/> and fades them out.</summary>
        /// <param name="within">Whether the pictures end at the lower edge of the owner, also while its height changes.</param>
        public static void Leave(FrameworkElement owner, List<KeyValuePair<ImageSource, Rect>> pictures, int milliseconds, bool within = false)
        {
            var layer = pictures.Count == 0 ? null : AdornerLayer.GetAdornerLayer(owner);
            if (layer == null)
                return;
            var ghost = new Ghost(owner, pictures, within);
            layer.Add(ghost);
            var fade = new DoubleAnimation(1, 0, TimeSpan.FromMilliseconds(milliseconds));
            fade.Completed += (sender, e) => layer.Remove(ghost);
            ghost.BeginAnimation(OpacityProperty, fade);
        }

        protected override void OnRender(DrawingContext context)
        {
            if (_within)
                context.PushClip(new RectangleGeometry(new Rect(new Point(-MostPixels, -MostPixels), new Point(MostPixels, AdornedElement.RenderSize.Height))));
            foreach (var picture in _pictures)
                context.DrawImage(picture.Key, picture.Value);
        }
    }
}
