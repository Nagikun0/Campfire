using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shapes;

namespace Campfire.Controls
{
    /// <summary>
    /// An icon followed by a number or a fixed text. An active mark is filled and colored. A change makes the icon spring, fades the color
    /// and rolls the number up or down.
    /// </summary>
    internal sealed class CountMark : StackPanel
    {
        private readonly Grid _icon;
        private readonly Path _plain, _filled;
        private readonly Canvas _old = new Canvas();
        private readonly Grid _numbers;
        private readonly string _text;
        private TextBlock _number;
        private int _count;
        private bool _active;

        public CountMark(string shape, string text, bool active) : this(shape, 0, active, text)
        {
        }

        public CountMark(string shape, int count, bool active, string text = null)
        {
            _text = text;
            Orientation = Orientation.Horizontal;
            var data = Geometry.Parse(shape);
            _plain = Shape(data, "BrushGray4");
            _filled = Shape(data, "Brush3");
            _filled.SetResourceReference(System.Windows.Shapes.Shape.FillProperty, "Brush3");
            _icon = new Grid { Children = { _plain, _filled } };
            _numbers = new Grid { Margin = new Thickness(5, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
            _numbers.Children.Add(_old);
            Children.Add(_icon);
            Children.Add(_numbers);
            _count = count;
            _active = active;
            _plain.Opacity = active ? 0 : 1;
            _filled.Opacity = active ? 1 : 0;
            _numbers.Children.Add(_number = Number());
        }

        /// <summary>Shows other values, animated while the mark is on screen.</summary>
        public void Set(int count, bool active)
        {
            if (count == _count && active == _active)
                return;
            bool turned = active != _active, up = count >= _count;
            _count = count;
            _active = active;
            var before = _number;
            _numbers.Children.Remove(before);
            _numbers.Children.Add(_number = Number());
            if (!Motion.Enabled || !IsVisible)
            {
                foreach (var part in new[] { _plain, _filled })
                    part.BeginAnimation(OpacityProperty, null);
                _plain.Opacity = active ? 0 : 1;
                _filled.Opacity = active ? 1 : 0;
                _old.Children.Clear();
                return;
            }

            if (turned)
            {
                ListMotion.Fade(_filled, active ? 1 : 0, 160);
                ListMotion.Fade(_plain, active ? 0 : 1, 160);
                ListMotion.Pop(_icon);
            }
            FriendsMotion.GlideWidth(_numbers, _numbers.ActualWidth);
            double way = _text != null ? 0 : up ? 12 : -12;
            _old.Children.Add(before);
            ListMotion.Slide(before, -way, 0, () => _old.Children.Remove(before));
            _number.Opacity = 0;
            _number.RenderTransform = new TranslateTransform(0, way);
            ListMotion.Slide(_number, 0, 1);
        }

        private TextBlock Number()
        {
            var number = new TextBlock { Text = _text ?? _count.ToString(), FontSize = 12, VerticalAlignment = VerticalAlignment.Center };
            number.SetResourceReference(TextBlock.ForegroundProperty, _active ? "Brush3" : "BrushGray4");
            return number;
        }

        private static Path Shape(Geometry data, string brush)
        {
            var path = new Path { Width = 16, Height = 16, Data = data, StrokeThickness = 1.4, StrokeLineJoin = PenLineJoin.Round };
            path.SetResourceReference(System.Windows.Shapes.Shape.StrokeProperty, brush);
            return path;
        }
    }
}
