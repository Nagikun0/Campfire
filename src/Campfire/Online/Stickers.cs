using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace Campfire.Online
{
    /// <summary>The built-in chat stickers. In a message each one is written as its name in square brackets.</summary>
    internal static class Stickers
    {
        private const string UsedKey = "stickers.used";
        private const int UsedLimit = 24;
        private static readonly Regex Token = new Regex(@"\[([^\[\]\s]{1,12})\]", RegexOptions.CultureInvariant);
        private static readonly Dictionary<string, string> Files = new Dictionary<string, string>();
        private static readonly Dictionary<string, ImageSource> Images = new Dictionary<string, ImageSource>();
        private static List<string> _names;

        /// <summary>Names of all stickers in display order.</summary>
        public static IReadOnlyList<string> Names
        {
            get
            {
                if (_names != null)
                    return _names;
                _names = new List<string>();
                using (var reader = new StreamReader(Application.GetResourceStream(new Uri("Assets/Stickers/list.txt", UriKind.Relative)).Stream))
                {
                    for (string line = reader.ReadLine(); line != null; line = reader.ReadLine())
                    {
                        int split = line.IndexOf(' ');
                        if (split <= 0)
                            continue;
                        string name = line.Substring(split + 1);
                        Files[name] = line.Substring(0, split);
                        _names.Add(name);
                    }
                }
                return _names;
            }
        }

        public static bool Exists(string name) => Names.Count > 0 && Files.ContainsKey(name);

        /// <summary>The picture of a sticker.</summary>
        public static ImageSource Image(string name)
        {
            if (Images.TryGetValue(name, out var image))
                return image;
            var bitmap = new BitmapImage();
            bitmap.BeginInit();
            bitmap.UriSource = new Uri("pack://application:,,,/Assets/Stickers/" + Files[name] + ".png", UriKind.Absolute);
            bitmap.CacheOption = BitmapCacheOption.OnLoad;
            bitmap.EndInit();
            bitmap.Freeze();
            return Images[name] = bitmap;
        }

        /// <summary>Splits a message into plain text and stickers, in order.</summary>
        public static List<(string Text, string Sticker)> Split(string message)
        {
            var parts = new List<(string Text, string Sticker)>();
            int start = 0;
            foreach (Match match in Token.Matches(message))
            {
                string name = match.Groups[1].Value;
                if (!Exists(name))
                    continue;
                if (match.Index > start)
                    parts.Add((message.Substring(start, match.Index - start), null));
                parts.Add((null, name));
                start = match.Index + match.Length;
            }
            if (start < message.Length)
                parts.Add((message.Substring(start), null));
            return parts;
        }

        // ======================== Frequently used ========================

        private static List<KeyValuePair<string, int>> ReadUsed()
        {
            var used = new List<KeyValuePair<string, int>>();
            foreach (string entry in (AppSettings.Get(UsedKey) ?? "").Split(';'))
            {
                int split = entry.LastIndexOf(':');
                if (split > 0 && Exists(entry.Substring(0, split)) && int.TryParse(entry.Substring(split + 1), out int count))
                    used.Add(new KeyValuePair<string, int>(entry.Substring(0, split), count));
            }
            return used;
        }

        /// <summary>The stickers sent most often, most used first.</summary>
        public static List<string> Used => ReadUsed().Select(pair => pair.Key).ToList();

        /// <summary>Counts the stickers of a sent message as used.</summary>
        public static void CountUsed(string message)
        {
            var sent = Split(message).Where(part => part.Sticker != null).Select(part => part.Sticker).Distinct().ToList();
            if (sent.Count == 0)
                return;
            var used = ReadUsed();
            foreach (string name in sent)
            {
                int count = used.FirstOrDefault(pair => pair.Key == name).Value + 1;
                used.RemoveAll(pair => pair.Key == name);
                used.Insert(0, new KeyValuePair<string, int>(name, count));
            }
            // Past counts shrink over time.
            if (used.Max(pair => pair.Value) > 60)
                used = used.Select(pair => new KeyValuePair<string, int>(pair.Key, (pair.Value + 1) / 2)).ToList();
            AppSettings.Set(UsedKey, string.Join(";", used.OrderByDescending(pair => pair.Value).Take(UsedLimit).Select(pair => pair.Key + ":" + pair.Value)));
        }
    }
}
