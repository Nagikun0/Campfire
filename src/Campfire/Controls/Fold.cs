using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace Campfire.Controls
{
    /// <summary>
    /// Opens and closes its content by height while it fades. The content keeps its full size and is cut off at the
    /// lower edge. A change during an animation goes on from the present height.
    /// </summary>
    internal sealed class Fold : Decorator
    {
        public const int Time = 240;

        /// <summary>How much of the height is shown, from 0 to 1.</summary>
        public static readonly DependencyProperty ShownProperty = DependencyProperty.Register("Shown", typeof(double), typeof(Fold),
            new FrameworkPropertyMetadata(1.0, FrameworkPropertyMetadataOptions.AffectsMeasure, (sender, e) => ((Fold)sender).Opacity = (double)e.NewValue));

        private bool _isOpen = true;
        private int _run;

        public double Shown
        {
            get => (double)GetValue(ShownProperty);
            set => SetValue(ShownProperty, value);
        }

        /// <summary>Whether the content is open or opening; setting it takes effect at once.</summary>
        public bool IsOpen
        {
            get => _isOpen;
            set => Set(value, false);
        }

        /// <summary>
        /// Opens or closes. <paramref name="done"/> runs when the fold has closed or opened, unless another change comes
        /// first.
        /// </summary>
        public void Set(bool open, bool animate = true, int delay = 0, Action done = null)
        {
            if (open == _isOpen && animate && done == null)
                return;
            int run = ++_run;
            _isOpen = open;
            IsHitTestVisible = open;
            if (open)
                Visibility = Visibility.Visible;
            if (!animate || !Motion.Enabled || !IsVisible)
            {
                Finish(done);
                return;
            }
            var animation = new DoubleAnimation(open ? 1 : 0, TimeSpan.FromMilliseconds(Time))
            {
                BeginTime = TimeSpan.FromMilliseconds(delay),
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
            };
            animation.Completed += (sender, e) =>
            {
                if (run == _run)
                    Finish(done);
            };
            BeginAnimation(ShownProperty, animation);
        }

        private void Finish(Action done)
        {
            Shown = _isOpen ? 1 : 0;
            BeginAnimation(ShownProperty, null);
            if (!_isOpen)
                Visibility = Visibility.Collapsed;
            done?.Invoke();
        }

        protected override Size MeasureOverride(Size constraint)
        {
            if (Child == null)
                return new Size();
            Child.Measure(new Size(constraint.Width, double.PositiveInfinity));
            return new Size(Child.DesiredSize.Width, Child.DesiredSize.Height * Math.Max(0, Shown));
        }

        protected override Size ArrangeOverride(Size size)
        {
            Child?.Arrange(new Rect(0, 0, size.Width, Child.DesiredSize.Height));
            return size;
        }

        protected override Geometry GetLayoutClip(Size size)
        {
            return Shown < 1 ? new RectangleGeometry(new Rect(-20, 0, RenderSize.Width + 40, RenderSize.Height)) : null;
        }
    }
}
