package top.mccampfire.app.friends

/** What a whole line of a post is. */
enum class RichBlock(val code: Char) {
    Text(' '), Heading('h'), List('u'), Quote('q'), Code('c')
}

/** Text color in a post. */
enum class RichColor(val code: Char) {
    Red('r'), Orange('o'), Green('g'), Blue('l'), Purple('p')
}

/** Format of one character. */
data class RichMark(val bold: Boolean = false, val strike: Boolean = false, val color: RichColor? = null)

/** Text of a post with its format: a mark for every character and a block for every line. */
class RichText private constructor(val text: String, private val marks: List<RichMark>, private val blocks: List<RichBlock>) {
    /** A line from [start] to [end], without the line break. */
    data class Line(val start: Int, val end: Int, val block: RichBlock)

    /** Characters from [start] to [end] with the same mark. */
    data class Run(val start: Int, val end: Int, val mark: RichMark)

    val lines: List<Line> by lazy {
        var start = 0
        text.split('\n').mapIndexed { index, line -> Line(start, start + line.length, blocks[index]).also { start = it.end + 1 } }
    }

    fun runs(from: Int, to: Int): List<Run> = buildList {
        var start = from
        for (index in from until to) {
            if (index + 1 == to || marks[index + 1] != marks[index]) {
                add(Run(start, index + 1, marks[index]))
                start = index + 1
            }
        }
    }

    private fun lineAt(index: Int): Int = (0 until index).count { text[it] == '\n' }

    /** The block of all lines touched by the selection, or null when they differ. */
    fun blockOf(start: Int, end: Int): RichBlock? = blocks.subList(lineAt(start), lineAt(end) + 1).distinct().singleOrNull()

    /** The mark of the selection: of its characters, or of the character before the cursor. */
    fun markOf(start: Int, end: Int): RichMark {
        if (start == end) return marks.getOrNull(start - 1) ?: RichMark()
        val chosen = marks.subList(start, end)
        return RichMark(chosen.all { it.bold }, chosen.all { it.strike }, chosen.map { it.color }.distinct().singleOrNull())
    }

    fun marked(start: Int, end: Int, change: (RichMark) -> RichMark): RichText =
        RichText(text, marks.mapIndexed { index, mark -> if (index in start until end) change(mark) else mark }, blocks)

    /** Gives the lines touched by the selection the [block], or takes it away when all have it. */
    fun toggled(start: Int, end: Int, block: RichBlock): RichText {
        val target = if (blockOf(start, end) == block) RichBlock.Text else block
        val touched = lineAt(start)..lineAt(end)
        return RichText(text, marks, blocks.mapIndexed { index, old -> if (index in touched) target else old })
    }

    /**
     * Takes over what was typed: [new] is the text after it and [cursor] its cursor. [mark] is the format of the new
     * characters; without it they continue the format before them on the same line. Returns the text with its cursor.
     */
    fun edited(new: String, cursor: Int, mark: RichMark? = null, limit: Int = Int.MAX_VALUE): Pair<RichText, Int> {
        val shorter = minOf(text.length, new.length)
        var tail = 0
        while (tail < minOf(shorter, new.length - cursor) && text[text.length - 1 - tail] == new[new.length - 1 - tail]) tail++
        var head = 0
        while (head < shorter - tail && text[head] == new[head]) head++
        val removed = text.length - tail
        val added = new.substring(head, new.length - tail).limited((limit - head - tail).coerceAtLeast(0))
        val first = lineAt(head)
        val last = lineAt(removed)
        val block = blocks[first]
        val emptyLine = lines[first].let { it.start == it.end }
        if (added == "\n" && removed == head && emptyLine && (block == RichBlock.List || block == RichBlock.Quote)) {
            return toggled(head, head, block) to head
        }
        val typed = mark ?: marks.getOrNull(if (removed > head) head else head - 1)?.takeIf { removed > head || text[head - 1] != '\n' } ?: RichMark()
        val breaks = added.count { it == '\n' }
        val atStart = head == lines[first].start
        val opening = when {
            last > first && emptyLine && breaks == 0 -> blocks[last]
            breaks > 0 && atStart && block == RichBlock.Heading -> RichBlock.Text
            else -> block
        }
        val following = List(breaks) { index ->
            when {
                block != RichBlock.Heading -> block
                atStart && index == breaks - 1 -> block
                else -> RichBlock.Text
            }
        }
        val result = RichText(
            text.substring(0, head) + added + text.substring(removed),
            marks.subList(0, head) + List(added.length) { typed } + marks.subList(removed, marks.size),
            blocks.subList(0, first) + opening + following + blocks.subList(last + 1, blocks.size),
        )
        return result to if (result.text == new) cursor else head + added.length
    }

    /** The format as text: parts of a letter with a start and a length, separated by spaces. */
    val style: String by lazy {
        val parts = mutableListOf<String>()
        fun part(code: Char, start: Int, end: Int) {
            if (end > start) parts += "$code$start,${end - start}"
        }
        var index = 0
        while (index < lines.size) {
            val block = lines[index].block
            val start = lines[index].start
            while (index + 1 < lines.size && lines[index + 1].block == block) index++
            if (block != RichBlock.Text) part(block.code, start, lines[index].end)
            index++
        }
        val plain = BooleanArray(text.length)
        lines.filter { it.block == RichBlock.Code }.forEach { line -> for (at in line.start until line.end) plain[at] = true }
        fun ranges(code: Char, has: (RichMark) -> Boolean) {
            var start = -1
            for (at in 0..text.length) {
                val on = at < text.length && !plain[at] && has(marks[at])
                if (on && start < 0) start = at
                if (!on && start >= 0) {
                    part(code, start, at)
                    start = -1
                }
            }
        }
        ranges('b') { it.bold }
        ranges('s') { it.strike }
        RichColor.entries.forEach { color -> ranges(color.code) { it.color == color } }
        parts.joinToString(" ")
    }

    override fun equals(other: Any?): Boolean = other is RichText && text == other.text && marks == other.marks && blocks == other.blocks

    override fun hashCode(): Int = text.hashCode()

    companion object {
        val Empty = RichText("", emptyList(), listOf(RichBlock.Text))
        private val Part = Regex("([a-z])(\\d{1,5}),(\\d{1,5})")

        /** Reads a text with its format; parts that are not known or do not fit are left out. */
        fun of(text: String, style: String = ""): RichText {
            val marks = MutableList(text.length) { RichMark() }
            val starts = listOf(0) + text.indices.filter { text[it] == '\n' }.map { it + 1 }
            val blocks = MutableList(starts.size) { RichBlock.Text }
            style.split(' ').mapNotNull(Part::matchEntire).forEach { match ->
                val code = match.groupValues[1][0]
                val start = match.groupValues[2].toInt()
                val end = minOf(text.length, start + match.groupValues[3].toInt())
                val block = RichBlock.entries.firstOrNull { it.code == code }
                val color = RichColor.entries.firstOrNull { it.code == code }
                if (block != null) {
                    starts.forEachIndexed { index, at -> if (at in start until end) blocks[index] = block }
                } else {
                    for (at in start until end) {
                        marks[at] = when {
                            code == 'b' -> marks[at].copy(bold = true)
                            code == 's' -> marks[at].copy(strike = true)
                            color != null -> marks[at].copy(color = color)
                            else -> marks[at]
                        }
                    }
                }
            }
            return RichText(text, marks, blocks)
        }
    }
}
