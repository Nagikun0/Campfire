using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Threading;
using Campfire.Controls;
using Campfire.Link;
using Campfire.Localization;

namespace Campfire.Pages
{
    /// <summary>The room's name, player limit, announcement, description and tags, and the presets that fill them in one step.</summary>
    public partial class RoomSettingsPage : UserControl
    {
        /// <summary>Player limits offered; 0 is no limit.</summary>
        private static readonly int[] Limits = { 0, 2, 3, 4, 5, 6, 8, 10, 12, 16, 20, 30, 50 };

        private LinkSession _session;
        private bool _filling;
        private readonly DispatcherTimer _savedTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(3) };

        public RoomSettingsPage()
        {
            InitializeComponent();
            Motion.SetCardScroll(ScrollRoom, true);
            LobbyText.LimitLines(TxtNotice);
            LobbyText.LimitLines(TxtDescription);
            _savedTimer.Tick += (sender, e) =>
            {
                _savedTimer.Stop();
                Motion.ShowMessage(LabSaved, "");
            };
            Text.LanguageChanged += (sender, e) => LinkMotion.AtOnce(() =>
            {
                FillLimits(SelectedLimit());
                FillTags(SelectedTags());
                FillPresets(SelectedPreset()?.Name);
                RenderNote();
            });
            RoomPresets.Changed += (sender, e) => Dispatcher.BeginInvoke(new Action(() => FillPresets(SelectedPreset()?.Name)));
        }

        /// <summary>Whether the page edits an open room rather than the settings for the next one.</summary>
        private bool IsHosting => _session != null && _session.Role == LinkRole.Host && _session.Stage == LinkStage.Ready;

        /// <summary>Fills the fields from the saved room settings.</summary>
        /// <param name="session">The session whose room takes the changes at once, or <c>null</c> for the next room.</param>
        internal void Show(LinkSession session)
        {
            _session = session;
            LinkMotion.AtOnce(() =>
            {
                FillFields(LinkSettings.RoomName, LinkSettings.MaxPlayers, LinkSettings.RoomNotice, LinkSettings.LobbyDescription,
                    LinkSettings.LobbyTags, LinkSettings.LobbyShowRegion);
                FillPresets(SelectedPreset()?.Name);
                RenderNote();
            });
            Motion.ShowMessage(LabSaved, "");
            ScrollRoom.ScrollToTop();
        }

        private void FillFields(string name, int limit, string notice, string description, IEnumerable<string> tags, bool region)
        {
            LinkMotion.SetBox(TxtName, name);
            FillLimits(limit);
            LinkMotion.SetBox(TxtNotice, notice);
            LinkMotion.SetBox(TxtDescription, description);
            FillTags(tags);
            ChkRegion.IsChecked = region;
        }

        private void RenderNote()
        {
            LabNote.Text = Text.Get(IsHosting ? "RoomSettings.Note" : "RoomSettings.NoteIdle");
            TxtNotice.Tag = Text.Get(IsHosting && _session.Edition == GameEdition.Bedrock
                ? "RoomSettings.NoticeHintBedrock"
                : "RoomSettings.NoticeHint");
        }

        private void FillLimits(int selected)
        {
            var names = Limits
                .Select(n => n == 0 ? Text.Get("RoomSettings.Unlimited") : Text.Format("RoomSettings.Limit", n))
                .ToList();
            if (!(CmbMaxPlayers.ItemsSource is List<string> shown) || !shown.SequenceEqual(names))
                CmbMaxPlayers.ItemsSource = names;
            LinkMotion.SetChoice(CmbMaxPlayers, Math.Max(0, Array.IndexOf(Limits, selected)));
        }

        private int SelectedLimit()
        {
            int index = CmbMaxPlayers.SelectedIndex;
            return index >= 0 && index < Limits.Length ? Limits[index] : 0;
        }

        private void FillTags(IEnumerable<string> selected)
        {
            LobbyText.FillTagChips(PanTags, selected);
        }

        private List<string> SelectedTags()
        {
            return LobbyText.CheckedTags(PanTags);
        }

        private async void BtnSave_Click(object sender, RoutedEventArgs e)
        {
            await SaveAsync();
        }

        /// <summary>Saves the fields; returns <c>false</c> when the room name is empty.</summary>
        private async Task<bool> SaveAsync()
        {
            var dialogs = Dialogs.Of(this);
            string name = TxtName.Text.Trim();
            if (name.Length == 0)
            {
                if (dialogs != null)
                    await dialogs.ErrorAsync(Text.Get("RoomSettings.Header"), Text.Get("Lobby.TitleEmpty"));
                TxtName.Focus();
                return false;
            }

            LinkSettings.LobbyTitle = name;
            LinkSettings.MaxPlayers = SelectedLimit();
            LinkSettings.RoomNotice = TxtNotice.Text;
            LinkSettings.LobbyDescription = TxtDescription.Text;
            LinkSettings.LobbyTags = SelectedTags();
            LinkSettings.LobbyShowRegion = ChkRegion.IsChecked == true;

            if (IsHosting)
            {
                LinkMotion.SetButton(BtnSave, enabled: false);
                try
                {
                    await _session.ApplyRoomSettingsAsync();
                }
                finally
                {
                    LinkMotion.SetButton(BtnSave, enabled: true);
                }
            }
            ShowSaved(Text.Get("RoomSettings.Saved"));
            return true;
        }

        private void ShowSaved(string text)
        {
            Motion.ShowMessage(LabSaved, text);
            _savedTimer.Stop();
            _savedTimer.Start();
        }

        // ======================== Presets ========================

        private void FillPresets(string selected)
        {
            var presets = RoomPresets.All;
            int index = selected == null ? -1 : presets.ToList().FindIndex(p => string.Equals(p.Name, selected, StringComparison.OrdinalIgnoreCase));
            if (index < 0 && presets.Count > 0)
                index = 0;
            void Fill()
            {
                CmbPreset.ItemsSource = presets.Select(p => p.Name).ToList();
                CmbPreset.SelectedIndex = index;
            }
            _filling = true;
            try
            {
                if (Equals(CmbPreset.SelectedItem, index < 0 ? null : presets[index].Name))
                    Fill();
                else
                    LinkMotion.Exchange(CmbPreset, Fill, false);
            }
            finally
            {
                _filling = false;
            }
            RenderPreset();
        }

        private RoomPreset SelectedPreset()
        {
            var presets = RoomPresets.All;
            int index = CmbPreset.SelectedIndex;
            return index >= 0 && index < presets.Count ? presets[index] : null;
        }

        private void CmbPreset_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            if (!_filling)
                RenderPreset();
        }

        /// <summary>Describes the selected preset below the list.</summary>
        private void RenderPreset()
        {
            var preset = SelectedPreset();
            LinkMotion.Dim(CmbPreset, CmbPreset.Items.Count > 0);
            LinkMotion.SetButton(BtnApplyPreset, enabled: preset != null);
            LinkMotion.SetShown(BtnDeletePreset, preset != null);
            if (preset == null)
            {
                LinkMotion.SetText(LabPreset, Text.Get("Presets.Empty"));
                return;
            }

            var parts = new List<string>
            {
                preset.Title.Length > 0 ? preset.Title : Text.Get("Presets.DefaultTitle"),
                preset.MaxPlayers > 0 ? Text.Format("RoomSettings.Limit", preset.MaxPlayers) : Text.Get("RoomSettings.Unlimited"),
                Text.Get(preset.Voice ? "Presets.VoiceOn" : "Presets.VoiceOff"),
                Text.Get(preset.ShareMods ? "Presets.ModsOn" : "Presets.ModsOff"),
            };
            if (preset.AllowlistOnly)
                parts.Add(Text.Get("Presets.AllowlistOn"));
            if (preset.Notice.Length > 0)
                parts.Add(Text.Get("RoomSettings.HasNotice"));
            LinkMotion.SetText(LabPreset, string.Join(" · ", parts));
        }

        private async void BtnApplyPreset_Click(object sender, RoutedEventArgs e)
        {
            var preset = SelectedPreset();
            if (preset == null)
                return;
            FillFields(preset.Title.Length > 0 ? preset.Title : Text.Format("Lobby.DefaultTitle", LinkSettings.EffectivePlayerName),
                preset.MaxPlayers, preset.Notice, preset.Description, preset.Tags, preset.ShowRegion);

            // Voice chat, mod sync and the allowlist take effect in the open room at once.
            if (IsHosting)
            {
                if (preset.Voice != LinkSettings.Voice)
                    _session.SetVoice(preset.Voice);
                if (preset.ShareMods != _session.ModSyncAllowed)
                    _session.SetModSync(preset.ShareMods);
                if (preset.AllowlistOnly != _session.AllowlistOnly)
                    _session.SetAllowlistOnly(preset.AllowlistOnly);
            }
            else
            {
                LinkSettings.Voice = preset.Voice;
                LinkSettings.ShareMods = preset.ShareMods;
                LinkSettings.AllowlistOnly = preset.AllowlistOnly;
            }

            if (await SaveAsync())
                ShowSaved(Text.Format("Presets.Applied", preset.Name));
        }

        private async void BtnSavePreset_Click(object sender, RoutedEventArgs e)
        {
            var dialogs = Dialogs.Of(this);
            if (dialogs == null)
                return;
            string title = TxtName.Text.Trim();
            if (title.Length == 0)
            {
                await dialogs.ErrorAsync(Text.Get("RoomSettings.Header"), Text.Get("Lobby.TitleEmpty"));
                TxtName.Focus();
                return;
            }

            var request = new DialogRequest
            {
                Title = Text.Get("Presets.SaveTitle"),
                Message = Text.Get("Presets.SaveMessage"),
                InputHint = Text.Get("Presets.NameHint"),
                InputMaxLength = RoomPreset.MaxName,
                PrimaryText = Text.Get("Presets.SaveConfirm"),
                SecondaryText = Text.Get("Dialog.Cancel"),
            };
            if (await dialogs.ShowDialogAsync(request) != DialogChoice.Primary)
                return;
            string name = (request.InputText ?? "").Trim();
            if (name.Length == 0)
                return;

            bool voice = LinkSettings.Voice;
            bool mods = IsHosting ? _session.ModSyncAllowed : LinkSettings.ShareMods;
            bool allowlist = IsHosting ? _session.AllowlistOnly : LinkSettings.AllowlistOnly;
            RoomPresets.Save(new RoomPreset(name, title, SelectedLimit(), MultilineText.Clean(TxtNotice.Text), MultilineText.Clean(TxtDescription.Text), SelectedTags(),
                ChkRegion.IsChecked == true, voice, mods, allowlist));
            FillPresets(name);
            ShowSaved(Text.Format("Presets.Saved", name));
        }

        private async void BtnDeletePreset_Click(object sender, RoutedEventArgs e)
        {
            var preset = SelectedPreset();
            var dialogs = Dialogs.Of(this);
            if (preset == null || dialogs == null)
                return;
            if (!await dialogs.ConfirmAsync(Text.Get("Presets.DeleteTitle"), Text.Format("Presets.DeleteMessage", preset.Name), Text.Get("Presets.Delete")))
                return;
            RoomPresets.Remove(preset.Name);
            FillPresets(null);
        }
    }
}
