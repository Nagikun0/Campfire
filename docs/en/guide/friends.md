# Friends and chat

Sign in to a Campfire account to add friends, see what they are playing, and chat one to one or in a group. Friends and chats are the same in the Windows and Android apps.

::: info
Friends are provided by the Campfire service and available in official builds only. The Windows app requires Windows 8 or later.
:::

<p align="center">
  <img src="../../images/en/screenshot-friends.png" width="640" alt="Friends and chat" />
</p>

## Adding a friend

1. Select the add button on the **Friends** page.
2. Enter the other person's account ID and select **Search**. Your own account ID is shown on the same page.
3. Select **Add**. You can include a short message. Once the request is accepted, you are friends.

Requests sent to you are listed under **Requests and Invites**, where you can accept or decline them.

## Chatting

A message can contain text and built-in stickers, up to 500 characters. Pictures and files are not supported. The sticker panel starts with the ones you use most, under **Frequently used**.

You can react to a single message with a sticker: right-click it on Windows, or touch and hold it on Android, then pick one. On Android, double-tapping a message gives it a thumbs-up. Each person has one reaction per message: another sticker replaces it, and the same one removes it. Reactions appear below the message and do not send a notification.

Chats are kept on the server for 90 days. A message with a prohibited word is not delivered, and Campfire asks you to change it.

Chats you have opened are also saved on your device, so you can read them without a connection, and only new content is fetched after reconnecting. They stay on the device after you sign out and appear again when you sign in to the same account. Messages older than 90 days exist only on the device, not on your other devices.

## Group chats

<p align="center">
  <img src="../../images/en/screenshot-group.png" width="640" alt="Group chat" />
</p>

1. Select the add button on the **Friends** page and choose **New Group**.
2. Enter a group name, pick the friends to invite and select **Create**.
3. Each friend joins after accepting the invite under **Requests and Invites**.

A group can only be joined by invite, and every member can invite their own friends. The group info shows the members and lets you mute notifications. It also offers these actions:

| Action | Owner | Admin | Member |
| --- | :---: | :---: | :---: |
| Invite friends | ✓ | ✓ | ✓ |
| Change the group name and picture | ✓ | ✓ | |
| Mute or remove members | ✓ | ✓ | |
| Mute or unmute everyone | ✓ | ✓ | |
| Appoint admins, transfer ownership, disband the group | ✓ | | |

Admins cannot mute or remove the owner or other admins. The owner has to transfer ownership before leaving the group.

- **Mute everyone**: only the owner and admins can send messages. Other members can still read the chat and react to messages.
- **Mentions**: type @ and pick a member to alert them. With **Mute notifications** on, you are notified only when someone mentions you.
- **Room invites**: a host can send the current room to a group, and other members select **Join Room** to enter it. The invite contains the room's invite code, so send it only to groups you trust.
- **Chat history**: kept for 90 days. New members do not see messages sent before they joined, and clearing the chat affects only your copy.

If a group breaks the rules, open its group info and select **Report Group**. The last 30 messages you can see are sent to the Campfire administrators, who can disband the group.

A group holds up to 50 members. An account can own up to 5 groups and belong to up to 30 in total.

Every group has an ID number, which you can view and copy in the group info. The official group is 10000, and other groups are numbered in the order they are created.

<div class="phones">
  <figure>
    <img src="../../images/en/android/friends.png" alt="Android: Friends" />
    <figcaption>Android: Friends</figcaption>
  </figure>
  <figure>
    <img src="../../images/en/android/chat.png" alt="Android: Direct chat" />
    <figcaption>Android: Direct chat</figcaption>
  </figure>
  <figure>
    <img src="../../images/en/android/group.png" alt="Android: Group chat" />
    <figcaption>Android: Group chat</figcaption>
  </figure>
</div>

## The official group

Every new account joins the official Campfire group, which carries an **Official** tag next to its name. Everyone is muted there: only the owner and admins can send messages, and other members can read them and react.

The official group cannot be left. It is not limited to 50 members and does not count towards the groups you can join. Its member list shows only the owner, the admins and yourself. To keep it quiet, turn on **Mute notifications** or unpin it.

## Pinned chats

Pinned chats stay at the top of the list. Right-click a chat on Windows, or press and hold it on Android, then choose **Pin chat** or **Unpin chat**. The official group is pinned by default.

## What friends can see

Friends can see whether you are online, your game version and the name of your room, never the invite code. Choose one of these in **Friend Settings**:

| Option | What friends see |
| --- | --- |
| My status and what I am playing | Whether you are online, the game version and the name of your room |
| My status only | Whether you are online |
| Nothing, I appear offline | You always appear offline |

The Windows app recognizes the version of a running game. Android does not let an app read the state of other apps, so the Android app shows only the room you are in.

## Notifications

Campfire notifies you of messages, friend requests and group invites. This can be turned off in **Friend Settings**.

After you leave the Android app, it checks for new messages from time to time, so a notification may arrive 10 minutes late or more. For instant delivery, turn on **Instant messages** in **Friend Settings**, which shows a permanent notification. Some systems restrict background apps. If notifications do not arrive, allow Campfire to run in the background and exempt it from battery optimization.

## Removing and blocking

- **Remove friend**: ends the friendship for both sides and clears your copy of the chat.
- **Block**: the other person can no longer message you or see your status. Unblocking restores the friendship. Groups you share are not affected.
- **Clear chat**: clears only your copy.

For how the data is stored and transmitted, see [Network and security](./security#friends-and-chat).
