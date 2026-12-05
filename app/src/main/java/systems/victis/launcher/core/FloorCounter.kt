package systems.victis.launcher.core

import kotlin.math.pow

/**
 * Counts floors climbed from the phone's barometer.
 *
 * Air pressure drops as you go up, about 0.12 hPa a metre near sea level. A floor is about 3 metres.
 * Weather changes pressure too, but slowly (a few hPa over hours), and a lift changes it fast. So a
 * rise only counts when it happens at walking-up-stairs speed: each floor takes at least
 * [MIN_MS_PER_FLOOR] (faster is a lift) and the whole climb fits in [WINDOW_MS] (slower is weather).
 * Going down is never counted.
 */
class FloorCounter {

    companion object {
        const val FLOOR_M = 3.0f
        /** A floor climbed faster than this is a lift, not stairs. */
        const val MIN_MS_PER_FLOOR = 4_000L
        /** A rise spread over longer than this is the weather changing. */
        const val WINDOW_MS = 120_000L
        /** How much each reading moves the smoothed height (0..1). */
        const val SMOOTH = 0.5f
        /** A gap this long (the sensor was off) starts afresh. */
        const val GAP_MS = 30_000L
        /** Readings outside this range are a broken sensor, not air. */
        const val MIN_HPA = 300f
        const val MAX_HPA = 1_100f

        /** Height in metres for a pressure in hPa, against standard sea-level pressure. */
        fun altitude(hPa: Float): Float = (44_330.0 * (1.0 - (hPa / 1013.25).pow(1.0 / 5.255))).toFloat()
    }

    private var smooth = Float.NaN
    private var lastMs = Long.MIN_VALUE
    /** Smoothed heights in the last [WINDOW_MS], oldest first. */
    private val times = ArrayDeque<Long>()
    private val heights = ArrayDeque<Float>()

    /** Adds one barometer reading. Returns the floors this reading completed (usually 0). */
    fun add(timeMs: Long, hPa: Float): Int {
        if (hPa.isNaN() || hPa < MIN_HPA || hPa > MAX_HPA) return 0
        if (lastMs != Long.MIN_VALUE && timeMs < lastMs) return 0 // out of order
        val alt = altitude(hPa)
        if (smooth.isNaN() || timeMs - lastMs > GAP_MS) {
            smooth = alt
            times.clear(); heights.clear()
        } else {
            smooth += SMOOTH * (alt - smooth)
        }
        lastMs = timeMs
        times.addLast(timeMs); heights.addLast(smooth)
        while (times.isNotEmpty() && timeMs - times.first() > WINDOW_MS) { times.removeFirst(); heights.removeFirst() }

        // The lowest point in the window is where this climb started.
        var low = 0
        for (i in heights.indices) if (heights[i] < heights[low]) low = i
        val rise = smooth - heights[low]
        if (rise < FLOOR_M) return 0
        val floors = (rise / FLOOR_M).toInt()
        val took = timeMs - times[low]
        // The last floor alone must be at stairs speed too, or a lift ride straight after a
        // half-climbed flight would be counted from where the stairs began.
        var last = low
        for (i in heights.indices) if (heights[i] <= smooth - FLOOR_M) last = i
        val tookLast = timeMs - times[last]
        // Start the next floor from here, counted or not.
        times.clear(); heights.clear()
        times.addLast(timeMs); heights.addLast(smooth)
        return if (took >= MIN_MS_PER_FLOOR * floors && tookLast >= MIN_MS_PER_FLOOR) floors else 0
    }
}
