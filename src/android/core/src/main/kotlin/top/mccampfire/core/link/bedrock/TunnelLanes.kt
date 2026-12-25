package top.mccampfire.core.link.bedrock

/**
 * Several ways through the tunnel that carry one game connection. A quick series of packets is spread over all of
 * them, a few packets each; single packets keep to one.
 */
internal class TunnelLanes<T : Any> {
    private val lanes = ArrayList<T>()
    private var current = 0
    private var used = 0
    private var last = 0L

    /** Adds a lane; false when it is known or there are enough. */
    @Synchronized
    fun add(lane: T): Boolean = lanes.size < Count && lane !in lanes && lanes.add(lane)

    @Synchronized
    fun all(): List<T> = lanes.toList()

    /** The lane for the next packet, or null while there is none. */
    @Synchronized
    fun next(now: Long = System.nanoTime()): T? {
        if (lanes.isEmpty()) return null
        if (now - last > SeriesGapNanos) used = 0
        last = now
        if (++used > Series) {
            used = 1
            current++
        }
        current %= lanes.size
        return lanes[current]
    }

    companion object {
        /** Number of lanes a player opens for one connection. */
        const val Count = 8

        /** Packets that follow each other on one lane before the next one is used. */
        const val Series = 5

        /** Packets further apart than this do not belong to one series. */
        private const val SeriesGapNanos = 5_000_000L
    }
}
