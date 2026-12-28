using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using Campfire.Controls;
using Campfire.Localization;
using Campfire.Online;

namespace Campfire.Pages
{
    /// <summary>Sticker reactions to messages.</summary>
    public partial class FriendsPage
    {
        /// <summary>Reactions offered first.</summary>
        private static readonly string[] QuickReactions = { "赞", "比心", "爱心", "笑哭", "震惊", "流泪" };

        private async void React(ChatMessage message, string name)
        {
            string peer = _peer;
            if (FriendService.FindGroup(peer)?.Former == true)
                return;
            string error = await FriendService.ReactAsync(peer, message.Id, name);
            if (peer == _peer)
                ShowProblem(error);
        }

        /// <summary>One reaction below a message. It stays while its count and the own choice change.</summary>
        private sealed class ReactionChip
        {
            /// <summary>The place in the row.</summary>
            public Grid Slot;
            public Grid Face;
            /// <summary>The look of the own reaction, above the plain one.</summary>
            public Border Own;
            public LiveText Count;
            public Reaction Reaction;
        }

        /// <summary>Shows the reactions below a message.</summary>
        private void DrawReactions(MessageView view, bool animate)
        {
            var reactions = view.Message.Reactions.Where(r => Stickers.Exists(r.Name)).ToList();
            foreach (string gone in view.Chips.Keys.Where(name => reactions.All(r => r.Name != name)).ToList())
                view.Chips.Remove(gone);
            if (reactions.Count == 0)
            {
                if (view.Reactions == null)
                    return;
                if (animate)
                    FriendsMotion.Remove(view.Column, view.Reactions, view.Avatar);
                else
                    view.Column.Children.Remove(view.Reactions);
                view.Reactions = null;
                return;
            }

            if (view.Reactions == null)
            {
                view.Reactions = new WrapPanel { Margin = new Thickness(0, 1, 0, 0), MaxWidth = 330, HorizontalAlignment = view.Content.HorizontalAlignment };
                view.Column.Children.Insert(view.Column.Children.IndexOf(view.Content) + 1, view.Reactions);
            }
            var added = new List<ReactionChip>();
            foreach (var reaction in reactions)
            {
                bool own = reaction.Users.Contains(FriendService.Me?.Id);
                if (view.Chips.TryGetValue(reaction.Name, out var chip))
                {
                    int more = reaction.Users.Count - chip.Reaction.Users.Count;
                    double width = chip.Count.ActualWidth;
                    chip.Count.Set(reaction.Users.Count.ToString(), own ? "Brush2" : "BrushGray4", more == 0 ? 0 : more > 0 ? 9 : -9);
                    FriendsMotion.GlideWidth(chip.Count, width);
                    FriendsMotion.Fade(chip.Own, own ? 1 : 0);
                    if (animate && more > 0)
                        Motion.Pop(chip.Face, 0.85);
                }
                else
                {
                    view.Chips[reaction.Name] = chip = NewChip(view, reaction, own);
                    added.Add(chip);
                }
                chip.Reaction = reaction;
            }
            FriendsMotion.Reorder(view.Reactions, reactions.Select(r => (FrameworkElement)view.Chips[r.Name].Slot).ToList(), animate, false);
            foreach (var chip in added.Where(chip => animate && chip.Slot.IsVisible))
                Motion.Pop(chip.Face, 0.5);
        }

        /// <summary>A reaction; a click adds or removes the own one.</summary>
        private ReactionChip NewChip(MessageView view, Reaction reaction, bool own)
        {
            var chip = new ReactionChip();
            string name = reaction.Name;
            chip.Count = new LiveText(reaction.Users.Count.ToString(), own ? "Brush2" : "BrushGray4", label =>
            {
                label.FontSize = 11;
                label.VerticalAlignment = VerticalAlignment.Center;
            }) { Margin = new Thickness(4, 0, 1, 0), VerticalAlignment = VerticalAlignment.Center };
            var content = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(7, 3, 7, 3) };
            content.Children.Add(StickerImage(name, 18));
            content.Children.Add(chip.Count);
            Border Back(string fill, string line)
            {
                var back = new Border { CornerRadius = new CornerRadius(12), BorderThickness = new Thickness(1) };
                back.SetResourceReference(Border.BackgroundProperty, fill);
                back.SetResourceReference(Border.BorderBrushProperty, line);
                return back;
            }
            chip.Own = Back("Brush6", "Brush4");
            chip.Own.Opacity = own ? 1 : 0;
            chip.Face = new Grid { Children = { Back("BrushSurface", "Brush6"), chip.Own, content } };
            chip.Slot = new Grid
            {
                Margin = view.Content.HorizontalAlignment == HorizontalAlignment.Right ? new Thickness(4, 3, 0, 0) : new Thickness(0, 3, 4, 0),
                Cursor = Cursors.Hand,
                ToolTip = "",
                Children = { chip.Face },
            };
            ListMotion.SetKey(chip.Slot, name);
            chip.Slot.ToolTipOpening += (sender, e) => chip.Slot.ToolTip = string.Join("\n", chip.Reaction.Users.Select(NameOf));
            chip.Slot.MouseLeftButtonUp += (sender, e) => React(view.Message, name);
            chip.Slot.MouseRightButtonUp += (sender, e) => ShowMessageMenu(view.Message);
            return chip;
        }

        private string NameOf(string user)
        {
            if (user == FriendService.Me?.Id)
                return FriendService.Me.Nickname;
            return SenderOf(user, null)?.Nickname ?? GroupLabel("FormerMember");
        }

        /// <summary>The menu of a message: reactions, then copying.</summary>
        private void ShowMessageMenu(ChatMessage message)
        {
            var actions = new List<(string, bool, Action)>();
            if (TxtMessage.IsEnabled && message.State == SendState.Sent && FriendService.JoinedGroup(_peer) != null)
                actions.Add((Text.Get("Social.reply"), false, () => SetReply(message)));
            if (message.Type.Length == 0)
                actions.Add((Label("Copy"), false, () => CopyText(message.Text)));
            if (!message.Mine && !message.IsNote && message.State == SendState.Sent && FriendService.FindGroup(_peer)?.Former != true)
                actions.Add((GroupLabel("MessageReport"), true, () => ReportContent(message)));
            bool canReact = message.State == SendState.Sent && !(FriendService.FindGroup(_peer) is Group group && (group.IsMuted || group.Former));
            if (!canReact && actions.Count == 0)
                return;
            Popup popup = null;
            Action<string> pick = name =>
            {
                popup.IsOpen = false;
                React(message, name);
            };
            popup = ShowMenu(this, PlacementMode.MousePoint, actions, canReact ? ReactionPicker(message, pick, () => (FrameworkElement)((Grid)popup.Child).Children[0]) : null);
        }

        /// <summary>
        /// The first reactions in one line, with a button that shows every sticker. <paramref name="frame"/> returns the border of
        /// the menu, which grows with the stickers.
        /// </summary>
        private FrameworkElement ReactionPicker(ChatMessage message, Action<string> pick, Func<FrameworkElement> frame)
        {
            string own = message.Reactions.FirstOrDefault(r => r.Users.Contains(FriendService.Me?.Id))?.Name;
            var offered = QuickReactions.Where(Stickers.Exists).ToList();
            if (own != null && Stickers.Exists(own) && !offered.Contains(own))
                offered[offered.Count - 1] = own;

            var row = new StackPanel { Orientation = Orientation.Horizontal };
            foreach (string name in offered)
            {
                var back = new Border { CornerRadius = new CornerRadius(5), Child = StickerButton(name, pick) };
                if (name == own)
                    back.SetResourceReference(Border.BackgroundProperty, "Brush6");
                row.Children.Add(back);
            }
            var more = new Button { Width = 40, Height = 40, Focusable = false, Style = (Style)FindResource("IconButton"), ToolTip = Label("MoreReactions"), Content = MoreGlyph() };
            row.Children.Add(more);

            row.Loaded += (sender, e) => Motion.Cascade(row.Children.Cast<FrameworkElement>());

            var holder = new Border { Child = row };
            more.Click += (sender, e) =>
            {
                var list = new WrapPanel { Width = 280 };
                AddStickers(list, Stickers.Used.Concat(Stickers.Names).Distinct().ToArray(), pick);
                var scroll = new ScrollViewer { Height = 220, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Focusable = false, Content = list };
                FriendsMotion.Grow(frame(), () => holder.Child = scroll);
                FriendsMotion.Appear(scroll, 220);
            };
            return holder;
        }
    }
}
