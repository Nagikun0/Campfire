using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    /// <summary>The Minecraft experience bar: progress within the level, with <see cref="Amount"/> in digits above it.</summary>
    public sealed class ExperienceBar : ProgressBar
    {
        public static readonly DependencyProperty AmountProperty = DependencyProperty.Register(
            nameof(Amount), typeof(string), typeof(ExperienceBar),
            new FrameworkPropertyMetadata("", FrameworkPropertyMetadataOptions.AffectsRender));

        /// <summary>Width and height of the bar in texture pixels.</summary>
        private const int BarWidth = 182, BarHeight = 5;
        /// <summary>Rows from the top of the control to the top of the bar, and in the whole control.</summary>
        private const int BarTop = 7, Rows = BarTop + BarHeight;

        /// <summary>Rows of the digits 0 to 9 and the slash in the game font; the lowest bit is the left column.</summary>
        private static readonly byte[][] Glyphs =
        {
            new byte[] { 14, 17, 25, 21, 19, 17, 14 },
            new byte[] { 4, 6, 4, 4, 4, 4, 31 },
            new byte[] { 14, 17, 16, 12, 2, 17, 31 },
            new byte[] { 14, 17, 16, 12, 16, 17, 14 },
            new byte[] { 24, 20, 18, 17, 31, 16, 16 },
            new byte[] { 31, 1, 15, 16, 16, 17, 14 },
            new byte[] { 12, 2, 1, 15, 17, 17, 14 },
            new byte[] { 31, 17, 16, 8, 4, 4, 4 },
            new byte[] { 14, 17, 17, 14, 17, 17, 14 },
            new byte[] { 14, 17, 17, 30, 16, 8, 6 },
            new byte[] { 16, 8, 8, 4, 2, 2, 1 }
        };

        private static readonly Brush AmountBrush = Frozen(Color.FromRgb(0x80, 0xFF, 0x20));
        private static readonly BitmapImage Track = Sprite("experience_bar_background");
        private static readonly BitmapImage Fill = Sprite("experience_bar_progress");

        public ExperienceBar()
        {
            Maximum = 1;
            Template = null;
            RenderOptions.SetBitmapScalingMode(this, BitmapScalingMode.NearestNeighbor);
            RenderOptions.SetEdgeMode(this, EdgeMode.Aliased);
            ValueChanged += (sender, args) => InvalidateVisual();
        }

        /// <summary>The digits and slashes shown above the bar.</summary>
        public string Amount
        {
            get => (string)GetValue(AmountProperty);
            set => SetValue(AmountProperty, value);
        }

        protected override Size MeasureOverride(Size constraint)
        {
            double dpi = VisualTreeHelper.GetDpi(this).DpiScaleX;
            double width = double.IsInfinity(constraint.Width) ? BarWidth * 2 : constraint.Width;
            return new Size(width, Rows * Scale(width, dpi) / dpi);
        }

        protected override void OnDpiChanged(DpiScale oldDpi, DpiScale newDpi)
        {
            base.OnDpiChanged(oldDpi, newDpi);
            InvalidateMeasure();
            InvalidateVisual();
        }

        protected override void OnRender(DrawingContext context)
        {
            double dpi = VisualTreeHelper.GetDpi(this).DpiScaleX;
            int scale = Scale(ActualWidth, dpi);
            // A texture pixel covers a whole number of screen pixels.
            double unit = scale / dpi;
            double left = Math.Floor((ActualWidth * dpi - BarWidth * scale) / 2) / dpi;

            context.DrawImage(Track, new Rect(left, BarTop * unit, BarWidth * unit, BarHeight * unit));
            int filled = Math.Min(BarWidth, (int)(Value * (BarWidth + 1)));
            if (filled > 0)
                context.DrawImage(new CroppedBitmap(Fill, new Int32Rect(0, 0, filled, BarHeight)),
                    new Rect(left, BarTop * unit, filled * unit, BarHeight * unit));

            if (string.IsNullOrEmpty(Amount)) return;
            int x = (BarWidth - Amount.Length * 6) / 2;
            DrawText(context, Amount, left, unit, x + 1, 1, Brushes.Black);
            DrawText(context, Amount, left, unit, x - 1, 1, Brushes.Black);
            DrawText(context, Amount, left, unit, x, 2, Brushes.Black);
            DrawText(context, Amount, left, unit, x, 0, Brushes.Black);
            DrawText(context, Amount, left, unit, x, 1, AmountBrush);
        }

        private static void DrawText(DrawingContext context, string text, double left, double unit, int x, int y, Brush brush)
        {
            for (int i = 0; i < text.Length; i++)
            {
                var rows = Glyphs[text[i] == '/' ? 10 : text[i] - '0'];
                for (int row = 0; row < rows.Length; row++)
                    for (int column = 0; column < 5; column++)
                        if ((rows[row] & (1 << column)) != 0)
                            context.DrawRectangle(brush, null,
                                new Rect(left + (x + i * 6 + column) * unit, (y + row) * unit, unit, unit));
            }
        }

        /// <summary>Screen pixels per texture pixel; the bar may reach a little past the given width.</summary>
        private static int Scale(double width, double dpi) =>
            Math.Max(1, Math.Min((int)Math.Round(3 * dpi), (int)((width + 12) * dpi / BarWidth)));

        private static Brush Frozen(Color color)
        {
            var brush = new SolidColorBrush(color);
            brush.Freeze();
            return brush;
        }

        private static BitmapImage Sprite(string name)
        {
            var image = new BitmapImage(new Uri("pack://application:,,,/Campfire;component/Assets/Levels/" + name + ".png"));
            image.Freeze();
            return image;
        }
    }
}
