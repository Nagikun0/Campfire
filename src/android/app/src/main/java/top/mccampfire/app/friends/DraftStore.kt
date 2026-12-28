package top.mccampfire.app.friends

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A [ForumDraft] the way it is written to its file. */
@Serializable
private data class StoredDraft(
    val id: String,
    val at: Long,
    val board: String,
    val title: String = "",
    val text: String = "",
    val style: String = "",
    val group: String = "",
    val photos: List<String> = emptyList(),
)

private val DraftFormat = Json { ignoreUnknownKeys = true }

/** The draft as the content of a file. */
internal fun ForumDraft.encoded(): String =
    DraftFormat.encodeToString(StoredDraft.serializer(), StoredDraft(id, at, board, title, body.text, body.style, group, photos))

/** Reads the content of a draft file; null when it is damaged. */
internal fun draftOf(content: String): ForumDraft? = try {
    DraftFormat.decodeFromString(StoredDraft.serializer(), content).run { ForumDraft(board, title, RichText.of(text, style), group, id, at, photos) }
} catch (_: SerializationException) {
    null
}

/**
 * The drafts of one account as files of this device. They are never uploaded or backed up by the system, and they stay
 * after signing out. Files are read and written one after the other on a background thread.
 */
internal class DraftStore(context: Context, account: String) {
    private val folder = File(File(context.noBackupFilesDir, Folder), hash(account))

    private fun file(id: String) = AtomicFile(File(folder, id + Ending))

    /** Reads all drafts, the one changed last first. */
    suspend fun all(): List<ForumDraft> = withContext(Thread) {
        folder.list().orEmpty()
            .map { it.removeSuffix(BackupEnding) }
            .filter { it.endsWith(Ending) }
            .distinct()
            .mapNotNull { name ->
                try {
                    draftOf(String(file(name.removeSuffix(Ending)).readFully()))
                } catch (_: IOException) {
                    null
                }
            }
            .sortedByDescending { it.at }
    }

    /** Writes [draft] over its earlier version; false when the device refuses. */
    suspend fun save(draft: ForumDraft): Boolean = withContext(Thread) {
        folder.mkdirs()
        val file = file(draft.id)
        try {
            val out = file.startWrite()
            try {
                out.write(draft.encoded().toByteArray())
                file.finishWrite(out)
                true
            } catch (_: IOException) {
                file.failWrite(out)
                false
            }
        } catch (_: IOException) {
            false
        }
    }

    suspend fun delete(id: String) = withContext(Thread) { file(id).delete() }

    private companion object {
        const val Folder = "drafts"
        const val Ending = ".json"
        const val BackupEnding = ".bak"

        /** All accounts share one thread. */
        val Thread = Dispatchers.IO.limitedParallelism(1)

        fun hash(account: String): String =
            MessageDigest.getInstance("SHA-256").digest("drafts:$account".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }
}
