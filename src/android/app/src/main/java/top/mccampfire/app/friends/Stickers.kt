package top.mccampfire.app.friends

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import java.text.BreakIterator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** A run of plain text, or one sticker. */
data class MessagePart(val text: String = "", val sticker: String? = null)

/** A sticker in a text, from its opening bracket at [start] up to [end], exclusive. */
data class StickerRange(val name: String, val start: Int, val end: Int)

/** Maps offsets between a text and its shown form, where each of [ranges] takes one character. */
class StickerOffsets(private val ranges: List<StickerRange>) {
    /** Offset in the shown form; an offset inside a sticker maps to the end of that sticker. */
    fun toShown(offset: Int): Int {
        var hidden = 0
        for (range in ranges) {
            if (offset <= range.start) break
            if (offset < range.end) return range.start - hidden + 1
            hidden += range.end - range.start - 1
        }
        return offset - hidden
    }

    /** Offset in the text, always outside the stickers. */
    fun toText(offset: Int): Int {
        var hidden = 0
        for (range in ranges) {
            if (offset <= range.start - hidden) break
            hidden += range.end - range.start - 1
        }
        return offset + hidden
    }

    /** Moves a cursor inside a sticker to the edge that lies away from its [previous] offset. */
    fun snapCursor(offset: Int, previous: Int): Int {
        val range = rangeAround(offset) ?: return offset
        return if (previous > offset) range.start else range.end
    }

    /** The start of the sticker around [offset], or [offset]. */
    fun startAround(offset: Int): Int = rangeAround(offset)?.start ?: offset

    /** The end of the sticker around [offset], or [offset]. */
    fun endAround(offset: Int): Int = rangeAround(offset)?.end ?: offset

    private fun rangeAround(offset: Int): StickerRange? = ranges.firstOrNull { offset > it.start && offset < it.end }
}

/** The text form of stickers: a name in square brackets. */
object StickerText {
    private const val UsedLimit = 24
    private const val CountLimit = 60
    private val Token = Regex("""\[([^\[\]\s]{1,12})]""")

    /** The stickers of a text, in order. */
    fun find(text: String, exists: (String) -> Boolean): List<StickerRange> = Token.findAll(text)
        .map { StickerRange(it.groupValues[1], it.range.first, it.range.last + 1) }
        .filter { exists(it.name) }
        .toList()

    /** Splits a message into plain text and stickers, in order. */
    fun split(message: String, exists: (String) -> Boolean): List<MessagePart> {
        val parts = mutableListOf<MessagePart>()
        var start = 0
        for (range in find(message, exists)) {
            if (range.start > start) parts += MessagePart(text = message.substring(start, range.start))
            parts += MessagePart(sticker = range.name)
            start = range.end
        }
        if (start < message.length) parts += MessagePart(text = message.substring(start))
        return parts
    }

    /** Length of the sticker that ends right before [cursor], or 0. */
    fun tokenBefore(text: String, cursor: Int, exists: (String) -> Boolean): Int {
        if (cursor < 1 || text[cursor - 1] != ']') return 0
        val open = text.lastIndexOf('[', cursor - 1)
        return if (open >= 0 && exists(text.substring(open + 1, cursor - 1))) cursor - open else 0
    }

    /** Where the sticker or the character that ends at [cursor] starts. */
    fun deleteStart(text: String, cursor: Int, exists: (String) -> Boolean): Int {
        val sticker = tokenBefore(text, cursor, exists)
        if (sticker > 0) return cursor - sticker
        val characters = BreakIterator.getCharacterInstance()
        characters.setText(text)
        return characters.preceding(cursor).coerceAtLeast(0)
    }

    /** Counts [sent] stickers as used; the most used come first and counts shrink over time. */
    fun count(used: List<Pair<String, Int>>, sent: List<String>): List<Pair<String, Int>> {
        var next = used
        for (name in sent.distinct()) {
            val count = next.firstOrNull { it.first == name }?.second ?: 0
            next = listOf(name to count + 1) + next.filterNot { it.first == name }
        }
        if (next.any { it.second > CountLimit }) next = next.map { it.first to (it.second + 1) / 2 }
        return next.sortedByDescending { it.second }.take(UsedLimit)
    }
}

/** The built-in chat stickers and how often each one is used. */
class Stickers(context: Context) {
    private val assets = context.assets
    private val preferences = context.getSharedPreferences("stickers", Context.MODE_PRIVATE)
    private val images = LruCache<String, ImageBitmap>(480)

    /** File names by sticker name, in display order. */
    private val files: Map<String, String> by lazy {
        assets.open("stickers/list.txt").bufferedReader().useLines { lines ->
            lines.filter { ' ' in it }.associateTo(LinkedHashMap()) { it.substringAfter(' ') to it.substringBefore(' ') }
        }
    }

    val names: List<String> by lazy { files.keys.toList() }

    private var counts: List<Pair<String, Int>> = preferences.getString(UsedKey, null).orEmpty().split(';').mapNotNull { entry ->
        val count = entry.substringAfterLast(':', "").toIntOrNull() ?: return@mapNotNull null
        entry.substringBeforeLast(':') to count
    }
    private val mutableUsed = MutableStateFlow(counts.map { it.first })

    /** The stickers sent most often, most used first. */
    val used: StateFlow<List<String>> = mutableUsed.asStateFlow()

    fun exists(name: String): Boolean = name in files

    fun split(message: String): List<MessagePart> = StickerText.split(message, ::exists)

    /** Counts the stickers of a sent message as used. */
    fun countUsed(message: String) {
        val sent = split(message).mapNotNull { it.sticker }
        if (sent.isEmpty()) return
        counts = StickerText.count(counts, sent)
        mutableUsed.value = counts.map { it.first }
        preferences.edit { putString(UsedKey, counts.joinToString(";") { it.first + ":" + it.second }) }
    }

    /** The picture of a sticker when it is already in memory. */
    fun cached(name: String): ImageBitmap? = images.get(name)

    /** Reads the picture of a sticker. */
    suspend fun load(name: String): ImageBitmap? = cached(name) ?: withContext(Dispatchers.IO) {
        val file = files[name] ?: return@withContext null
        assets.open("stickers/$file.webp").use { BitmapFactory.decodeStream(it) }?.also { it.prepareToDraw() }?.asImageBitmap()?.also { images.put(name, it) }
    }

    private companion object {
        const val UsedKey = "used"
    }
}
