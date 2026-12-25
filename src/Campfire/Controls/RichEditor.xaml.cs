using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using Campfire.Localization;

namespace Campfire.Controls
{
    /// <summary>Editor for the text of a post with buttons for its format.</summary>
    public partial class RichEditor : UserControl
    {
        private static readonly RoutedUICommand[] Unused =
        {
            EditingCommands.ToggleItalic, EditingCommands.ToggleUnderline, EditingCommands.ToggleBullets, EditingCommands.ToggleNumbering,
            EditingCommands.ToggleSubscript, EditingCommands.ToggleSuperscript, EditingCommands.IncreaseFontSize, EditingCommands.DecreaseFontSize,
            EditingCommands.IncreaseIndentation, EditingCommands.DecreaseIndentation, EditingCommands.AlignLeft, EditingCommands.AlignCenter,
            EditingCommands.AlignRight, EditingCommands.AlignJustify,
        };

        private RichPost _post;
        private bool _filling;
        private bool _choosing;
        private char? _color;
        private Window _window;

        public RichEditor()
        {
            InitializeComponent();
            Prepare(Box);
            foreach (var command in Unused)
                Box.CommandBindings.Add(new CommandBinding(command, (sender, e) => e.Handled = true, (sender, e) => e.Handled = true));
            Box.CommandBindings.Add(new CommandBinding(EditingCommands.ToggleBold, (sender, e) => ToggleBold()));
            AddColors();
            ShowNames();
            Text.LanguageChanged += (sender, e) => ShowNames();
            Clear();
            PanText.MouseEnter += (sender, e) => Motion.Fade(PanHover, 1, 150);
            PanText.MouseLeave += (sender, e) => Motion.Fade(PanHover, 0, 250);
            Box.GotKeyboardFocus += (sender, e) => Motion.Fade(PanFocus, 1, 150);
            Box.LostKeyboardFocus += (sender, e) =>
            {
                Motion.Fade(PanFocus, 0, 250);
                ShowColors(false);
            };
            IsVisibleChanged += (sender, e) => ShowColors(false);
        }

        /// <summary>Raised when the text or its format changes.</summary>
        public event EventHandler Changed;

        /// <summary>The written text with its format.</summary>
        internal RichPost Post => _post ?? (_post = RichPost.Read(Box.Document));

        /// <summary>Removes everything, including what could be undone.</summary>
        public void Clear() => Show(RichPost.Parse("", ""));

        internal void Show(RichPost post)
        {
            Fill(post, post.Text.Length, post.Text.Length);
            Box.IsUndoEnabled = false;
            Box.IsUndoEnabled = true;
        }

        public void FocusText() => Box.Focus();

        /// <summary>Draws red wavy lines under these parts of the text.</summary>
        public void Underline(IReadOnlyList<(int Start, int Length)> places) => WavyUnderline.Show(Box, places);

        /// <summary>Makes a box show the text of a post without the margins and spacing of a document.</summary>
        internal static void Prepare(RichTextBox box)
        {
            box.Document.PagePadding = new Thickness(0);
            box.Document.TextAlignment = TextAlignment.Left;
        }

        // ======================== Text ========================

        private int Start => RichPost.IndexOf(Box.Document, Box.Selection.Start);

        private int End => RichPost.IndexOf(Box.Document, Box.Selection.End);

        /// <summary>Shows a changed text as one step that can be undone.</summary>
        private void Fill(RichPost post, int start, int end)
        {
            double offset = Box.VerticalOffset;
            _filling = true;
            Box.BeginChange();
            try
            {
                post.Show(Box.Document, false);
                Box.Selection.Select(RichPost.PositionOf(Box.Document, start), RichPost.PositionOf(Box.Document, end));
            }
            finally
            {
                Box.EndChange();
                _filling = false;
            }
            Box.ScrollToVerticalOffset(offset);
            Box.UpdateLayout();
            var caret = Box.Selection.End.GetCharacterRect(LogicalDirection.Backward);
            if (!caret.IsEmpty && (caret.Bottom > Box.ActualHeight || caret.Top < 0))
                Box.ScrollToVerticalOffset(Box.VerticalOffset + (caret.Top < 0 ? caret.Top - 8 : caret.Bottom - Box.ActualHeight + 8));
            Refresh();
            Changed?.Invoke(this, EventArgs.Empty);
        }

        private void Box_TextChanged(object sender, TextChangedEventArgs e)
        {
            _post = null;
            ShowColors(false);
            if (_filling || LabHint == null)
                return;
            Refresh();
            Changed?.Invoke(this, EventArgs.Empty);
        }

        private void Box_SelectionChanged(object sender, RoutedEventArgs e)
        {
            if (!_filling && LabHint != null)
                Refresh();
        }

        private void Replace(int start, int end, string added) =>
            Fill(Post.Replaced(start, end, added), start + added.Length, start + added.Length);

        private void Box_PreviewKeyDown(object sender, KeyEventArgs e)
        {
            if (_choosing && e.Key == Key.Escape)
            {
                ShowColors(false);
                e.Handled = true;
                return;
            }
            int start = Start, end = End;
            bool plain = (Keyboard.Modifiers & (ModifierKeys.Control | ModifierKeys.Alt)) == 0;
            char kind = Post.LineOf(start, start);
            bool lineStart = start == end && start == Post.LineStart(start);
            if (e.Key == Key.Enter && plain)
            {
                bool empty = lineStart && (start == Post.Text.Length || Post.Text[start] == '\n');
                if (empty && (kind == RichPost.Bullet || kind == RichPost.Quote))
                    Fill(Post.Toggled(start, start, kind), start, start);
                else
                    Replace(start, end, "\n");
            }
            else if (e.Key == Key.Back && lineStart && kind != RichPost.Plain)
                Fill(Post.Toggled(start, start, kind), start, start);
            else if (e.Key == Key.Back && lineStart && start > 0)
                Replace(start - 1, start, "");
            else if (e.Key == Key.Delete && Keyboard.Modifiers == ModifierKeys.None && start == end && start < Post.Text.Length && Post.Text[start] == '\n')
                Replace(start, start + 1, "");
            else if ((e.Key == Key.Back || e.Key == Key.Delete) && Post.Text.IndexOf('\n', start, end - start) >= 0 && Keyboard.Modifiers != ModifierKeys.Shift)
                Replace(start, end, "");
            else
                return;
            e.Handled = true;
        }

        private void Box_Pasting(object sender, DataObjectPastingEventArgs e)
        {
            e.CancelCommand();
            if (e.IsDragDrop || !(e.SourceDataObject.GetData(DataFormats.UnicodeText, true) is string text))
                return;
            Replace(Start, End, text.Replace("\r\n", "\n").Replace('\r', '\n').Replace("\t", "    ").Replace("\0", ""));
        }

        // ======================== Format ========================

        /// <summary>Shows on the buttons the format of the selection or of the next characters.</summary>
        private void Refresh()
        {
            int start = Start, end = End;
            char kind = Post.LineOf(start, end);
            var mark = Current(start, end);
            ThemeMotion.SetShown(LabHint, Post.Text.Length == 0 && kind == RichPost.Plain);
            BtnHeading.IsChecked = kind == RichPost.Heading;
            BtnList.IsChecked = kind == RichPost.Bullet;
            BtnQuote.IsChecked = kind == RichPost.Quote;
            BtnCode.IsChecked = kind == RichPost.Code;
            BtnBold.IsChecked = kind == RichPost.Heading || mark.Bold;
            BtnStrike.IsChecked = mark.Strike;
            BtnColor.IsChecked = _choosing || mark.Color != default;
            BtnStrike.IsEnabled = BtnColor.IsEnabled = kind != RichPost.Code;
            BtnBold.IsEnabled = kind != RichPost.Code && kind != RichPost.Heading;
            ShowColor(mark.Color);
        }

        /// <summary>Shows the color of the text on its button and in the list of colors.</summary>
        private void ShowColor(char code)
        {
            if (code == _color)
                return;
            _color = code;
            if (code != default)
            {
                var color = RichPost.BrushOf(code).Color;
                if (!(ColorBar.Stroke is SolidColorBrush brush) || brush.IsFrozen || !Motion.Enabled)
                    ColorBar.Stroke = new SolidColorBrush(color);
                else
                    brush.BeginAnimation(SolidColorBrush.ColorProperty, new ColorAnimation(color, TimeSpan.FromMilliseconds(180)));
            }
            Motion.Fade(ColorBar, code == default ? 0 : 1, 180);
            foreach (Button button in ListColors.Children)
            {
                bool chosen = (char)button.Tag == code;
                var ring = (FrameworkElement)((Grid)button.Content).Children[0];
                Motion.Fade(ring, chosen ? 1 : 0, 150);
                Motion.Scale(ring, chosen ? 1 : 0.6, chosen ? 300 : 150);
            }
        }

        private RichPost.Mark Current(int start, int end)
        {
            if (Post.LineOf(start, end) == RichPost.Code)
                return default;
            if (start != end)
                return Post.MarkOf(start, end);
            return new RichPost.Mark
            {
                Bold = Box.Selection.GetPropertyValue(TextElement.FontWeightProperty) is FontWeight weight && weight >= FontWeights.SemiBold,
                Strike = Box.Selection.GetPropertyValue(Inline.TextDecorationsProperty) is TextDecorationCollection lines && lines.Count > 0,
                Color = RichPost.ColorOf(Box.Selection.GetPropertyValue(TextElement.ForegroundProperty)),
            };
        }

        private void Apply(DependencyProperty property, object value, Func<RichPost.Mark, RichPost.Mark> change)
        {
            int start = Start, end = End;
            Box.Focus();
            if (start != end)
                Fill(Post.Marked(start, end, change), start, end);
            else
                Box.Selection.ApplyPropertyValue(property, value);
            Refresh();
        }

        private void Line_Click(object sender, RoutedEventArgs e)
        {
            int start = Start, end = End;
            Box.Focus();
            Fill(Post.Toggled(start, end, ((string)((FrameworkElement)sender).Tag)[0]), start, end);
        }

        private void BtnBold_Click(object sender, RoutedEventArgs e) => ToggleBold();

        private void ToggleBold()
        {
            char kind = Post.LineOf(Start, End);
            if (kind == RichPost.Code || kind == RichPost.Heading)
                return;
            bool on = !Current(Start, End).Bold;
            Apply(TextElement.FontWeightProperty, on ? FontWeights.Bold : FontWeights.Normal, mark =>
            {
                mark.Bold = on;
                return mark;
            });
        }

        private void BtnStrike_Click(object sender, RoutedEventArgs e)
        {
            bool on = !Current(Start, End).Strike;
            Apply(Inline.TextDecorationsProperty, on ? TextDecorations.Strikethrough : new TextDecorationCollection(), mark =>
            {
                mark.Strike = on;
                return mark;
            });
        }

        private void BtnColor_Click(object sender, RoutedEventArgs e)
        {
            bool open = !_choosing;
            Box.Focus();
            ShowColors(open);
        }

        /// <summary>Opens or closes the list of colors; a click elsewhere closes it as well.</summary>
        private void ShowColors(bool shown)
        {
            if (shown == _choosing)
                return;
            _choosing = shown;
            if (shown)
            {
                _window = Window.GetWindow(this);
                if (_window != null)
                    _window.PreviewMouseDown += Window_PreviewMouseDown;
                if (PanColors.Visibility != Visibility.Visible)
                    Motion.Cascade(ListColors.Children.Cast<Button>().Select(button => (FrameworkElement)button.Content));
            }
            else if (_window != null)
                _window.PreviewMouseDown -= Window_PreviewMouseDown;
            PanColors.IsHitTestVisible = shown;
            Motion.Unfold(PanColors, shown);
            Refresh();
        }

        private void Window_PreviewMouseDown(object sender, MouseButtonEventArgs e)
        {
            if (!PanColors.IsMouseOver && !BtnColor.IsMouseOver)
                ShowColors(false);
        }

        private void AddColors()
        {
            AddColor(default);
            foreach (var color in RichPost.Colors)
                AddColor(color.Code);
        }

        private void AddColor(char code)
        {
            var dot = new Ellipse { Width = 16, Height = 16 };
            if (code == default)
                dot.SetResourceReference(Shape.FillProperty, "Brush1");
            else
                dot.Fill = RichPost.BrushOf(code);
            var ring = new Ellipse { Width = 24, Height = 24, StrokeThickness = 1.6, Opacity = 0 };
            ring.SetResourceReference(Shape.StrokeProperty, "Brush3");
            var button = new Button { Padding = new Thickness(3), Focusable = false, Content = new Grid { Children = { ring, dot } }, Tag = code };
            button.SetResourceReference(StyleProperty, "PclEntry");
            button.Click += (sender, e) =>
            {
                ShowColors(false);
                Apply(TextElement.ForegroundProperty, code == default ? FindResource("Brush1") : RichPost.BrushOf(code), mark =>
                {
                    mark.Color = code;
                    return mark;
                });
            };
            ListColors.Children.Add(button);
        }

        private void ShowNames()
        {
            LabHint.Text = Text.Get("Forum.BodyHint");
            AutomationProperties.SetName(Box, LabHint.Text);
            foreach (var (button, name) in new (ToggleButton, string)[]
                     {
                         (BtnHeading, "Heading"), (BtnBold, "Bold"), (BtnColor, "Color"), (BtnList, "List"), (BtnQuote, "Quote"), (BtnCode, "Code"), (BtnStrike, "Strike"),
                     })
                AutomationProperties.SetName(button, Text.Get("Forum.Rich." + name));
            for (int index = 0; index < ListColors.Children.Count; index++)
            {
                var button = (Button)ListColors.Children[index];
                string name = Text.Get("Forum.Rich.Color." + (index == 0 ? "Default" : RichPost.Colors[index - 1].Name));
                button.ToolTip = name;
                AutomationProperties.SetName(button, name);
            }
        }
    }
}
