using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Media;
using Campfire.Localization;

namespace Campfire.Controls
{
    /// <summary>A password box with a placeholder and a button that shows or hides the typed text.</summary>
    public partial class PasswordInput : UserControl
    {
        private static readonly Geometry ShowIcon = Geometry.Parse(
            "M665,1076Q779,1076 889.5,1030Q1000,984 1088,902Q1176,820 1224,715Q1235,691 1235,664.5Q1235,638 1224,614Q1177,509 1089.5,427Q1002,345 891,299Q780,253 665,253Q549,253 438.5,299Q328,345 240.5,427Q153,509 106,614Q95,638 95,664.5Q95,691 106,715Q153,820 241,902Q329,984 440,1030Q551,1076 665,1076ZM665,991Q567,991 471.5,951Q376,911 300,840Q224,769 183,679Q180,672 180,664Q180,656 183,649Q224,559 299.5,488.5Q375,418 470.5,378.5Q566,339 665,339Q764,339 859.5,378.5Q955,418 1030,489Q1105,560 1146,649Q1149,656 1149,664Q1149,672 1146,679Q1105,769 1029,840Q953,911 857.5,951Q762,991 665,991ZM665,891Q726,891 778,860.5Q830,830 860.5,778Q891,726 891,665Q891,603 860.5,551Q830,499 778,468.5Q726,438 665,438Q604,438 552,468.5Q500,499 469.5,551Q439,603 439,665Q439,726 469.5,778Q500,830 552,860.5Q604,891 665,891ZM665,806Q627,806 594.5,787Q562,768 543,735.5Q524,703 524,665Q524,627 543,594.5Q562,562 594.5,543Q627,524 665,524Q703,524 735.5,543Q768,562 787,594.5Q806,627 806,665Q806,703 787,735.5Q768,768 735.5,787Q703,806 665,806Z");
        private static readonly Geometry HideIcon = Geometry.Parse(
            "M1030,1089Q1040,1099 1050.5,1098.5Q1061,1098 1072,1087L1090,1069Q1101,1058 1100,1048Q1099,1038 1088,1027L295,233Q285,223 274.5,222.5Q264,222 252,234L237,249Q225,261 224,271.5Q223,282 236,295ZM665,1077Q765,1077 869,1039L802,971Q733,991 665,991Q567,991 471.5,951Q376,911 300,840.5Q224,770 183,680Q180,672 180,664.5Q180,657 183,650Q205,602 237,559.5Q269,517 310,480L250,419Q204,461 167,510Q130,559 106,614Q95,638 95,664.5Q95,691 106,715Q153,820 241,902.5Q329,985 440,1031Q551,1077 665,1077ZM664,890Q691,890 715,884L632,800Q613,796 594,785Q575,775 561,759Q536,733 527,696L444,612Q438,637 438,663Q438,725 468.5,777Q499,829 551,859.5Q603,890 664,890ZM665,253Q564,253 467,288L536,356Q605,338 665,338Q764,338 859.5,377.5Q955,417 1030,488Q1105,559 1146,649Q1149,656 1149,663.5Q1149,671 1146,679Q1125,724 1094,766Q1063,808 1024,844L1084,905Q1128,864 1163.5,816Q1199,768 1224,714Q1235,690 1235,663.5Q1235,637 1224,613Q1177,509 1089.5,427Q1002,345 891,299Q780,253 665,253ZM665,439Q641,439 622,443L711,532Q725,536 738,544Q758,559 762,563Q775,575 784.5,589.5Q794,604 799,621L887,710Q892,685 892,665Q892,604 861.5,552Q831,500 779,469.5Q727,439 665,439Z");

        public static readonly DependencyProperty HintProperty = DependencyProperty.Register(nameof(Hint), typeof(string),
            typeof(PasswordInput), new PropertyMetadata("", (d, e) => ((PasswordInput)d).ShowHint()));

        public event RoutedEventHandler PasswordChanged;

        public PasswordInput()
        {
            InitializeComponent();
            Reveal(false);
            IsVisibleChanged += (sender, args) =>
            {
                if (!IsVisible) Reveal(false);
            };
        }

        /// <summary>Text shown while the box is empty.</summary>
        public string Hint
        {
            get => (string)GetValue(HintProperty);
            set => SetValue(HintProperty, value);
        }

        public string Password
        {
            get => Hidden.Password;
            set => Hidden.Password = value;
        }

        public void Clear()
        {
            Hidden.Clear();
            Reveal(false);
        }

        private void ShowHint()
        {
            Placeholder.Text = Hint;
            AutomationProperties.SetName(Hidden, Hint);
            AutomationProperties.SetName(Shown, Hint);
        }

        private void Reveal(bool show)
        {
            if (show)
                Shown.Text = Hidden.Password;
            Shown.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
            if (!show)
                Shown.Text = "";
            Hidden.Visibility = show ? Visibility.Collapsed : Visibility.Visible;
            Eye.Tag = show ? HideIcon : ShowIcon;
            string label = Text.Get(show ? "Account.hide" : "Account.show");
            Eye.ToolTip = label;
            AutomationProperties.SetName(Eye, label);
        }

        private void Hidden_PasswordChanged(object sender, RoutedEventArgs e)
        {
            bool empty = Hidden.Password.Length == 0;
            if (empty != (Placeholder.Visibility == Visibility.Visible))
            {
                Placeholder.Visibility = empty ? Visibility.Visible : Visibility.Collapsed;
                FriendsMotion.Appear(Placeholder);
            }
            PasswordChanged?.Invoke(this, e);
        }

        private void Shown_TextChanged(object sender, TextChangedEventArgs e)
        {
            if (Shown.Visibility == Visibility.Visible && Hidden.Password != Shown.Text) Hidden.Password = Shown.Text;
        }

        private void Eye_Click(object sender, RoutedEventArgs e)
        {
            bool show = Shown.Visibility != Visibility.Visible;
            // The old look fades out above the new one.
            var picture = Ghost.Capture(Boxes);
            Reveal(show);
            Ghost.Leave(Boxes, picture, new Rect(Boxes.RenderSize), 160);
            ListMotion.Pop(Eye);
            if (show)
            {
                Shown.CaretIndex = Shown.Text.Length;
                Shown.Focus();
            }
            else
            {
                Hidden.Focus();
            }
        }
    }
}
