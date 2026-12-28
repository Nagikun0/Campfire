# Android

Campfire for Android lets players who run Minecraft on a phone or tablet create and join rooms too. It speaks the same multiplayer protocol as the desktop app, so players on phones and computers can share a room, and invite codes and the lobby work on both.

## Requirements

- Android 7.0 or later.
- A 64-bit ARM processor, which every recent phone and tablet has.
- An Android launcher that runs Minecraft: Java Edition, or the international release of Bedrock Edition. Campfire works on the running game and is not tied to any launcher.

## Download and install

1. Download `Campfire.apk` from the [download page](/en/download#android).
2. Open the downloaded file. When Android asks whether to allow installing apps from unknown sources, allow it for your browser or file manager, then continue.
3. On first start, Campfire checks the system version, notifications, background running and local network access, and explains what each one is for.

::: tip Running in the background
While the game is in the foreground, Campfire keeps the room connected in the background. Allow Campfire to run in the background and set its battery usage to unrestricted. While a room is open, a notification shows its state; you can copy the invite code or close the room from it.
:::

## A quick tour

| Tab | Contents |
| --- | --- |
| Forum | Read the posts of each board, write posts and comment; requires a Campfire account |
| Multiplayer | Create a room, join a room, the current room and the multiplayer steps; cards can be reordered with a long press or removed from the page |
| Lobby | Browse the rooms listed in the lobby |
| Friends | See the status of friends and what they are playing, add friends, chat and create groups |
| Me | Profile, check-in, drafts, saved posts and the multiplayer settings: player, network, privacy, game folders, room and diagnostics |

The button in the top right corner of the **Multiplayer** tab opens **App settings**, with the theme, language, updates and notices, Support the project and About.

<div class="phones">
  <figure>
    <img src="../../images/en/android/community.png" alt="Forum" />
    <figcaption>Forum</figcaption>
  </figure>
  <figure>
    <img src="../../images/en/android/multiplayer.png" alt="Multiplayer" />
    <figcaption>Multiplayer</figcaption>
  </figure>
  <figure>
    <img src="../../images/en/android/friends.png" alt="Friends" />
    <figcaption>Friends</figcaption>
  </figure>
  <figure>
    <img src="../../images/en/android/me.png" alt="Me" />
    <figcaption>Me</figcaption>
  </figure>
</div>

## Creating a room

1. On the **Multiplayer** tab, tap **Create a room**, choose **Java Edition**, then tap **Start**. To share a Bedrock world, choose **Bedrock Edition**; see [Bedrock rooms](#bedrock-rooms).
2. Go back to your launcher, enter a singleplayer world and choose **Open to LAN** in the game menu.
3. On Wi-Fi, Campfire finds the world on its own and opens the room. On mobile data, use **Enter the port** instead and type the port number the game shows in chat.
4. Once the room is open, tap **Copy code** or **Share** to send the invite code to other players.

::: warning Open to LAN yourself
Android does not let one app read or change what another app is running, so the Android app cannot open your world to LAN automatically the way the desktop app does, and it shows no room information in the game's chat or Tab list. The room closes when you leave the world.
:::

The **Tools** card on the room page holds **Room settings**, **List in the lobby**, **Allowlist**, **Voice** and **Multiplayer diagnostics**; from the player list you can remove a player or add them to the allowlist. Room name, player limit and announcement are described in [Managing a Room](./room).

<div class="phones single">
  <figure>
    <img src="../../images/en/android/create.png" alt="Create a room" />
    <figcaption>Create a room</figcaption>
  </figure>
</div>

## Joining a room

1. Copy the invite code from the host, then open Campfire and it offers to join that room. You can also tap **Join a room** on the **Multiplayer** tab and paste the code or the whole chat message.
2. Once connected, start the game from your launcher, open **Multiplayer** and pick **Campfire Room** at the bottom of the list.

Invite codes start with `U/` and have four groups of characters, exactly as on the desktop. When the host plays with a premium account, enter through the LAN world entry rather than connecting directly to the address shown on the room page.

## Bedrock rooms

Bedrock rooms work across phones, tablets and Windows computers. Both sides must run the same game version.

**Host**

1. On the **Multiplayer** tab, tap **Create a room**, choose **Bedrock Edition**, then tap **Start**.
2. Open Bedrock Edition and enter the world you want to share. In the world settings under **Multiplayer**, **Multiplayer game** and **Visible to LAN players** must stay on.
3. Campfire finds the world and opens the room. Pull down the notification shade, copy the invite code from Campfire's notification and send it to the other players.

**Friends**

1. Join with the invite code or from the **Lobby**. Campfire recognizes the edition of the room.
2. Open Bedrock Edition, choose **Play** and enter the LAN world that carries the room's name. If it is missing from the list, choose to show LAN worlds in the filter.

::: tip Keep the game in the foreground while hosting
When you switch to another app, the system pauses Bedrock Edition and the world stops responding. Return to the game soon after leaving it.
:::

Bedrock rooms do not offer voice chat, and the room page does not show it.

## Lobby

The **Lobby** tab lists every public room, from the desktop and Android apps alike. When a room has a password, you enter it after tapping **Join room**. If a room's name or content is inappropriate, you can report it from the room details.

### Listing your room

The host opens **List in the lobby** from the **Tools** card on the room page, adds a description and an optional password, picks up to 3 tags and taps **List**. The room name comes from Room settings, and the lobby shows its first 24 characters; Campfire reads the game version and world name on its own. While listed, the player count and voice state stay in sync with the lobby. The room leaves the lobby when it closes, or at any time with **Remove from lobby**.

## Friends

Once you sign in to a Campfire account, the **Friends** tab lists your friends, your groups and the latest messages. A new message appears as a notification that opens the chat. For adding friends and the privacy options, see [Friends and chat](./friends).

After you leave the app, Campfire checks for new messages from time to time and shows a notification only when there is one. It may arrive 10 minutes late or more. For instant delivery, turn on **Instant messages** under **Friend Settings** › **Notifications**. A permanent notification is then shown. Select **Hide the permanent notification** to turn it off in the system settings; messages still arrive.

<div class="phones">
  <figure>
    <img src="../../images/en/android/chat.png" alt="Direct chat" />
    <figcaption>Direct chat</figcaption>
  </figure>
  <figure>
    <img src="../../images/en/android/group.png" alt="Group chat" />
    <figcaption>Group chat</figcaption>
  </figure>
</div>

## Voice

When the host turns on voice on the room page, Campfire installs the Simple Voice Chat mod for the game and forwards voice traffic between players. Voice needs:

- **A granted game folder**: grant your launcher's game folder under **Me › Game folders**. Campfire recognizes common Android launchers, and you can pick the `.minecraft` folder of any launcher. Campfire only reads version information and writes the mods it installs.
- **A version with a mod loader**: the voice mod needs Fabric, Forge, NeoForge or Quilt.
- **A game restart**: after the mod is installed, restart the game and enter the world for voice to work.

See [Voice Chat](./voice) for the full description.

## Me

After signing in, tap anywhere in the account row at the top of **Me** to open your profile. Tap the gear in the upper right to manage your [account](./account), or open **My posts** to check the review status of your posts.

Tap the green bottle beside the experience bar to check in. An empty bottle with a check mark means you have checked in today. Below the bar you’ll find two shortcuts.

- **Drafts**: posts you have not published. They are kept when you leave the editor, only on this device, and are never uploaded.
- **Saved**: the posts you saved. They belong to your account, so you also see them on other devices.

The rest of the tab holds the multiplayer settings:

- **Player**: your in-game name. While signed out you can also set the nickname shown in rooms; while signed in, your account nickname is used.
- **Network**: allow relay, hide my IP address, host search time, detect invite codes, and **Relay servers**, where you can test speeds, choose built-in servers or add your own nodes.
- **Privacy**: show skin faces, show the app version to others, and reset the device ID.
- **Game**: game folders.
- **Room**: room settings and the allowlist.
- **Diagnostics**: **Multiplayer diagnostics** checks the system, the multiplayer component, the network connection, relay servers, the local port and the LAN world, with advice for each; the **Multiplayer log** records how rooms were joined and created, and can be shared with others for troubleshooting.

## Differences from the desktop app

| Feature | Android |
| --- | --- |
| Invite codes, Bedrock rooms, the lobby, room settings, allowlist, voice, skin faces, diagnostics, usage statistics | Supported |
| Opening the world to LAN automatically | Not supported; open it in the game |
| Welcome message and Tab list information in game | Not supported |
| Mod sync, online maps, launcher repair, JRE tool | Not available |
| Multiplayer component | Included in the package, never downloaded separately |

## Updates and privacy

- **Notices**: fetched at startup; turn off **Receive notices** in **App settings**.
- **Usage statistics**: the first time you reach the main screen, Campfire asks whether to send anonymous usage statistics; nothing is sent by default. Once allowed, a report goes out at most once a day; **App settings** can turn it off, show the next report or reset the statistics ID.
- **Skin faces**: when premium players are in the room, the player list shows their skin faces; turn off **Show skin faces** in **Me**.
- **Check for updates**: on by default, and can be turned off in **App settings**. While it is on, Campfire looks for a new version at startup; when one is found, **Update** opens the download address in your browser. The app itself downloads and installs no programs.
- All network activity of the Android app is listed in [Network Security](./security#android).

## FAQ

### My world is not found automatically

Make sure the world is open to LAN and that Campfire may access the local network, either from the first-start checks or in system settings. On mobile data and some public Wi-Fi networks the world cannot be found automatically; use **Enter the port** instead.

### Players are disconnected soon after joining

This usually means the system is restricting Campfire in the background. Allow Campfire to run in the background and turn off battery optimization for it.

### I cannot join a room

Run **Multiplayer diagnostics** first. When both sides are behind strict networks, a direct connection may be impossible: allow relay in the multiplayer settings, or let the player with the better network host. See the [FAQ](./faq) for more.
