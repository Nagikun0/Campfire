package top.mccampfire.app.friends

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun JSONObject.readReply(): MessageReply? = optJSONObject("reply")?.let {
    MessageReply(it.optLong("id"), it.optString("by"), it.optString("name"), it.optString("text"))
}

/** A stored avatar: Base64 [data] of the version [tag]. */
class StoredAvatar(val id: String, val tag: String, val data: String)

/** Stored [messages], oldest first; [older] tells whether this device holds more before them. */
class StoredPage(val messages: List<ChatMessage>, val older: Boolean)

/** Result of storing a page: whether messages before it may be missing, and whether this device holds [older] ones. */
class StoredMerge(val gap: Boolean, val older: Boolean)

/** What the pages need before the first connection: the answers of the service by name, the chats and the avatars. */
class StoredLists(val answers: Map<String, String>, val chats: Map<String, Chat>, val avatars: List<StoredAvatar>)

/**
 * Local copy of the lists, chats and messages of one account, in the files the system never backs up. It stays after
 * signing out. Writes run in order on a background thread, and reads see all writes made before them.
 */
class ChatStore private constructor(context: Context, private val file: File) {
    /** Called on the background thread after a damaged file was set aside; the store is empty then. */
    @Volatile
    var onDamaged: () -> Unit = {}

    /** Whether SQLite reported damage that is not handled yet. */
    private var damaged = false

    private val helper = object : SQLiteOpenHelper(context, file.path, null, Version, { damaged = true }) {
        override fun onCreate(db: SQLiteDatabase) = create(db)

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun create(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE answers(name TEXT PRIMARY KEY NOT NULL,body TEXT NOT NULL)")
        db.execSQL("CREATE TABLE avatars(id TEXT PRIMARY KEY NOT NULL,tag TEXT NOT NULL,data TEXT NOT NULL,at INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE chats(peer TEXT PRIMARY KEY NOT NULL,unread INTEGER NOT NULL,seq INTEGER NOT NULL,seen INTEGER NOT NULL," +
                "mentioned INTEGER NOT NULL,base TEXT NOT NULL,since INTEGER NOT NULL,newest INTEGER NOT NULL,last TEXT)",
        )
        db.execSQL(
            "CREATE TABLE messages(peer TEXT NOT NULL,id INTEGER NOT NULL,mine INTEGER NOT NULL,client TEXT NOT NULL,error TEXT,gap INTEGER NOT NULL,body TEXT NOT NULL," +
                "PRIMARY KEY(peer,mine,client)) WITHOUT ROWID",
        )
        db.execSQL("CREATE INDEX message_order ON messages(peer,id)")
    }

    /** Runs [work] on the open file; a damaged one is set aside, and [work] runs once more on a new one. */
    private fun <T> access(work: (SQLiteDatabase) -> T): T {
        damaged = false
        return try {
            work(helper.writableDatabase)
        } catch (e: RuntimeException) {
            if (!damaged) throw e
            helper.close()
            setAside()
            onDamaged()
            work(helper.writableDatabase)
        }
    }

    /** Renames the damaged file; it takes the place of an earlier one. */
    private fun setAside() = SideFiles.forEach { side ->
        val target = File(file.path + DamagedSuffix + side)
        target.delete()
        File(file.path + side).renameTo(target)
    }

    /** Runs [work] in one transaction; a failed one leaves the stored data as it was. */
    private fun write(work: (SQLiteDatabase) -> Unit) {
        scope.launch {
            try {
                access { db -> db.transaction { work(this) } }
            } catch (_: SQLException) {
            }
        }
    }

    private suspend fun <T> read(fallback: T, work: (SQLiteDatabase) -> T): T = scope.async {
        try {
            access(work)
        } catch (_: SQLException) {
            fallback
        } catch (_: JSONException) {
            fallback
        }
    }.await()

    /** Returns the lists, without the messages. */
    suspend fun load(): StoredLists = read(StoredLists(emptyMap(), emptyMap(), emptyList())) { db ->
        db.execSQL("DELETE FROM avatars WHERE id NOT IN (SELECT id FROM avatars ORDER BY at DESC LIMIT $AvatarLimit)")
        StoredLists(
            db.rows("SELECT name,body FROM answers") { getString(0) to getString(1) }.toMap(),
            db.rows("SELECT peer,unread,seq,seen,mentioned,base,since,newest,last FROM chats") {
                getString(0) to Chat(
                    unread = getInt(1),
                    seq = getLong(2),
                    read = getLong(3),
                    mentioned = getInt(4) == 1,
                    base = getString(5),
                    since = getLong(6),
                    newest = getLong(7),
                    last = if (isNull(8)) null else decode(getString(8)),
                )
            }.toMap(),
            db.rows("SELECT id,tag,data FROM avatars") { StoredAvatar(getString(0), getString(1), getString(2)) },
        )
    }

    /** Up to [limit] delivered messages before [before]; without [across] the page starts at the first gap at the latest. */
    suspend fun page(peer: String, before: Long, limit: Int, across: Boolean): StoredPage = read(StoredPage(emptyList(), false)) { db ->
        val rows = db.rows(
            "SELECT body,gap FROM messages WHERE peer=? AND id<? AND error IS NULL ORDER BY id DESC LIMIT ${limit + 1}",
            peer,
            before.toString(),
        ) { decode(getString(0)).copy(gap = getInt(1) == 1) }
        val end = if (across) -1 else rows.indexOfFirst { it.gap }
        val taken = rows.take(if (end in 0 until limit) end + 1 else limit)
        StoredPage(taken.asReversed(), rows.size > taken.size)
    }

    /** The messages of a chat that were not delivered. */
    suspend fun failed(peer: String): List<ChatMessage> = read(emptyList()) { db ->
        db.rows("SELECT body,error FROM messages WHERE peer=? AND error IS NOT NULL ORDER BY id", peer) {
            decode(getString(0)).copy(state = SendState.Failed, error = getString(1))
        }
    }

    fun saveAnswer(name: String, body: String) = saveAnswer(name) { body }

    /** Saves an answer whose text [body] builds on the background thread. */
    fun saveAnswer(name: String, body: () -> String) = write { db ->
        db.replace("answers", null, ContentValues().apply {
            put("name", name)
            put("body", body())
        })
    }

    /** The stored answers whose names start with [prefix]. */
    suspend fun answers(prefix: String): Map<String, String> = read(emptyMap<String, String>()) { db ->
        db.rows("SELECT name,body FROM answers WHERE name LIKE ?", "$prefix%") { getString(0) to getString(1) }.toMap()
    }

    fun dropAnswers(prefix: String) = write { db -> db.delete("answers", "name LIKE ?", arrayOf("$prefix%")) }

    fun saveAvatars(list: List<StoredAvatar>) = write { db ->
        list.forEach { avatar ->
            db.replace("avatars", null, ContentValues().apply {
                put("id", avatar.id)
                put("tag", avatar.tag)
                put("data", avatar.data)
                put("at", System.currentTimeMillis())
            })
        }
    }

    /** Saves the state of chats, without their messages. */
    fun saveChats(chats: Map<String, Chat>) = write { db ->
        chats.forEach { (peer, chat) ->
            db.replace("chats", null, ContentValues().apply {
                put("peer", peer)
                put("unread", chat.unread)
                put("seq", chat.seq)
                put("seen", chat.read)
                put("mentioned", if (chat.mentioned) 1 else 0)
                put("base", chat.base)
                put("since", chat.since)
                put("newest", chat.newest)
                put("last", chat.last?.let(::encode))
            })
        }
    }

    /** Saves messages; one with the same key takes the place of the stored one. */
    fun save(peer: String, messages: List<ChatMessage>) = write { db -> messages.forEach { db.insert(peer, it) } }

    /**
     * Saves a [page] with every message of the service from its first one up to [before]; [more] tells whether the service
     * holds older ones. The page joins the stored messages where the two meet.
     */
    suspend fun merge(peer: String, page: List<ChatMessage>, before: Long, more: Boolean): StoredMerge = read(StoredMerge(more, false)) { db ->
        db.transaction {
            val from = page.firstOrNull()?.id ?: before
            val lowest = rows(
                "SELECT gap FROM messages WHERE peer=? AND id>=? AND id<? AND error IS NULL ORDER BY id LIMIT 1",
                peer,
                from.toString(),
                before.toString(),
            ) { getInt(0) == 1 }.firstOrNull()
            val gap = more && lowest != false
            execSQL("UPDATE messages SET gap=0 WHERE peer=? AND id>=? AND id<=? AND gap=1", arrayOf<Any>(peer, if (page.isEmpty() && before == Long.MAX_VALUE) 0 else from, before))
            page.forEachIndexed { index, message -> insert(peer, message.copy(gap = gap && index == 0)) }
            val older = rows("SELECT 1 FROM messages WHERE peer=? AND id<? AND error IS NULL LIMIT 1", peer, from.toString()) { true }.isNotEmpty()
            StoredMerge(gap, older)
        }
    }

    /** Saves a [page] with every message after [after]. */
    fun fill(peer: String, page: List<ChatMessage>, after: Long) = write { db ->
        db.execSQL("UPDATE messages SET gap=0 WHERE peer=? AND id>? AND gap=1", arrayOf<Any>(peer, after))
        page.forEach { db.insert(peer, it) }
    }

    /** Marks that messages may be missing before every stored one. */
    fun unlink() = write { db -> db.execSQL("UPDATE messages SET gap=1 WHERE error IS NULL") }

    /** Deletes the delivered messages of a chat. */
    fun drop(peer: String) = write { db -> db.delete("messages", "peer=? AND error IS NULL", arrayOf(peer)) }

    /** Saves the reactions of delivered messages by message id. */
    fun react(peer: String, changes: Map<Long, List<Reaction>>) = write { db ->
        changes.forEach { (id, reactions) ->
            val values = arrayOf(peer, id.toString())
            db.rows("SELECT body FROM messages WHERE peer=? AND id=? AND error IS NULL", *values) { decode(getString(0)) }.forEach {
                val body = ContentValues().apply { put("body", encode(it.copy(reactions = reactions))) }
                db.update("messages", body, "peer=? AND id=? AND mine=${if (it.mine) 1 else 0} AND error IS NULL", values)
            }
        }
    }

    /** Deletes a chat with all its messages. */
    fun forget(peer: String) = write { db ->
        db.delete("messages", "peer=?", arrayOf(peer))
        db.delete("chats", "peer=?", arrayOf(peer))
        db.delete("answers", "name=?", arrayOf(MembersPrefix + peer))
    }

    /** Deletes all chats and messages with their traces in the file, and a damaged file set aside; the lists of friends, groups and avatars stay. */
    fun clear() {
        write { db ->
            db.delete("messages", null, null)
            db.delete("chats", null, null)
            db.delete("answers", "name=?", arrayOf(FormerAnswer))
        }
        scope.launch {
            try {
                access { it.execSQL("VACUUM") }
            } catch (_: SQLException) {
            }
            SideFiles.forEach { File(file.path + DamagedSuffix + it).delete() }
        }
    }

    fun close() {
        scope.launch { helper.close() }
    }

    private fun SQLiteDatabase.insert(peer: String, message: ChatMessage) {
        replace("messages", null, ContentValues().apply {
            put("peer", peer)
            put("id", message.id)
            put("mine", if (message.mine) 1 else 0)
            put("client", if (message.mine) message.key else message.by + message.key)
            put("gap", if (message.gap) 1 else 0)
            if (message.state == SendState.Sent) putNull("error") else put("error", message.error ?: "network")
            put("body", encode(message))
        })
    }

    private fun <T> SQLiteDatabase.rows(sql: String, vararg values: String, read: Cursor.() -> T): List<T> =
        rawQuery(sql, values).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.read()) } }

    companion object {
        /** Prefix of the stored member lists. */
        const val MembersPrefix = "members:"

        /** Name of the stored groups the user is no longer in. */
        const val FormerAnswer = "former"
        private const val Version = 1
        private const val Folder = "chats"
        private const val AvatarLimit = 1000
        private const val DamagedSuffix = ".damaged"

        /** Endings of the database file and the files SQLite keeps beside it. */
        private val SideFiles = listOf("", "-journal", "-wal", "-shm")
        private const val TokenKey = "token"
        private const val AccountKey = "account"

        /** Names of stores that belong to a sign-in instead of an account. */
        private val SignInFile = Regex("[0-9a-f]{32}\\.db.*")

        /** All stores share one thread. */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

        /** Opens the store of the account with [id]. */
        suspend fun open(context: Context, id: String): ChatStore = scope.async {
            val folder = File(context.noBackupFilesDir, Folder)
            folder.mkdirs()
            folder.listFiles()?.filter { SignInFile.matches(it.name) }?.forEach { it.delete() }
            ChatStore(context, File(folder, "account-" + hash("chats:$id") + ".db"))
        }.await()

        private fun hash(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

        private fun preferences(context: Context) = context.getSharedPreferences("chats", Context.MODE_PRIVATE)

        /** Remembers which account [token] belongs to. */
        fun remember(context: Context, token: String, id: String) =
            preferences(context).edit { putString(TokenKey, hash("token:$token")).putString(AccountKey, id) }

        /** Id of the account [token] belongs to, or null when it is not known yet. */
        fun accountOf(context: Context, token: String): String? =
            preferences(context).run { if (getString(TokenKey, null) == hash("token:$token")) getString(AccountKey, null) else null }

        private fun encode(message: ChatMessage): String = JSONObject()
            .put("id", message.id)
            .put("key", message.key)
            .put("mine", message.mine)
            .put("text", message.text)
            .put("seq", message.seq)
            .put("by", message.by)
            .put("name", message.name)
            .put("type", message.type)
            .put("extra", message.extra)
            .put("reply", message.reply?.let { JSONObject().put("id", it.id).put("by", it.by).put("name", it.name).put("text", it.text) })
            .put("words", JSONArray(message.blocked))
            .put("reactions", JSONArray(message.reactions.map { JSONObject().put("name", it.name).put("users", JSONArray(it.users)) }))
            .toString()

        private fun decode(text: String): ChatMessage {
            val row = JSONObject(text)
            val reactions = row.getJSONArray("reactions")
            return ChatMessage(
                id = row.getLong("id"),
                key = row.getString("key"),
                mine = row.getBoolean("mine"),
                text = row.getString("text"),
                seq = row.getLong("seq"),
                by = row.getString("by"),
                name = row.getString("name"),
                type = row.getString("type"),
                extra = row.getString("extra"),
                reply = row.readReply(),
                blocked = BlockedWords.read(row.optJSONArray("words")),
                reactions = (0 until reactions.length()).map { index ->
                    val item = reactions.getJSONObject(index)
                    val users = item.getJSONArray("users")
                    Reaction(item.getString("name"), (0 until users.length()).map(users::getString))
                },
            )
        }
    }
}
