using System.Windows;
using System.Windows.Controls.Primitives;
using System.Windows.Media;

namespace Campfire.Controls
{
    /// <summary>A small button with a line drawing. Its colors and size follow the mouse and its state smoothly.</summary>
    public sealed class ToolButton : ToggleButton
    {
        public static readonly DependencyProperty DataProperty = DependencyProperty.Register(nameof(Data), typeof(Geometry), typeof(ToolButton));

        private FrameworkElement _back, _glyph, _plain, _accent;

        /// <summary>The drawing, 16 by 16.</summary>
        public Geometry Data
        {
            get => (Geometry)GetValue(DataProperty);
            set => SetValue(DataProperty, value);
        }

        public override void OnApplyTemplate()
        {
            base.OnApplyTemplate();
            _back = (FrameworkElement)GetTemplateChild("PART_Back");
            _glyph = (FrameworkElement)GetTemplateChild("PART_Glyph");
            _plain = (FrameworkElement)GetTemplateChild("PART_Plain");
            _accent = (FrameworkElement)GetTemplateChild("PART_Accent");
            Update();
        }

        /// <summary>A click leaves the state to the owner of the button.</summary>
        protected override void OnToggle()
        {
        }

        protected override void OnPropertyChanged(DependencyPropertyChangedEventArgs e)
        {
            base.OnPropertyChanged(e);
            if (e.Property == IsMouseOverProperty || e.Property == IsPressedProperty || e.Property == IsCheckedProperty || e.Property == IsEnabledProperty)
                Update();
        }

        private void Update()
        {
            if (_back == null)
                return;
            bool on = IsChecked == true, over = IsMouseOver && IsEnabled;
            int time = on || over ? 150 : 250;
            Motion.Fade(_back, on ? 1 : over ? 0.6 : 0, time);
            Motion.Fade(_accent, on || over ? 1 : 0, time);
            Motion.Fade(_plain, on || over ? 0 : 1, time);
            Motion.Fade(_glyph, IsEnabled ? 1 : 0.35, 200);
            Motion.Scale(_glyph, IsPressed && IsEnabled ? 0.82 : 1, IsPressed ? 80 : 300);
        }
    }
}
