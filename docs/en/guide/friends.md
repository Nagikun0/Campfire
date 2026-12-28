# Friends and chat

Sign in to a Campfire account to add friends, see what they are playing, and chat one to one or in a group. Friends and chats are the same in the Windows and Android apps.

::: info
Friends are provided by the Campfire service and available in official builds only. The Windows app requires Windows 8 or later.
:::

<p align="center">
  <img src="../../images/en/screenshot-friends.png" width="640" alt="Friends and chat" />
</p>

## Adding a friend

**Windows**

1. Select the add button on the **Friends** page and choose **Add Friend**.
2. Enter the other person's account ID and select **Search**. Your own account ID is shown in the same place.
3. Select **Add**. You can include a short message.

**Android**

1. Tap **+** on the **Friends** page and choose **Add friends or groups**.
2. Enter the other person's account ID and press the search key on the keyboard. Your own account ID is shown on the same page.
3. Tap **Add**. You can include a short message.

Once the request is accepted, you are friends.


## Chatting

Select an avatar in a group chat or a name in the member list to open the user card. From there you can view the person’s profile or start a chat.

In **Friend Settings**, choose whether people outside your friends list can start a chat. It is on by default. On Android this is under **Friend Settings** › **Privacy**. If you turn this off, they can still reply in conversations you started or have already taken part in.

A message can contain text and built-in stickers, up to 500 characters. Pictures and files are not supported. The sticker panel starts with the ones you use most, under **Frequently used**.

You can react to a single message with a sticker: right-click it on Windows, or touch and hold it on Android, then pick one. On Android, double-tapping a message gives it a thumbs-up. Each person has one reaction per message: another sticker replaces it, and the same one removes it. Reactions appear below the message and do not send a notification.

Chats are kept on the server until you clear them, remove the friend or delete your account.

Chats you have opened are also saved on your device, so you can read them without a connection, and only new content is fetched after reconnecting. They stay on the device after you sign out and appear again when you sign in to the same account.

## Group chats

<p align="center">
  <img src="../../images/en/screenshot-group.png" width="640" alt="Group chat" />
</p>

1. Select the add button on the **Friends** page and choose **New Group**.
2. Enter a group name, pick the friends to invite and select **Create**.
3. Each friend joins after accepting the invite under **Requests and Invites**.

If you know the group number, you can look the group up:

- **Windows**: open the add menu in **Friends**, choose **Find group by number** and enter the number.
- **Android**: tap **+**, choose **Add friends or groups** and enter the number. Account IDs and group numbers share one field.

Check the group name and picture, then join or request approval. If you already belong to the group, you can open it directly.

The owner can turn off lookup by number: in the group info on Windows, and under **Manage group** in the group info on Android. Members can still invite friends, and readers can open the group card from a post that links to it.

Use the group info to see members, mute notifications and manage the group. On Android, the group name, picture, muting everyone and joining are under **Manage group**.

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
- **Chat history**: kept permanently. New members do not see messages sent before they joined, and clearing the chat affects only your copy.

If a group breaks the rules, open its group info and select **Report Group**. The last 30 messages you can see are sent to the Campfire administrators, who can disband the group.

A group holds up to 200 members. An account can own up to 10 groups and belong to up to 100 in total.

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

The official group cannot be left. It has no member limit and does not count towards the groups you can join. Its member list shows only the owner, the admins and yourself. To keep it quiet, turn on **Mute notifications** or unpin it.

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

After you leave the Android app, it checks for new messages from time to time, so a notification may arrive 10 minutes late or more. For instant delivery, turn on **Instant messages** under **Friend Settings** › **Notifications**, which shows a permanent notification. Some systems restrict background apps. If notifications do not arrive, allow Campfire to run in the background and exempt it from battery optimization.

## Removing and blocking

- **Remove friend**: ends the friendship for both sides and clears your copy of the chat.
- **Block**: the other person can no longer message you or see your status. Unblocking restores the friendship. Groups you share are not affected.
- **Clear chat**: clears only your copy.

For how the data is stored and transmitted, see [Network and security](./security#friends-and-chat).
