package top.mccampfire.app.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendModelsTest {
    @Test
    fun hiddenAndExpiredRepliesDoNotExposeTheOriginal() {
        val now = 100L * 86400000
        val reply = MessageReply(now - 90L * 86400000, "member", "name", "summary")
        assertFalse(reply.visible(now))
        assertTrue(reply.visible(now - 1))
        assertFalse(reply.copy(id = 0).visible(now))
    }

    @Test
    fun officialRosterAndCountFollowTheGroupRole() {
        val group = Group("g", "Campfire", size = 71, official = true)
        assertFalse(group.canViewMembers)
        assertEquals("Campfire", group.chatTitle)
        for (role in listOf(GroupRole.Owner, GroupRole.Admin)) {
            val staff = group.copy(role = role)
            assertTrue(staff.canViewMembers)
            assertEquals("Campfire (71)", staff.chatTitle)
            assertEquals("Campfire", staff.copy(role = GroupRole.Member).chatTitle)
        }
        val normal = group.copy(official = false)
        assertTrue(normal.canViewMembers)
        assertEquals("Campfire (71)", normal.chatTitle)
        assertEquals("Campfire", normal.copy(former = true).chatTitle)
    }

    private val names = setOf("微笑", "赞")

    private fun message(id: Long, state: SendState = SendState.Sent, key: String = "k$id") =
        ChatMessage(id, key, mine = true, text = "t$id", state = state)

    @Test
    fun directChatsCountUnreadWithoutAddingFriends() {
        val friend = Person("a", "Alice")
        val guest = Person("b", "Bob", direct = true)
        val ui = FriendsUi(
            friends = listOf(friend),
            direct = listOf(guest),
            chats = mapOf("a" to Chat(1, message(20)), "b" to Chat(3, message(30))),
        )
        assertEquals(listOf(friend), ui.friends)
        assertEquals(listOf("b", "a"), ui.conversations.map { it.id })
        assertEquals(4, ui.unread)
        assertEquals(1, ui.copy(direct = emptyList()).unread)
        val accepted = ui.copy(friends = listOf(friend, guest.copy(direct = false)), direct = emptyList())
        assertEquals(4, accepted.unread)
        assertFalse(accepted.conversations.first().person!!.direct)
    }

    @Test
    fun splitKeepsUnknownTokensAsText() {
        val parts = StickerText.split("好[赞][赞] [不存在][微笑]", names::contains)

        assertEquals(
            listOf(
                MessagePart("好"),
                MessagePart(sticker = "赞"),
                MessagePart(sticker = "赞"),
                MessagePart(" [不存在]"),
                MessagePart(sticker = "微笑"),
            ),
            parts,
        )
    }

    @Test
    fun tokenBeforeFindsOnlyWholeStickers() {
        assertEquals(4, StickerText.tokenBefore("a[微笑]b", 5, names::contains))
        assertEquals(0, StickerText.tokenBefore("a[微笑]b", 6, names::contains))
        assertEquals(0, StickerText.tokenBefore("a[别的]", 5, names::contains))
        assertEquals(0, StickerText.tokenBefore("]", 1, names::contains))
        assertEquals(0, StickerText.tokenBefore("", 0, names::contains))
    }

    @Test
    fun usedStickersAreOrderedByCountAndLimited() {
        var used = emptyList<Pair<String, Int>>()
        used = StickerText.count(used, listOf("a", "b", "b"))
        used = StickerText.count(used, listOf("a"))
        assertEquals(listOf("a" to 2, "b" to 1), used)

        used = StickerText.count(used, (1..40).map { "s$it" })
        assertEquals(24, used.size)
        assertEquals("a", used.first().first)

        used = StickerText.count(listOf("a" to 60, "b" to 3), listOf("a"))
        assertEquals(listOf("a" to 31, "b" to 2), used)
    }

    @Test
    fun deliveredMessageReplacesTheOneBeingSent() {
        val chat = Chat().with(message(10)).with(message(11, SendState.Sending, "x")).with(message(12))
        assertEquals(listOf("k10", "k12", "x"), chat.messages.map { it.key })

        val delivered = chat.with(message(13, key = "x"))
        assertEquals(listOf("k10", "k12", "x"), delivered.messages.map { it.key })
        assertTrue(delivered.messages.all { it.state == SendState.Sent })
        assertEquals(13L, delivered.last?.id)
    }

    @Test
    fun pagesMergeWithoutDuplicatesOrLosses() {
        val chat = Chat().with(message(5)).with(message(9, SendState.Failed, "f"))
        val newest = chat.withPage(listOf(message(3), message(4), message(5)), older = false, more = true)
        assertEquals(listOf(3L, 4L, 5L, 9L), newest.messages.map { it.id })
        assertTrue(newest.more && newest.loaded)

        val older = newest.withPage(listOf(message(1), message(2), message(3)), older = true, more = false)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 9L), older.messages.map { it.id })
        assertFalse(older.more)
    }

    @Test
    fun storedMessagesGoBelowTheLoadedOnes() {
        val live = message(9).copy(reactions = listOf(Reaction("赞", listOf("a"))))
        val chat = Chat().with(live).withStored(listOf(message(7), message(8), message(9)), more = true)
        assertEquals(listOf(7L, 8L, 9L), chat.messages.map { it.id })
        assertEquals(live, chat.messages.last())
        assertTrue(chat.opened && chat.stored && !chat.loaded)
    }

    @Test
    fun missedMessagesFillTheGap() {
        val waiting = Chat(newest = 3).withStored(listOf(message(2), message(3)), more = false)
        assertTrue(waiting.behind)
        val cached = waiting.arrived(message(8).copy(gap = true))
        assertEquals(3L, cached.newest)
        assertFalse(cached.behind)
        val reaction = listOf(Reaction("赞", listOf("a")))
        val chat = cached.with(message(9, SendState.Failed, "f")).caughtUp(listOf(message(5), message(8)), mapOf(2L to reaction))
        assertEquals(listOf(2L, 3L, 5L, 8L, 9L), chat.messages.map { it.id })
        assertTrue(chat.messages.none { it.gap })
        assertEquals(reaction, chat.messages.first().reactions)
        assertEquals(8L, chat.newest)
        assertEquals(12L, chat.arrived(message(12)).newest)
    }

    @Test
    fun messagesBeforeAnOpenGapWaitOnTheDevice() {
        val stored = listOf(message(1), message(2), message(6).copy(gap = true), message(7))
        val chat = Chat(newest = 7).withStored(stored, more = false).caughtUp(listOf(message(9)), emptyMap())
        assertEquals(listOf(6L, 7L, 9L), chat.messages.map { it.id })
        assertTrue(chat.stored && chat.more)
        val joined = chat.withPage(listOf(message(4), message(5)), older = true, more = false)
        assertEquals(listOf(4L, 5L, 6L, 7L, 9L), joined.messages.map { it.id })
        assertFalse(joined.more)
    }

    @Test
    fun trimmingKeepsTheNewestAndTheUnsentMessages() {
        val chat = Chat().withPage((1L..9L).map { message(it) }, older = false, more = false).with(message(3, SendState.Failed, "f")).trimmed(2)
        assertEquals(listOf("f", "k8", "k9"), chat.messages.map { it.key })
        assertTrue(chat.stored)
    }

    @Test
    fun formerGroupsStayInTheList() {
        val ui = FriendsUi(former = listOf(Group("g", "G", former = true)), chats = mapOf("g" to Chat(unread = 2, last = message(9))))
        assertEquals(listOf("g"), ui.conversations.map { it.id })
        assertEquals(2, ui.unread)
        assertEquals(null, ui.group("g"))
        assertTrue(ui.attachable.isEmpty())
    }

    @Test
    fun unreadCountsFriendsAndRequestsOnly() {
        val ui = FriendsUi(
            friends = listOf(Person("a", "A"), Person("b", "B", online = true)),
            requests = listOf(Person("c", "C")),
            chats = mapOf("a" to Chat(unread = 2, last = message(9)), "gone" to Chat(unread = 7)),
        )
        assertEquals(3, ui.unread)
        assertEquals(listOf("a", "b"), ui.conversations.map { it.id })
    }

    @Test
    fun groupPositionsOnlyMoveForward() {
        val chat = Chat(mentioned = true).counted(seq = 8, read = 3)
        assertEquals(5, chat.unread)
        assertTrue(chat.mentioned)

        val stale = chat.counted(seq = 6, read = 2)
        assertEquals(5, stale.unread)

        val read = stale.counted(read = 8)
        assertEquals(0, read.unread)
        assertFalse(read.mentioned)
    }

    @Test
    fun groupNotesStayOutOfTheChatList() {
        val note = ChatMessage(20, "n", mine = false, text = "", type = "join")
        val chat = Chat().with(message(10)).with(note)
        assertEquals(10L, chat.last?.id)
        assertEquals(2, chat.messages.size)
        assertTrue(note.isNote)
        assertFalse(note.copy(type = ChatMessage.RoomType).isNote)
    }

    @Test
    fun silentGroupsCountOnlyWhenMentioned() {
        val ui = FriendsUi(
            friends = listOf(Person("a", "A")),
            groups = listOf(Group("g", "G", joined = 5), Group("s", "S", silent = true), Group("m", "M", silent = true)),
            invites = listOf(GroupInvite("i", "I", "", 2, "A")),
            chats = mapOf(
                "g" to Chat(unread = 2),
                "s" to Chat(unread = 30, last = message(9)),
                "m" to Chat(unread = 4, mentioned = true, last = message(7)),
            ),
        )
        assertEquals(7, ui.unread)
        assertEquals(listOf("s", "m", "g", "a"), ui.conversations.map { it.id })
    }

    @Test
    fun mentionsNeedTheWholeName() {
        val people = listOf(Person("1", "Alex"), Person("2", "Alexa"), Person("3", "小 明"))
        assertEquals(listOf("1"), Mentions.find("hi @Alex", people))
        assertEquals(listOf("2"), Mentions.find("@Alexa[赞]", people))
        assertEquals(listOf("1", "3"), Mentions.find("@小 明 @Alex\n看", people))
        assertEquals(emptyList<String>(), Mentions.find("@Alexander Alex", people))

        assertEquals(listOf("1"), Mentions.find("看＠Alex ", people))

        assertEquals("Al", Mentions.typed("hi ＠Al", 6))
        assertEquals("Al", Mentions.typed("hi @Al there", 6))
        assertEquals("", Mentions.typed("@", 1))
        assertEquals(null, Mentions.typed("@Alex ", 6))
    }

    @Test
    fun everyoneKeepsOneReaction() {
        val first = message(1).copy(reactions = listOf(Reaction("赞", listOf("a", "b"))))
        assertEquals(listOf(Reaction("赞", listOf("b"))), first.toggled("a", "赞"))
        assertEquals(listOf(Reaction("赞", listOf("b")), Reaction("微笑", listOf("a"))), first.toggled("a", "微笑"))
        assertEquals(listOf(Reaction("赞", listOf("a", "b", "c"))), first.toggled("c", "赞"))
        assertTrue(message(1).copy(reactions = listOf(Reaction("赞", listOf("a")))).toggled("a", "赞").isEmpty())

        val chat = Chat().with(message(1)).with(message(2)).reacted(2, first.reactions)
        assertEquals(listOf(emptyList(), first.reactions), chat.messages.map { it.reactions })
    }

    @Test
    fun muteOfEveryoneSparesAdmins() {
        assertTrue(Group("g", "G", allMuted = true).isSilenced)
        assertFalse(Group("g", "G", allMuted = true, role = GroupRole.Admin).isSilenced)
        assertFalse(Group("g", "G").isSilenced)
    }

    @Test
    fun joinedGroupsCanBeAttached() {
        val ui = FriendsUi(
            groups = listOf(
                Group("a", "A", role = GroupRole.Owner),
                Group("b", "B", role = GroupRole.Admin),
                Group("c", "C"),
                Group("d", "D", role = GroupRole.Owner, official = true),
            ),
        )

        assertEquals(listOf("a", "b", "c"), ui.attachable.map { it.id })
    }

    @Test
    fun pagesOnlySeeTheirPartOfTheState() {
        val ui = FriendsUi(
            stage = FriendsStage.Online, myId = "me", communityVersion = 1,
            friends = listOf(Person("a", "Alice"), Person("b", "Bob")),
            groups = listOf(Group("g", "Camp", size = 2)),
            members = mapOf("g" to listOf(GroupMember(Person("a", "Alice")))),
            chats = mapOf("a" to Chat(unread = 1, last = message(2), messages = listOf(message(1), message(2))), "b" to Chat()),
        )
        val later = ui.copy(
            friends = listOf(Person("a", "Alice"), Person("b", "Bob", online = true)),
            chats = ui.chats + ("b" to Chat(last = message(3), messages = listOf(message(3)))),
        )

        assertEquals(ui.account, later.account)
        assertEquals("me", ui.account.myId)
        assertEquals(ui.groups, ui.account.groups)
        assertEquals(ui.only("a"), later.only("a"))
        assertEquals(ui.chats["a"], ui.only("a").chats["a"])
        assertFalse(ui.only("b") == later.only("b"))

        val opened = ui.copy(chats = ui.chats + ("b" to Chat(opened = true, stored = true)))
        assertEquals(ui.overview, opened.overview)
        assertEquals(ui.conversations, ui.overview.conversations)
        assertEquals(ui.unread, ui.overview.unread)
        assertFalse(ui.overview == later.overview)
    }
}
