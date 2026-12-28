using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using Campfire.Controls;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>Mentions in comments: the list of names while typing and the marked names in the text.</summary>
    public partial class ForumPage
    {
        private static readonly Regex MentionStart = new Regex(@"[@＠]([^@＠\s\[\]]{0,20})$", RegexOptions.CultureInvariant);
        private const int MentionRows = 6;

        private Popup _popMentions;
        private StackPanel _listMentions;
        private int _mention;

        /// <summary>Who can be mentioned: the writers in the loaded post and the friends.</summary>
        private List<Person> Mentionable()
        {
            var writers = _comments.Concat(_replies.Values.SelectMany(replies => replies.Comments));
            return new[] { _post?.Author }
                .Concat(writers.SelectMany(comment => new[] { comment.Author, comment.ReplyTo }))
                .Concat(FriendService.Friends)
                .Where(person => person != null && person.Id != FriendService.Me?.Id && !string.IsNullOrEmpty(person.Nickname))
                .GroupBy(person => person.Id)
                .Select(group => group.First())
                .ToList();
        }

        /// <summary>Ids of the people the text names.</summary>
        private List<string> Mentioned(string body) => Mentionable()
            .Where(person => body.IndexOf("@" + person.Nickname, StringComparison.Ordinal) >= 0 ||
                body.IndexOf("＠" + person.Nickname, StringComparison.Ordinal) >= 0)
            .Select(person => person.Id)
            .ToList();

        private Match TypedMention() => TxtComment.SelectionLength > 0 ? Match.Empty
            : MentionStart.Match(TxtComment.Text.Substring(0, TxtComment.CaretIndex));

        private void UpdateMentions()
        {
            var match = TxtComment.IsKeyboardFocused ? TypedMention() : Match.Empty;
            var people = match.Success
                ? Mentionable().Where(person => person.Nickname.IndexOf(match.Groups[1].Value, StringComparison.CurrentCultureIgnoreCase) >= 0).Take(MentionRows).ToList()
                : new List<Person>();
            if (people.Count == 0)
            {
                if (_popMentions != null) _popMentions.IsOpen = false;
                return;
            }
            if (_popMentions == null) CreateMentions();
            _listMentions.Children.Clear();
            foreach (var person in people) _listMentions.Children.Add(MentionRow(person));
            SelectMention(0);
            _popMentions.PopupAnimation = Motion.Enabled ? PopupAnimation.Fade : PopupAnimation.None;
            _popMentions.IsOpen = true;
        }

        private void CreateMentions()
        {
            _listMentions = new StackPanel();
            var frame = new Border { Width = 220, Margin = new Thickness(8), Padding = new Thickness(4), CornerRadius = new CornerRadius(6), BorderThickness = new Thickness(1), Child = _listMentions };
            frame.SetResourceReference(Border.BackgroundProperty, "BrushSurface");
            frame.SetResourceReference(Border.BorderBrushProperty, "Brush6");
            _popMentions = new Popup { PlacementTarget = TxtComment, Placement = PlacementMode.Top, StaysOpen = false, AllowsTransparency = true, Child = frame };
        }

        private Button MentionRow(Person person)
        {
            var line = new DockPanel();
            line.Children.Add(new AvatarView(person, 24) { VerticalAlignment = VerticalAlignment.Center });
            line.Children.Add(new TextBlock { Text = person.Nickname, FontSize = 13, Margin = new Thickness(8, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis });
            var row = new Button { Style = (Style)FindResource("PclEntry"), Padding = new Thickness(8, 5, 8, 5), Focusable = false, Content = line, Tag = person.Nickname };
            row.Click += (sender, e) => PickMention((string)((Button)sender).Tag);
            return row;
        }

        private void SelectMention(int index)
        {
            int count = _listMentions.Children.Count;
            _mention = (index + count) % count;
            for (int i = 0; i < count; i++)
                FriendsMotion.Paint((Button)_listMentions.Children[i], BackgroundProperty, i == _mention ? "Brush7" : null);
        }

        private void PickMention(string nickname)
        {
            _popMentions.IsOpen = false;
            var match = TypedMention();
            if (!match.Success) return;
            TxtComment.Select(match.Index, TxtComment.CaretIndex - match.Index);
            TxtComment.SelectedText = "@" + nickname + " ";
            TxtComment.Select(match.Index + nickname.Length + 2, 0);
            TxtComment.Focus();
        }

        /// <summary>Handles the keys of the open list; returns whether the key was used.</summary>
        private bool MentionKey(Key key)
        {
            if (_popMentions?.IsOpen != true) return false;
            if (key == Key.Up || key == Key.Down)
                SelectMention(_mention + (key == Key.Up ? -1 : 1));
            else if ((key == Key.Enter && Keyboard.Modifiers == ModifierKeys.None) || key == Key.Tab)
                PickMention((string)((Button)_listMentions.Children[_mention]).Tag);
            else if (key == Key.Escape)
                _popMentions.IsOpen = false;
            else
                return false;
            return true;
        }

        /// <summary>A read-only text of the comment with the mentioned names as links to their cards.</summary>
        private RichTextBox MentionBody(ForumComment comment)
        {
            var paragraph = new Paragraph { Margin = new Thickness(0) };
            string body = comment.Body;
            var places = comment.Mentions
                .SelectMany(person => Places(body, person.Nickname).Select(start => (Start: start, Length: person.Nickname.Length + 1, Person: person)))
                .OrderBy(place => place.Start);
            int done = 0;
            foreach (var place in places)
            {
                if (place.Start < done) continue;
                paragraph.Inlines.Add(new Run(body.Substring(done, place.Start - done)));
                var link = new Hyperlink(new Run(body.Substring(place.Start, place.Length))) { TextDecorations = null, Focusable = false };
                link.SetResourceReference(TextElement.ForegroundProperty, "Brush2");
                var person = place.Person;
                link.Click += (sender, e) =>
                {
                    if (FriendService.Community && Window.GetWindow(this) is MainWindow window)
                        window.Drawer.Open(person, false, null);
                };
                paragraph.Inlines.Add(link);
                done = place.Start + place.Length;
            }
            paragraph.Inlines.Add(new Run(body.Substring(done)));
            var box = new RichTextBox { FontSize = 13, Margin = new Thickness(0, 4, 0, 0), IsDocumentEnabled = true };
            box.Document = new FlowDocument(paragraph) { PagePadding = new Thickness(0) };
            MakeReadOnly(box);
            return box;
        }

        /// <summary>Where "@name" stands in <paramref name="body"/>.</summary>
        private static IEnumerable<int> Places(string body, string name)
        {
            if (string.IsNullOrEmpty(name)) yield break;
            for (int at = body.IndexOf(name, StringComparison.Ordinal); at >= 0; at = body.IndexOf(name, at + 1, StringComparison.Ordinal))
                if (at > 0 && (body[at - 1] == '@' || body[at - 1] == '＠'))
                    yield return at - 1;
        }
    }
}
