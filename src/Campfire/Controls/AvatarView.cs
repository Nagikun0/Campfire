using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shapes;
using Campfire.Online;

namespace Campfire.Controls
{
    /// <summary>A round avatar, with a dot at the lower right for the online state.</summary>
    internal sealed class AvatarView : Grid
    {
        private static readonly Brush Back = Frozen(0xE3, 0xE5, 0xE8), Figure = Frozen(0xA7, 0xAD, 0xB5);
        private static readonly Geometry Body = Geometry.Parse("M14,96 C14,76 29,62 48,62 C67,62 82,76 82,96 Z");
        private static readonly Brush GroupBack = Frozen(0x7F, 0xA8, 0xD8);
        private static readonly Geometry Bodies = Geometry.Parse("M16,72 C16,58 25,50 37,50 C49,50 58,58 58,72 Z M62,72 C62,62 59,54 54,49 C56,48 59,48 61,48 C72,48 80,56 80,70 L80,72 Z");
        private readonly Image _image;
        /// <summary>The green face of the dot over the gray one.</summary>
        private readonly Ellipse _lit;
        private bool _online;

        /// <summary>The picture of a group.</summary>
        public AvatarView(Group group, double size)
        {
            var canvas = new Canvas { Width = 96, Height = 96, Background = GroupBack };
            foreach (var (x, y, width) in new[] { (26d, 24d, 22d), (52d, 26d, 18d) })
            {
                var head = new Ellipse { Width = width, Height = width, Fill = Brushes.White };
                Canvas.SetLeft(head, x);
                Canvas.SetTop(head, y);
                canvas.Children.Add(head);
            }
            canvas.Children.Add(new Path { Fill = Brushes.White, Data = Bodies });
            _image = Draw(canvas, size, FriendService.Avatar(group.Id, group.AvatarTag));
        }

        /// <param name="online">Whether the user is online, or <c>null</c> for no dot.</param>
        public AvatarView(Person person, double size, bool? online = null)
        {
            var canvas = new Canvas { Width = 96, Height = 96, Background = Back };
            var head = new Ellipse { Width = 30, Height = 30, Fill = Figure };
            Canvas.SetLeft(head, 33);
            Canvas.SetTop(head, 23);
            canvas.Children.Add(head);
            canvas.Children.Add(new Path { Fill = Figure, Data = Body });
            _image = Draw(canvas, size, FriendService.Avatar(person));

            if (online == null)
                return;
            Children.Add(Dot("BrushGray5"));
            Children.Add(_lit = Dot("BrushGreen"));
            _lit.Opacity = online.Value ? 1 : 0;
            _online = online.Value;
        }

        private static Ellipse Dot(string brush)
        {
            var dot = new Ellipse
            {
                Width = 11,
                Height = 11,
                StrokeThickness = 2,
                Margin = new Thickness(0, 0, -1, -1),
                HorizontalAlignment = HorizontalAlignment.Right,
                VerticalAlignment = VerticalAlignment.Bottom,
            };
            dot.SetResourceReference(Shape.StrokeProperty, "BrushSurface");
            dot.SetResourceReference(Shape.FillProperty, brush);
            return dot;
        }

        /// <summary>Puts a round picture over its placeholder.</summary>
        private Image Draw(Canvas placeholder, double size, ImageSource source)
        {
            Width = Height = size;
            VerticalAlignment = VerticalAlignment.Top;
            var image = new Image { Stretch = Stretch.UniformToFill, Source = source };
            RenderOptions.SetBitmapScalingMode(image, BitmapScalingMode.HighQuality);
            var face = new Grid { Clip = new EllipseGeometry(new Point(size / 2, size / 2), size / 2, size / 2) };
            face.Children.Add(new Viewbox { Child = placeholder });
            face.Children.Add(image);
            Children.Add(face);
            return image;
        }

        /// <summary>Shows the current picture of <paramref name="person"/>.</summary>
        public void Update(Person person)
        {
            FriendsMotion.ChangePicture(_image, FriendService.Avatar(person));
        }

        /// <summary>Shows whether the user is online. The dot fades to its other color and springs when the user comes online.</summary>
        public void SetOnline(bool online)
        {
            if (_lit == null || online == _online)
                return;
            _online = online;
            FriendsMotion.Fade(_lit, online ? 1 : 0, 220);
            if (online && IsVisible)
                Motion.Pop(_lit, 0.5);
        }

        /// <summary>Shows the current picture of <paramref name="group"/>.</summary>
        public void Update(Group group)
        {
            FriendsMotion.ChangePicture(_image, FriendService.Avatar(group.Id, group.AvatarTag));
        }

        private static Brush Frozen(byte r, byte g, byte b)
        {
            var brush = new SolidColorBrush(Color.FromRgb(r, g, b));
            brush.Freeze();
            return brush;
        }
    }
}
