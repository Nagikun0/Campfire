using System;
using System.Linq;
using System.Windows;
using System.Windows.Documents;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    /// <summary>
    /// Picture of a window in its old colors. A growing circle around the upper right corner uncovers the window
    /// below it.
    /// </summary>
    internal sealed class ThemeSpread : Adorner
    {
        private const double Edge = 0.12;
        private static readonly TimeSpan Time = TimeSpan.FromMilliseconds(680);

        private readonly ImageSource _picture;
        private readonly Rect _place;

        private ThemeSpread(UIElement owner, ImageSource picture, Rect place) : base(owner)
        {
            _picture = picture;
            _place = place;
            IsHitTestVisible = false;
        }

        /// <summary>
        /// Covers the window that uses <paramref name="resources"/> with a picture of itself. Returns <c>null</c>
        /// when animations are off or there is nothing to take a picture of.
        /// </summary>
        public static ThemeSpread Cover(ResourceDictionary resources)
        {
            var window = Application.Current?.Windows.OfType<Window>().FirstOrDefault(w => w.Resources == resources);
            if (!Motion.Enabled || window == null || window.WindowState == WindowState.Minimized || !(window.Content is FrameworkElement owner))
                return null;
            var layer = AdornerLayer.GetAdornerLayer(owner);
            if (layer == null || !(VisualTreeHelper.GetParent(layer) is FrameworkElement stage))
                return null;
            BitmapSource picture = Ghost.Capture(stage);
            if (picture == null)
                return null;

            foreach (var old in (layer.GetAdorners(owner) ?? new Adorner[0]).OfType<ThemeSpread>())
                layer.Remove(old);
            var place = stage.TransformToDescendant(owner)?.TransformBounds(new Rect(stage.RenderSize)) ?? new Rect(owner.RenderSize);
            var spread = new ThemeSpread(owner, picture, place);
            layer.Add(spread);
            return spread;
        }

        /// <summary>Uncovers the window from the upper right to the lower left.</summary>
        public void Start()
        {
            double reach = Math.Sqrt(_place.Width * _place.Width + _place.Height * _place.Height) / (1 - Edge);
            var mask = new RadialGradientBrush
            {
                MappingMode = BrushMappingMode.Absolute,
                Center = _place.TopRight,
                GradientOrigin = _place.TopRight,
                RadiusX = 0.1,
                RadiusY = 0.1,
            };
            mask.GradientStops.Add(new GradientStop(Colors.Transparent, 1 - Edge));
            mask.GradientStops.Add(new GradientStop(Colors.Black, 1));
            OpacityMask = mask;

            var grow = new DoubleAnimationUsingKeyFrames { Duration = Time };
            grow.KeyFrames.Add(new SplineDoubleKeyFrame(reach, KeyTime.FromTimeSpan(Time), new KeySpline(0.3, 0, 0.12, 1)));
            grow.Completed += (sender, e) => (Parent as AdornerLayer ?? VisualTreeHelper.GetParent(this) as AdornerLayer)?.Remove(this);
            mask.BeginAnimation(RadialGradientBrush.RadiusXProperty, grow);
            mask.BeginAnimation(RadialGradientBrush.RadiusYProperty, grow.Clone());
        }

        protected override void OnRender(DrawingContext context)
        {
            context.DrawImage(_picture, _place);
        }
    }
}
