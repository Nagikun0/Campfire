using Campfire.Localization;

namespace Campfire.Online
{
    /// <summary>The user agreement and the privacy notice, and whether the user accepted them.</summary>
    internal static class Agreement
    {
        private const string AcceptedKey = "agreement";

        /// <summary>Date of the current texts. A new date asks every user again.</summary>
        private const string Version = "2026-12-24";

        public static bool IsAccepted => AppSettings.Get(AcceptedKey) == Version;

        /// <summary>The full texts in the current language.</summary>
        public static (string Title, string Body)[] Documents => new[]
        {
            (Text.Get("Account.agreement_name"), Text.Get("Account.agreement_body")),
            (Text.Get("Privacy.Title"), Text.Get("Privacy.Body")),
        };

        public static void Accept()
        {
            AppSettings.Set(AcceptedKey, Version);
        }
    }
}
