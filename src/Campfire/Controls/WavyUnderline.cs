using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Media;

namespace Campfire.Controls
{
    /// <summary>Red wavy lines under parts of the text in a text box.</summary>
    internal sealed class WavyUnderline : Adorner
    {
        private const double Wave = 4, Depth = 2;
        private static readonly ConditionalWeakTable<TextBoxBase, WavyUnderline> Shown = new ConditionalWeakTable<TextBoxBase, WavyUnderline>();

        private readonly TextBoxBase _box;
        private readonly AdornerLayer _layer;
        private IReadOnlyList<(int Start, int Length)> _places;
        private Geometry _line;

        private WavyUnderline(TextBoxBase box, UIElement view, AdornerLayer layer) : base(view)
        {
            _box = box;
            _layer = layer;
            IsHitTestVisible = false;
            layer.Add(this);
            box.AddHandler(ScrollViewer.ScrollChangedEvent, (ScrollChangedEventHandler)Box_Changed);
            box.SizeChanged += Box_Changed;
        }

        /// <summary>Underlines these parts of the text; an empty list removes the lines.</summary>
        public static void Show(TextBoxBase box, IReadOnlyList<(int Start, int Length)> places)
        {
            Shown.TryGetValue(box, out var lines);
            if (places.Count == 0)
            {
                lines?.Remove();
                return;
            }
            box.UpdateLayout();
            if (lines == null)
            {
                var view = (box.Template?.FindName("PART_ContentHost", box) as ScrollViewer)?.Content as UIElement;
                var layer = view == null ? null : AdornerLayer.GetAdornerLayer(view);
                if (layer == null)
                    return;
                lines = new WavyUnderline(box, view, layer);
                Shown.Add(box, lines);
                if (Motion.Enabled)
                {
                    lines.Opacity = 0;
                    Motion.Fade(lines, 1, 200);
                }
            }
            lines._places = places;
            lines.Locate();
        }

        private void Remove()
        {
            _box.RemoveHandler(ScrollViewer.ScrollChangedEvent, (ScrollChangedEventHandler)Box_Changed);
            _box.SizeChanged -= Box_Changed;
            _layer.Remove(this);
            Shown.Remove(_box);
        }

        private void Box_Changed(object sender, EventArgs e) => Locate();

        /// <summary>Finds where the lines are at the moment.</summary>
        private void Locate()
        {
            var line = new StreamGeometry();
            using (var context = line.Open())
            {
                var toView = _box.TransformToDescendant(AdornedElement);
                foreach (var (start, length) in _places)
                    Draw(context, Enumerable.Range(start, length).Select(PlaceOf), toView);
            }
            line.Freeze();
            _line = line;
            InvalidateVisual();
        }

        /// <summary>The place of a character in the box; empty for line breaks.</summary>
        private Rect PlaceOf(int index)
        {
            Rect left, right;
            if (_box is TextBox box)
            {
                if (index >= box.Text.Length || box.Text[index] == '\n' || box.Text[index] == '\r')
                    return Rect.Empty;
                left = box.GetRectFromCharacterIndex(index);
                right = box.GetRectFromCharacterIndex(index, true);
            }
            else
            {
                var document = ((RichTextBox)_box).Document;
                left = RichPost.PositionOf(document, index).GetCharacterRect(LogicalDirection.Forward);
                right = RichPost.PositionOf(document, index + 1).GetCharacterRect(LogicalDirection.Backward);
            }
            return Join(left, right);
        }

        /// <summary>The place of a character between its two edges; empty when it has no width.</summary>
        private static Rect Join(Rect left, Rect right) =>
            left.IsEmpty || right.IsEmpty || right.X <= left.X || Math.Abs(right.Top - left.Top) > left.Height / 2 ? Rect.Empty : new Rect(left.TopLeft, right.BottomRight);

        /// <summary>Draws one line under the characters of each row.</summary>
        private static void Draw(StreamGeometryContext context, IEnumerable<Rect> characters, GeneralTransform transform)
        {
            var row = Rect.Empty;
            foreach (var place in characters.Where(place => !place.IsEmpty))
            {
                if (!row.IsEmpty && Math.Abs(place.Bottom - row.Bottom) > place.Height / 2)
                {
                    Draw(context, transform.TransformBounds(row));
                    row = Rect.Empty;
                }
                row.Union(place);
            }
            if (!row.IsEmpty)
                Draw(context, transform.TransformBounds(row));
        }

        private static void Draw(StreamGeometryContext context, Rect row)
        {
            double y = row.Bottom - Depth / 2 - 0.5;
            context.BeginFigure(new Point(row.Left, y), false, false);
            bool up = false;
            for (double x = row.Left; x < row.Right; x += Wave / 2, up = !up)
                context.QuadraticBezierTo(new Point(x + Wave / 4, y + (up ? -Depth : Depth)), new Point(x + Wave / 2, y), true, true);
        }

        protected override void OnRender(DrawingContext drawing)
        {
            if (_line != null)
                drawing.DrawGeometry(null, new Pen((Brush)_box.FindResource("BrushRed"), 1), _line);
        }

        /// <summary>The lines under some runs of a text block; lies above the text block at the same place.</summary>
        internal sealed class Layer : FrameworkElement
        {
            private IReadOnlyList<Run> _runs = Array.Empty<Run>();

            public Layer()
            {
                IsHitTestVisible = false;
            }

            public void Show(IReadOnlyList<Run> runs)
            {
                _runs = runs;
                InvalidateVisual();
            }

            protected override void OnRender(DrawingContext drawing)
            {
                var line = new StreamGeometry();
                using (var context = line.Open())
                {
                    foreach (var run in _runs)
                    {
                        var characters = Enumerable.Range(0, run.Text.Length).Select(at => Join(
                            run.ContentStart.GetPositionAtOffset(at).GetCharacterRect(LogicalDirection.Forward),
                            run.ContentStart.GetPositionAtOffset(at + 1).GetCharacterRect(LogicalDirection.Backward)));
                        Draw(context, characters, Transform.Identity);
                    }
                }
                drawing.DrawGeometry(null, new Pen((Brush)FindResource("BrushRed"), 1), line);
            }
        }
    }
}
