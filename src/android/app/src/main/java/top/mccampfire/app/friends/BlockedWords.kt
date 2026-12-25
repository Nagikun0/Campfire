package top.mccampfire.app.friends

import org.json.JSONArray

/** Finds the refused parts named by the service in the text they were written in. */
object BlockedWords {
    private const val Sticker = "\\[[^\\[\\]\\s]{1,12}\\]"

    /** The refused parts in the field of an answer. */
    fun read(words: JSONArray?): List<String> = if (words == null) emptyList() else (0 until words.length()).map(words::optString)

    /** Places of the [words] in the [text], in order and without overlaps. */
    fun find(text: String, words: List<String>): List<IntRange> {
        if (words.isEmpty()) return emptyList()
        val marked = BooleanArray(text.length)
        words.map(::pattern).filter { it.isNotEmpty() }.forEach { pattern ->
            Regex(pattern).findAll(text).forEach { match -> match.range.forEach { marked[it] = true } }
        }
        return buildList {
            var start = -1
            for (at in 0..marked.size) {
                val on = at < marked.size && marked[at]
                if (on && start < 0) start = at
                if (!on && start >= 0) {
                    add(start until at)
                    start = -1
                }
            }
        }
    }

    /** The parts of the [places] inside one section of the text, counted from its [start]. */
    fun within(places: List<IntRange>, start: Int, length: Int): List<IntRange> =
        places.map { (it.first - start).coerceAtLeast(0)..(it.last - start).coerceAtMost(length - 1) }.filterNot { it.isEmpty() }

    /** A pattern for a word; blanks match any blanks, and stickers may stand between the characters. */
    private fun pattern(word: String): String {
        val text = word.trim()
        val pattern = StringBuilder()
        var blank = false
        text.forEach { char ->
            if (char.isWhitespace()) {
                if (!blank) pattern.append("(?:\\s|$Sticker)+")
                blank = true
                return@forEach
            }
            if (char.isLowSurrogate()) {
                pattern.append(char)
                return@forEach
            }
            if (pattern.isNotEmpty() && !blank) pattern.append("(?:$Sticker)*")
            blank = false
            if (char.code < 128 && !char.isLetterOrDigit()) pattern.append('\\')
            pattern.append(char)
        }
        val latin = text.isNotEmpty() && text.all { it.code < 128 && it.isLetterOrDigit() }
        return if (latin) "(?<![A-Za-z0-9])$pattern(?![A-Za-z0-9])" else pattern.toString()
    }
}
