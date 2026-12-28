package top.mccampfire.app.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.mccampfire.app.feature.forum.stripPhotoMetadata

class ForumModelsTest {
    @Test
    fun stripOnlyJpegHeadersAndPreserveEscapedScanBytes() {
        val soi = byteArrayOf(-1, -40)
        val table = byteArrayOf(-1, -37, 0, 3, 1)
        val scan = byteArrayOf(-1, -38, 0, 8, 1, 1, 0, 0, 63, 0, -1, 0, -31, -1, -39)
        val metadata = byteArrayOf(-1, -32, 0, 3, 1, -1, -31, 0, 3, 2, -1, -30, 0, 3, 3)
        val comment = byteArrayOf(-1, -2, 0, 3, 4)
        val result = stripPhotoMetadata(soi + metadata + table + comment + scan)
        assertTrue((soi + table + scan).contentEquals(result))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectTruncatedJpegSegment() {
        stripPhotoMetadata(byteArrayOf(-1, -40, -1, -30, 0, 8, 1))
    }

    @Test
    fun photoReferencesSurviveDraftRoundTripInOrder() {
        val draft = ForumDraft(id = "local", photos = listOf("second", "first"))
        assertFalse(draft.isEmpty)
        assertEquals(draft.photos, draftOf(draft.encoded())?.photos)
        assertTrue(draftOf("""{"id":"old","at":0,"board":"chat"}""")!!.photos.isEmpty())
    }

    @Test
    fun configuredBoardsFollowLanguageOrderAndAccountRole() {
        val board = ForumBoard("mine", "chip", zh = "硬件开发", short = "硬件", en = "Hardware", yue = "硬件開發")
        assertEquals("Hardware", board.title(java.util.Locale.ENGLISH, true))
        assertEquals("硬件开发", board.title(java.util.Locale.TAIWAN, false))
        assertEquals("硬件開發", board.title(java.util.Locale.forLanguageTag("yue-Hant-HK"), false))
        assertEquals("硬件", board.title(java.util.Locale.CHINA, true))
        val boards = listOf(board.copy(key = "notice", adminOnly = true), board)
        assertEquals(listOf(board), boards.writable(false))
        assertEquals(boards, boards.writable(true))
        assertTrue(board.key != ForumFeed.Mine)
        assertTrue(emptyList<ForumBoard>().writable(true).isEmpty())
        assertEquals(listOf("link", "help", "maps", "chat"), initialBoards.map { it.key })
    }

    @Test
    fun boardFolderUsesServerMembershipAfterPermissionFiltering() {
        val boards = listOf(
            ForumBoard("server", "server"),
            ForumBoard("build2", "map", adminOnly = true, inMc = true),
            ForumBoard("mc", "tools"),
        )
        val browsing = BoardGrid(boards, includeAll = true)
        assertEquals(listOf("", McFolder, "server", "mc"), browsing.outer)
        assertEquals(listOf("build2"), browsing.mc)
        assertEquals(listOf("server", "mc"), BoardGrid(boards.writable(false), false).outer)
        assertEquals(listOf(McFolder, "server", "mc"), BoardGrid(boards.writable(true), false).outer)
        assertEquals(listOf("link", "help", "maps", "chat"), BoardGrid(initialBoards, true).mc)
    }

    @Test
    fun removedFloorLeavesWithItsLastReply() {
        val floor = ForumComment(id = 1, author = null, body = "", replies = 1, gone = true)
        val reply = ForumComment(id = 2, author = null, body = "Text", replyId = 1)
        val thread = ForumThread(id = 9, floors = listOf(floor)).withReplies(1, listOf(reply))
        assertEquals(emptyList<ForumComment>(), thread.without(reply).floors)
    }

    @Test
    fun aFinishedCaseLeavesTheListAndItsCount() {
        val cases = ForumCases(ForumCases.Reports, held = 2, reports = 3).with(listOf(ForumCase("post", 1), ForumCase("comment", 1)), emptyList(), 0)
        val left = cases.without("post/1")
        assertEquals(listOf("comment/1"), left.items.map { it.key })
        assertEquals(2, left.reports)
        assertEquals(2, left.held)
        assertEquals(left, left.without("post/1"))
    }

    @Test
    fun moderatorsManageOnlyMembers() {
        val member = Person("m", "M")
        val moderator = member.copy(role = 1)
        assertTrue(FriendsUi(role = 1).canManage(member))
        assertTrue(FriendsUi(role = 1).canManage(null))
        assertFalse(FriendsUi(role = 1).canManage(moderator))
        assertTrue(FriendsUi(role = 2).canManage(moderator))
        assertFalse(FriendsUi().canManage(member))
    }

    private val ann = Person("a", "Ann")
    private val ben = Person("b", "Ben")

    private fun post(id: Long, author: Person? = ann) = ForumPost(id, author, "chat", "Title", "Start")

    private fun comment(id: Long, held: Boolean = false) = ForumComment(id, ben, "Text $id", held = held)

    @Test
    fun editingKeepsTheOriginalAndUsesNoDraftId() {
        val source = post(9).copy(style = "b0,3", group = Group("g", "Group"), editedAt = 1712345678)
        val edit = ForumCenter.Revision(source)
        val initial = edit.content.value
        assertTrue(initial.id.isEmpty())
        assertEquals(source.board, initial.board)
        assertEquals(source.style, initial.body.style)
        assertEquals("g", initial.group)
        edit.content.value = initial.copy(title = "New title", group = "")
        assertEquals("Title", edit.original.title)
        assertEquals("g", edit.original.group)
        assertEquals(1712345678L, edit.post.editedAt)
    }

    @Test
    fun personalShelfCountsHeldAndRemovedPostsAcrossPages() {
        val first = ForumFeed(ForumFeed.Mine, total = 3).with(listOf(post(9), post(8).copy(held = true)), 8)
        val all = first.with(listOf(post(7).copy(removed = true)), 0)
        assertEquals(3, all.total)
        assertEquals(listOf(true, false, false), all.posts?.map { it.isPublic })
        assertEquals(2, all.dropped(8).dropped(8).total)
    }

    @Test
    fun aPageThatOverlapsAddsOnlyNewPosts() {
        val feed = ForumFeed(posts = listOf(post(9), post(8)), next = 8, loading = true).with(listOf(post(8), post(7)), 0)

        assertEquals(listOf(9L, 8L, 7L), feed.posts?.map { it.id })
        assertEquals(0L, feed.next)
        assertFalse(feed.loading)
    }

    @Test
    fun updatingAPostKeepsItsShortenedText() {
        val feed = ForumFeed(posts = listOf(post(9), post(8)))
            .updated(post(8).copy(body = "Start and the rest", likes = 3, liked = true, comments = 2))

        val changed = feed.posts!!.last()
        assertEquals("Start", changed.body)
        assertEquals(3, changed.likes)
        assertTrue(changed.liked)
        assertEquals(2, changed.comments)
    }

    @Test
    fun blockingLeavesOutOnlyThatAuthor() {
        val feed = ForumFeed(posts = listOf(post(3, ann), post(2, ben), post(1, null))).without("b")

        assertEquals(listOf(3L, 1L), feed.posts?.map { it.id })
    }

    @Test
    fun savedPostsMoveToTheFrontAndAreCounted() {
        val feed = ForumFeed(ForumFeed.Saved, listOf(post(9), post(8)), next = 4, total = 12)

        val added = feed.added(post(3))
        assertEquals(listOf(3L, 9L, 8L), added.posts?.map { it.id })
        assertEquals(13, added.total)
        assertEquals(4L, added.next)
        assertEquals(13, added.added(post(8)).total)

        val left = added.dropped(9).dropped(77)
        assertEquals(listOf(3L, 8L), left.posts?.map { it.id })
        assertEquals(12, left.total)
        assertEquals(10, feed.without("a").total)
    }

    @Test
    fun savedPostsThatAreNotLoadedStayUnknown() {
        val feed = ForumFeed(ForumFeed.Saved).added(post(1)).dropped(2)

        assertNull(feed.posts)
        assertNull(feed.total)
    }

    @Test
    fun aDraftComesBackFromItsFile() {
        val body = RichText.of("Heading\nBold \"text\" 🔥", "h0,7 b8,4")
        val draft = ForumDraft("maps", " Title ", body, group = "g1", id = "one", at = 1234)

        val read = draftOf(draft.encoded())
        assertEquals(draft, read)
        assertEquals(body.style, read?.body?.style)
    }

    @Test
    fun damagedDraftsAreLeftOut() {
        assertNull(draftOf(""))
        assertNull(draftOf("{\"id\":\"one\",\"at\":12"))
        assertNull(draftOf("{\"title\":\"No id\"}"))
        assertEquals("one", draftOf("{\"id\":\"one\",\"at\":1,\"board\":\"chat\",\"later\":true}")?.id)
    }

    @Test
    fun aDraftIsEmptyUntilSomethingIsWritten() {
        assertTrue(ForumDraft("maps", " ", RichText.of("\n"), group = "g1", id = "one").isEmpty)
        assertFalse(ForumDraft(title = "Title").isEmpty)
        assertFalse(ForumDraft(body = RichText.of("Text")).isEmpty)
    }

    @Test
    fun floorsStayInOrderWithoutDuplicates() {
        val thread = ForumThread(1, post(1), listOf(comment(1), comment(2), comment(40))).with(listOf(comment(3), comment(40)))

        assertEquals(listOf(1L, 2L, 3L, 40L), thread.floors.map { it.id })
    }

    @Test
    fun repliesBelongToTheirFloor() {
        val thread = ForumThread(1, post(1), listOf(comment(1), comment(2)))
            .withReplies(2, listOf(comment(5), comment(4)))
            .withReplies(2, listOf(comment(4)))

        assertEquals(listOf(4L, 5L), thread.replies[2]?.comments?.map { it.id })
        assertEquals(2L, thread.floorOf(comment(5)))
        assertEquals(1L, thread.floorOf(comment(1)))
    }

    @Test
    fun deletingAReplyLowersBothCounters() {
        val thread = ForumThread(1, post(1).copy(comments = 3), listOf(comment(1).copy(replies = 2)))
            .withReplies(1, listOf(comment(4), comment(5, held = true)))

        val left = thread.without(comment(4))
        assertEquals(2, left.post?.comments)
        assertEquals(1, left.floors.single().replies)
        assertEquals(3, thread.without(comment(5, held = true)).post?.comments)
    }

    @Test
    fun deletingAFloorTakesItsReplies() {
        val floor = comment(1).copy(replies = 2)
        val left = ForumThread(1, post(1).copy(comments = 4), listOf(floor, comment(2)))
            .withReplies(1, listOf(comment(4), comment(5)))
            .without(floor)

        assertEquals(1, left.post?.comments)
        assertEquals(listOf(2L), left.floors.map { it.id })
        assertTrue(left.replies.isEmpty())
    }

    @Test
    fun draftsAreChecked() {
        assertEquals("title_empty", ForumDraft(title = "  ", body = RichText.of("Text")).problem)
        assertEquals("empty", ForumDraft(title = "Title", body = RichText.of("\n")).problem)
        assertEquals("long", ForumDraft(title = "Title", body = RichText.of("x".repeat(ForumPost.BodyLimit + 1))).problem)
        assertNull(ForumDraft(title = "Title", body = RichText.of("Text")).problem)
    }

    @Test
    fun limitedNeverSplitsACharacter() {
        assertEquals("ab", "abc".limited(2))
        assertEquals("a", "a\uD83D\uDE00".limited(2))
        assertEquals("a\uD83D\uDE00", "a\uD83D\uDE00".limited(3))
    }
}
