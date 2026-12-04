package systems.victis.launcher.core

/**
 * Works out the last long rest from when the screen was off.
 *
 * This measures "phone put down", not sleep itself, so the app calls it rest
 * and lets the person fix the times. It doesn't assume rest happens at night,
 * because people on night shifts sleep in the day.
 *
 * A screen that comes on for a moment (checking the time) doesn't end a rest;
 * it counts as a brief wake. A long screen-off stretch where the step counter
 * shows walking (phone in a pocket at work) isn't a rest.
 */
object RestEstimator {

    /** One screen change. [steps] is the step counter at that moment, or -1 if unknown. */
    data class ScreenEvent(val timeMs: Long, val on: Boolean, val steps: Long = -1)

    data class Rest(
        val startMs: Long,
        val endMs: Long,
        val briefWakes: Int,
        /** Steps counted during the rest, or -1 if the counter wasn't read at both ends. */
        val stepsDuring: Long,
    ) {
        val minutes: Long get() = (endMs - startMs) / 60_000
    }

    const val MIN_REST_MS = 3 * 3_600_000L
    const val BRIEF_WAKE_MS = 3 * 60_000L
    /** More steps an hour than this during a "rest" means the phone was being carried. */
    const val CARRIED_STEPS_PER_HOUR = 150
    const val LOOK_BACK_MS = 24 * 3_600_000L

    private data class Off(val start: Long, val end: Long, val stepsStart: Long, val stepsEnd: Long)

    /**
     * Finds the longest rest of at least three hours that ended in the 24 hours before [nowMs].
     * [events] may be in any order and may repeat; the screen is taken to be on at [nowMs].
     */
    fun lastRest(events: List<ScreenEvent>, nowMs: Long): Rest? {
        val sorted = events.filter { it.timeMs <= nowMs }.sortedBy { it.timeMs }
        // Off stretches: each "off" until the next "on".
        val offs = mutableListOf<Off>()
        var offAt: ScreenEvent? = null
        for (e in sorted) {
            if (!e.on) {
                if (offAt == null) offAt = e
            } else if (offAt != null) {
                offs += Off(offAt.timeMs, e.timeMs, offAt.steps, e.steps)
                offAt = null
            }
        }
        if (offs.isEmpty()) return null

        // Join stretches split by a brief wake.
        data class Block(val start: Long, var end: Long, var wakes: Int, val stepsStart: Long, var stepsEnd: Long, var stepsKnown: Boolean)
        val blocks = mutableListOf<Block>()
        for (o in offs) {
            val last = blocks.lastOrNull()
            if (last != null && o.start - last.end <= BRIEF_WAKE_MS) {
                last.end = o.end
                last.wakes += 1
                last.stepsKnown = last.stepsKnown && o.stepsStart >= 0 && o.stepsEnd >= 0 && o.stepsStart >= last.stepsEnd
                last.stepsEnd = o.stepsEnd
            } else {
                blocks += Block(o.start, o.end, 0, o.stepsStart, o.stepsEnd, o.stepsStart >= 0 && o.stepsEnd >= 0)
            }
        }

        val candidates = blocks.filter { b ->
            b.end - b.start >= MIN_REST_MS && b.end >= nowMs - LOOK_BACK_MS
        }.mapNotNull { b ->
            val steps = if (b.stepsKnown && b.stepsEnd >= b.stepsStart) b.stepsEnd - b.stepsStart else -1L
            val hours = (b.end - b.start) / 3_600_000.0
            if (steps >= 0 && steps / hours > CARRIED_STEPS_PER_HOUR) null
            else Rest(b.start, b.end, b.wakes, steps)
        }
        return candidates.maxByOrNull { it.endMs - it.startMs }
    }
}
