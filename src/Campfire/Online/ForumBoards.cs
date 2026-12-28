using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using Campfire.Link;
using Campfire.Localization;

namespace Campfire.Online
{
    internal sealed class ForumBoard
    {
        public string Key { get; }
        public string Icon { get; }
        public bool AdminOnly { get; }
        private readonly Dictionary<string, object> _row;

        public ForumBoard(string key, string icon)
        {
            Key = key;
            Icon = icon;
        }

        public ForumBoard(Dictionary<string, object> row)
        {
            _row = row;
            Key = Value("key");
            Icon = Value("icon");
            AdminOnly = Convert.ToInt32(row["adminOnly"]) != 0;
        }

        private string Value(string field) => _row.TryGetValue(field, out var value) ? value as string ?? "" : "";

        public string Name(bool compact = false)
        {
            if (_row == null) return Text.Get("Forum.Board." + Key);
            string language = Text.Language switch
            {
                AppLanguage.TraditionalChinese => "Hant",
                AppLanguage.Cantonese => "Yue",
                AppLanguage.English => "En",
                _ => ""
            };
            string name = Value(language == "" ? "zh" : language.ToLowerInvariant());
            if (compact)
            {
                string brief = Value("short" + language);
                if (brief != "") return brief;
                if (name == "" && Value("short") != "") return Value("short");
            }
            return name == "" ? Value("zh") : name;
        }
    }

    internal static partial class FriendService
    {
        private static readonly ForumBoard[] InitialBoards =
        {
            new ForumBoard("link", "game"), new ForumBoard("help", "help"),
            new ForumBoard("maps", "map"), new ForumBoard("chat", "chat")
        };

        private static string BoardFile => Path.Combine(AppSettings.DataDirectory, "forum-boards.json");
        private static string _boardJson;
        private static ForumBoard[] _boardList;
        public static IReadOnlyList<ForumBoard> BoardList => _boardList ??= LoadBoards();
        public static IReadOnlyList<string> Boards => BoardList.Select(b => b.Key).ToArray();
        public static string BoardTitle(string key) => BoardList.FirstOrDefault(b => b.Key == key)?.Name() ?? Text.Get("Forum.Board.other");
        public static event Action BoardsChanged;

        private static ForumBoard[] ParseBoards(object[] rows)
        {
            var list = rows.Cast<Dictionary<string, object>>().Select(row => new ForumBoard(row)).ToArray();
            if (list.Any(b => string.IsNullOrEmpty(b.Key) || b.Key.StartsWith(":") || b.Name() == "") ||
                list.Select(b => b.Key).Distinct().Count() != list.Length)
                throw new FormatException();
            return list;
        }

        private static ForumBoard[] LoadBoards()
        {
            try
            {
                if (File.Exists(BoardFile) && Json.TryParse(File.ReadAllText(BoardFile)) is Dictionary<string, object> cache &&
                    (string)cache["origin"] == OnlineService.BaseUrl)
                    return ParseBoards((object[])cache["boards"]);
            }
            catch (Exception) { }
            return InitialBoards;
        }

        private static void ReadBoards(Dictionary<string, object> answer)
        {
            if (!answer.TryGetValue("boardDetails", out var details) || !(details is object[] rows)) return;
            string data = Json.Serialize(new Dictionary<string, object> { ["origin"] = OnlineService.BaseUrl, ["boards"] = rows });
            if (_boardJson == data) return;
            try { _boardList = ParseBoards(rows); }
            catch (Exception) { return; }
            _boardJson = data;
            try
            {
                Directory.CreateDirectory(AppSettings.DataDirectory);
                File.WriteAllText(BoardFile, data);
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
            BoardsChanged?.Invoke();
        }
    }
}
