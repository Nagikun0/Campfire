using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace Campfire.Online
{
    /// <summary>Finds the refused parts named by the service in the text they were written in.</summary>
    internal static class BlockedWords
    {
        private const string Sticker = @"\[[^\[\]\s]{1,12}\]";

        /// <summary>The refused parts in an answer of the service.</summary>
        public static IReadOnlyList<string> Of(Dictionary<string, object> answer) =>
            answer.TryGetValue("words", out var value) && value is object[] words ? words.OfType<string>().ToArray() : Array.Empty<string>();

        /// <summary>Places of the words in the text, in order and without overlaps.</summary>
        public static IReadOnlyList<(int Start, int Length)> Find(string text, IReadOnlyList<string> words)
        {
            var marked = new bool[text.Length];
            foreach (string word in words)
            {
                string pattern = PatternOf(word);
                if (pattern.Length == 0)
                    continue;
                foreach (Match match in Regex.Matches(text, pattern, RegexOptions.CultureInvariant))
                {
                    for (int at = match.Index; at < match.Index + match.Length; at++)
                        marked[at] = true;
                }
            }
            var places = new List<(int, int)>();
            for (int at = 0; at < marked.Length; at++)
            {
                if (!marked[at])
                    continue;
                int start = at;
                while (at < marked.Length && marked[at])
                    at++;
                places.Add((start, at - start));
            }
            return places;
        }

        /// <summary>The parts of the places inside one section of the text, counted from its start.</summary>
        public static IReadOnlyList<(int Start, int Length)> Within(IReadOnlyList<(int Start, int Length)> places, int start, int length) =>
            places.Select(place => (Start: Math.Max(place.Start, start), End: Math.Min(place.Start + place.Length, start + length)))
                .Where(place => place.End > place.Start).Select(place => (place.Start - start, place.End - place.Start)).ToArray();

        /// <summary>A pattern for a word; blanks match any blanks, and stickers may stand between the characters.</summary>
        private static string PatternOf(string word)
        {
            word = word.Trim();
            var pattern = new StringBuilder();
            for (int at = 0; at < word.Length; at++)
            {
                if (char.IsWhiteSpace(word[at]))
                {
                    pattern.Append(@"(?:\s|" + Sticker + ")+");
                    while (char.IsWhiteSpace(word[at + 1]))
                        at++;
                    continue;
                }
                if (at > 0 && !char.IsWhiteSpace(word[at - 1]) && !char.IsLowSurrogate(word[at]))
                    pattern.Append("(?:" + Sticker + ")*");
                pattern.Append(Regex.Escape(word[at].ToString()));
            }
            bool latin = word.Length > 0 && word.All(c => c < 128 && char.IsLetterOrDigit(c));
            return latin ? "(?<![A-Za-z0-9])" + pattern + "(?![A-Za-z0-9])" : pattern.ToString();
        }
    }
}
