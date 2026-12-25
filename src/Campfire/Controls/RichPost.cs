using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Documents;
using System.Windows.Media;

namespace Campfire.Controls
{
    /// <summary>
    /// Text of a post with its format: marks for every character and a kind for every line. As text the format is a list of
    /// parts, each a letter with a start and a length, separated by spaces.
    /// </summary>
    internal sealed class RichPost
    {
        public const char Plain = ' ', Heading = 'h', Bullet = 'u', Quote = 'q', Code = 'c';

        /// <summary>Format of one character; <see cref="Color"/> is a letter of <see cref="Colors"/> or 0.</summary>
        public struct Mark : IEquatable<Mark>
        {
            public bool Bold, Strike;
            public char Color;

            public bool Equals(Mark other) => Bold == other.Bold && Strike == other.Strike && Color == other.Color;
            public override bool Equals(object other) => other is Mark mark && Equals(mark);
            public override int GetHashCode() => Color * 4 + (Bold ? 2 : 0) + (Strike ? 1 : 0);
        }

        /// <summary>The text colors: red, orange, green, blue and purple.</summary>
        public static readonly IReadOnlyList<(char Code, string Name, SolidColorBrush Brush)> Colors = new[]
        {
            ('r', "Red", Paint(0xE5, 0x48, 0x4D)),
            ('o', "Orange", Paint(0xE8, 0x73, 0x0C)),
            ('g', "Green", Paint(0x2E, 0x9E, 0x5B)),
            ('l', "Blue", Paint(0x2F, 0x7C, 0xF6)),
            ('p', "Purple", Paint(0x9A, 0x6A, 0xEB)),
        };

        private static readonly Regex Part = new Regex("^([a-z])([0-9]{1,5}),([0-9]{1,5})$");

        private readonly List<Mark> _marks;
        private readonly List<char> _lines;

        private RichPost(string text, List<Mark> marks, List<char> lines)
        {
            Text = text;
            _marks = marks;
            _lines = lines;
        }

        public string Text { get; }

        private static SolidColorBrush Paint(byte red, byte green, byte blue)
        {
            var brush = new SolidColorBrush(Color.FromRgb(red, green, blue));
            brush.Freeze();
            return brush;
        }

        // ======================== Format as text ========================

        /// <summary>Reads a text with its format; parts that are not known or do not fit are left out.</summary>
        public static RichPost Parse(string text, string style)
        {
            text = (text ?? "").Replace("\r\n", "\n").Replace('\r', '\n');
            var marks = new Mark[text.Length];
            var lines = Enumerable.Repeat(Plain, text.Count(c => c == '\n') + 1).ToList();
            foreach (string piece in (style ?? "").Split(' '))
            {
                var match = Part.Match(piece);
                if (!match.Success)
                    continue;
                char code = match.Groups[1].Value[0];
                int start = int.Parse(match.Groups[2].Value), end = Math.Min(text.Length, start + int.Parse(match.Groups[3].Value));
                if (code == Heading || code == Bullet || code == Quote || code == Code)
                {
                    for (int line = 0, at = 0; line < lines.Count; line++)
                    {
                        if (at >= start && at < end)
                            lines[line] = code;
                        at = LineEnd(text, at) + 1;
                    }
                    continue;
                }
                for (int at = start; at < end; at++)
                {
                    if (code == 'b')
                        marks[at].Bold = true;
                    else if (code == 's')
                        marks[at].Strike = true;
                    else if (Colors.Any(color => color.Code == code))
                        marks[at].Color = code;
                }
            }
            return new RichPost(text, marks.ToList(), lines);
        }

        /// <summary>The format as text.</summary>
        public string Style
        {
            get
            {
                var parts = new List<string>();
                var shown = _marks.ToArray();
                for (int line = 0, start = 0; line < _lines.Count; line++)
                {
                    int first = start, end = LineEnd(Text, start);
                    while (line + 1 < _lines.Count && _lines[line + 1] == _lines[line])
                    {
                        line++;
                        end = LineEnd(Text, end + 1);
                    }
                    if (_lines[line] != Plain && end > first)
                        parts.Add(_lines[line].ToString() + first + "," + (end - first));
                    if (_lines[line] == Code)
                        Array.Clear(shown, first, end - first);
                    start = end + 1;
                }
                void AddRanges(char code, Func<Mark, bool> has)
                {
                    int start = -1;
                    for (int at = 0; at <= shown.Length; at++)
                    {
                        bool on = at < shown.Length && has(shown[at]);
                        if (on && start < 0)
                            start = at;
                        if (on || start < 0)
                            continue;
                        parts.Add(code.ToString() + start + "," + (at - start));
                        start = -1;
                    }
                }
                AddRanges('b', mark => mark.Bold);
                AddRanges('s', mark => mark.Strike);
                foreach (var color in Colors)
                    AddRanges(color.Code, mark => mark.Color == color.Code);
                return string.Join(" ", parts);
            }
        }

        // ======================== Changes ========================

        private static int LineEnd(string text, int start)
        {
            int end = text.IndexOf('\n', start);
            return end < 0 ? text.Length : end;
        }

        private int LineAt(int index) => Text.Take(index).Count(c => c == '\n');

        public int LineStart(int index) => index == 0 ? 0 : Text.LastIndexOf('\n', index - 1) + 1;

        /// <summary>The kind of all lines touched by the selection; <see cref="Plain"/> when they differ.</summary>
        public char LineOf(int start, int end)
        {
            int first = LineAt(start), last = LineAt(end);
            return _lines.Skip(first).Take(last - first + 1).Distinct().Count() == 1 ? _lines[first] : Plain;
        }

        public bool Touches(char kind, int start, int end)
        {
            int first = LineAt(start), last = LineAt(end);
            return _lines.Skip(first).Take(last - first + 1).Contains(kind);
        }

        /// <summary>What all characters of the selection share.</summary>
        public Mark MarkOf(int start, int end)
        {
            var chosen = _marks.Skip(start).Take(end - start).Where((mark, index) => Text[start + index] != '\n').ToList();
            if (chosen.Count == 0)
                return default;
            return new Mark
            {
                Bold = chosen.All(mark => mark.Bold),
                Strike = chosen.All(mark => mark.Strike),
                Color = chosen.All(mark => mark.Color == chosen[0].Color) ? chosen[0].Color : default,
            };
        }

        public RichPost Marked(int start, int end, Func<Mark, Mark> change) =>
            new RichPost(Text, _marks.Select((mark, index) => index >= start && index < end ? change(mark) : mark).ToList(), _lines);

        /// <summary>Gives the lines touched by the selection a kind, or makes them plain when all have it.</summary>
        public RichPost Toggled(int start, int end, char kind)
        {
            char target = LineOf(start, end) == kind ? Plain : kind;
            int first = LineAt(start), last = LineAt(end);
            return new RichPost(Text, _marks, _lines.Select((old, index) => index >= first && index <= last ? target : old).ToList());
        }

        /// <summary>
        /// Replaces a part of the text. New lines continue the kind of their line, except after a heading. Marks continue up to
        /// the first line break.
        /// </summary>
        public RichPost Replaced(int start, int end, string added)
        {
            int first = LineAt(start), last = LineAt(end), lineStart = LineStart(start);
            char kind = _lines[first];
            bool atStart = start == lineStart, empty = lineStart == LineEnd(Text, lineStart);
            int breaks = added.Count(c => c == '\n');
            char opening = last > first && empty && breaks == 0 ? _lines[last] : breaks > 0 && atStart && kind == Heading ? Plain : kind;
            var following = Enumerable.Range(1, breaks).Select(index => kind != Heading || (atStart && index == breaks) ? kind : Plain);
            var typed = start > lineStart ? _marks[start - 1] : default;
            int plainFrom = added.IndexOf('\n');
            return new RichPost(
                Text.Substring(0, start) + added + Text.Substring(end),
                _marks.Take(start).Concat(added.Select((c, index) => plainFrom < 0 || index < plainFrom ? typed : default)).Concat(_marks.Skip(end)).ToList(),
                _lines.Take(first).Concat(new[] { opening }).Concat(following).Concat(_lines.Skip(last + 1)).ToList());
        }

        // ======================== Document ========================

        private static readonly Dictionary<char, Style> LineStyles = new Dictionary<char, Style>
        {
            [Plain] = LineStyle(),
            [Bullet] = LineStyle(),
            [Heading] = LineStyle((TextElement.FontSizeProperty, 16.0), (TextElement.FontWeightProperty, FontWeights.Bold), (Block.LineHeightProperty, 28.0)),
            [Quote] = LineStyle((TextElement.ForegroundProperty, new DynamicResourceExtension("BrushGray3"))),
            [Code] = LineStyle(
                (TextElement.FontFamilyProperty, new DynamicResourceExtension("FontCode")),
                (TextElement.FontSizeProperty, 13.0),
                (Block.LineHeightProperty, 21.0)),
        };

        private static Style LineStyle(params (DependencyProperty Property, object Value)[] setters)
        {
            var style = new Style(typeof(Paragraph));
            style.Setters.Add(new Setter(Block.MarginProperty, new Thickness(0)));
            if (setters.All(setter => setter.Property != Block.LineHeightProperty))
                style.Setters.Add(new Setter(Block.LineHeightProperty, 24.0));
            foreach (var (property, value) in setters)
                style.Setters.Add(new Setter(property, value));
            return style;
        }

        /// <summary>Fills a document with the text; <paramref name="spaced"/> leaves room between parts of different kinds.</summary>
        public void Show(FlowDocument document, bool spaced)
        {
            document.Blocks.Clear();
            List list = null;
            Section section = null;
            for (int line = 0, start = 0; line < _lines.Count; line++)
            {
                char kind = _lines[line];
                int end = LineEnd(Text, start);
                var paragraph = new Paragraph { Style = LineStyles[kind] };
                for (int from = start; from < end;)
                {
                    int to = from + 1;
                    while (to < end && (kind == Code || _marks[to].Equals(_marks[from])))
                        to++;
                    var run = new Run(Text.Substring(from, to - from));
                    if (kind != Code)
                        Apply(run, _marks[from]);
                    paragraph.Inlines.Add(run);
                    from = to;
                }
                bool continues = line > 0 && _lines[line - 1] == kind;
                double space = spaced && line > 0 && !continues ? 8 : 0;
                if (kind == Bullet)
                {
                    if (!continues)
                    {
                        list = new List { MarkerStyle = TextMarkerStyle.Disc, MarkerOffset = 8, Margin = new Thickness(0, space, 0, 0), Padding = new Thickness(20, 0, 0, 0) };
                        document.Blocks.Add(list);
                    }
                    list.ListItems.Add(new ListItem(paragraph));
                }
                else if (kind == Code || kind == Quote)
                {
                    if (!continues)
                    {
                        section = new Section { Margin = new Thickness(0, space, 0, 0) };
                        if (kind == Code)
                        {
                            section.Padding = spaced ? new Thickness(12, 8, 12, 8) : new Thickness(10, 4, 10, 4);
                            section.SetResourceReference(TextElement.BackgroundProperty, "Brush7");
                        }
                        else
                        {
                            section.Padding = new Thickness(10, 0, 0, 0);
                            section.BorderThickness = new Thickness(3, 0, 0, 0);
                            section.SetResourceReference(Block.BorderBrushProperty, "Brush5");
                        }
                        document.Blocks.Add(section);
                    }
                    section.Blocks.Add(paragraph);
                }
                else
                {
                    if (space > 0)
                        paragraph.Margin = new Thickness(0, space, 0, 0);
                    document.Blocks.Add(paragraph);
                }
                start = end + 1;
            }
        }

        private static void Apply(Run run, Mark mark)
        {
            if (mark.Bold)
                run.FontWeight = FontWeights.Bold;
            if (mark.Strike)
                run.TextDecorations = TextDecorations.Strikethrough;
            if (mark.Color != default)
                run.Foreground = BrushOf(mark.Color);
        }

        public static SolidColorBrush BrushOf(char color) => Colors.First(entry => entry.Code == color).Brush;

        public static char ColorOf(object brush) =>
            brush is SolidColorBrush solid ? Colors.FirstOrDefault(entry => entry.Brush.Color == solid.Color).Code : default;

        /// <summary>Reads the text with its format from a document.</summary>
        public static RichPost Read(FlowDocument document)
        {
            var text = new StringBuilder();
            var marks = new List<Mark>();
            var lines = new List<char>();
            foreach (var paragraph in Paragraphs(document.Blocks))
            {
                if (lines.Count > 0)
                {
                    text.Append('\n');
                    marks.Add(default);
                }
                lines.Add(KindOf(paragraph));
                foreach (var run in Runs(paragraph.Inlines))
                {
                    text.Append(run.Text);
                    marks.AddRange(Enumerable.Repeat(MarkOf(run), run.Text.Length));
                }
            }
            if (lines.Count == 0)
                lines.Add(Plain);
            JoinLines(text, marks);
            return new RichPost(text.ToString(), marks, lines);
        }

        /// <summary>Gives line breaks the marks that the text before and after them share.</summary>
        private static void JoinLines(StringBuilder text, List<Mark> marks)
        {
            for (int at = 1; at < marks.Count; at++)
            {
                if (text[at] != '\n')
                    continue;
                int next = at + 1;
                while (next < marks.Count && text[next] == '\n')
                    next++;
                if (next == marks.Count)
                    return;
                Mark before = marks[at - 1], after = marks[next];
                marks[at] = new Mark { Bold = before.Bold && after.Bold, Strike = before.Strike && after.Strike, Color = before.Color == after.Color ? before.Color : default };
            }
        }

        private static char KindOf(Paragraph paragraph) =>
            paragraph.Parent is ListItem ? Bullet : LineStyles.FirstOrDefault(entry => entry.Key != Bullet && entry.Value == paragraph.Style).Key is char kind && kind != default ? kind : Plain;

        private static Mark MarkOf(Run run)
        {
            var mark = new Mark();
            object weight = DependencyProperty.UnsetValue, brush = DependencyProperty.UnsetValue;
            for (DependencyObject element = run; element is Inline inline; element = inline.Parent)
            {
                if (weight == DependencyProperty.UnsetValue)
                    weight = inline.ReadLocalValue(TextElement.FontWeightProperty);
                if (brush == DependencyProperty.UnsetValue)
                    brush = inline.ReadLocalValue(TextElement.ForegroundProperty);
                mark.Strike |= inline.TextDecorations?.Any(line => line.Location == TextDecorationLocation.Strikethrough) == true;
            }
            mark.Bold = weight is FontWeight value && value >= FontWeights.SemiBold;
            mark.Color = ColorOf(brush);
            return mark;
        }

        private static IEnumerable<Paragraph> Paragraphs(IEnumerable<Block> blocks)
        {
            foreach (var block in blocks)
            {
                if (block is Paragraph paragraph)
                    yield return paragraph;
                var inner = block is List list ? list.ListItems.SelectMany(item => Paragraphs(item.Blocks))
                    : block is Section section ? Paragraphs(section.Blocks) : Enumerable.Empty<Paragraph>();
                foreach (var child in inner)
                    yield return child;
            }
        }

        private static IEnumerable<Run> Runs(IEnumerable<Inline> inlines) =>
            inlines.SelectMany(inline => inline is Run run ? new[] { run } : inline is Span span ? Runs(span.Inlines) : Enumerable.Empty<Run>());

        // ======================== Positions ========================

        /// <summary>The index in the text of a position in the document.</summary>
        public static int IndexOf(FlowDocument document, TextPointer position)
        {
            int index = 0;
            foreach (var paragraph in Paragraphs(document.Blocks))
            {
                if (position.CompareTo(paragraph.ContentEnd) > 0)
                {
                    index += Runs(paragraph.Inlines).Sum(run => run.Text.Length) + 1;
                    continue;
                }
                foreach (var run in Runs(paragraph.Inlines))
                {
                    if (position.CompareTo(run.ContentEnd) >= 0)
                        index += run.Text.Length;
                    else if (position.CompareTo(run.ContentStart) > 0)
                        return index + run.ContentStart.GetOffsetToPosition(position);
                    else
                        return index;
                }
                return index;
            }
            return Math.Max(0, index - 1);
        }

        /// <summary>The position in the document of an index in the text.</summary>
        public static TextPointer PositionOf(FlowDocument document, int index)
        {
            foreach (var paragraph in Paragraphs(document.Blocks))
            {
                int length = Runs(paragraph.Inlines).Sum(run => run.Text.Length);
                if (index > length)
                {
                    index -= length + 1;
                    continue;
                }
                foreach (var run in Runs(paragraph.Inlines))
                {
                    if (index <= run.Text.Length)
                        return run.ContentStart.GetPositionAtOffset(index);
                    index -= run.Text.Length;
                }
                return paragraph.ContentStart;
            }
            return document.ContentEnd;
        }
    }
}
