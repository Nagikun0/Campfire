using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace Campfire.Controls
{
    internal static class LevelMark
    {
        internal const double TagHeight = 18;
        private static readonly FontFamily Pixel = new FontFamily(
            new Uri("pack://application:,,,/"), "./Campfire;component/Assets/Levels/#Campfire Pixel");

        internal static FrameworkElement Create(int level, double size = 16)
        {
            var mark = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center };
            if (level < 1) return mark;
            var block = Block(level, size);
            if (block != null) mark.Children.Add(block);
            var tag = Label(level);
            tag.Margin = new Thickness(4, 0, 0, 0);
            mark.Children.Add(tag);
            return mark;
        }

        internal static Image Block(int level, double size)
        {
            if (level < 1 || level > 12) return null;
            var icon = new Image
            {
                Source = new BitmapImage(new Uri("pack://application:,,,/Campfire;component/Assets/Levels/level_" + level + ".png")),
                Width = size, Height = size, SnapsToDevicePixels = true,
                Margin = new Thickness(6, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center
            };
            RenderOptions.SetBitmapScalingMode(icon, BitmapScalingMode.NearestNeighbor);
            return icon;
        }

        internal static Border Label(int level, double size = 10)
        {
            var label = new TextBlock
            {
                Text = "Lv" + level, FontSize = size, FontFamily = Pixel, FontWeight = FontWeights.Normal,
                VerticalAlignment = VerticalAlignment.Center
            };
            TextOptions.SetTextFormattingMode(label, TextFormattingMode.Ideal);
            label.SetResourceReference(TextBlock.ForegroundProperty, "BrushOrange");
            var tag = new Border
            {
                CornerRadius = new CornerRadius(3), Padding = new Thickness(6, 0, 6, 0),
                Height = Math.Max(TagHeight, size + 8),
                VerticalAlignment = VerticalAlignment.Center, Child = label
            };
            tag.SetResourceReference(Border.BackgroundProperty, "BrushOrangeLight");
            return tag;
        }
    }
}
