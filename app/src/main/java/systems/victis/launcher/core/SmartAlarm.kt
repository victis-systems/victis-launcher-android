package systems.victis.launcher.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * The smart alarm wakes you when you're moving, which is when sleep is light, instead of from
 * stillness. It only looks in the last minutes before your wake time, and always wakes you at
 * the wake time itself.
 */
object SmartAlarm {
    /** Movement counts in the current and last minute that mean you're stirring. */
    const val WAKE_MOVES = 3
    const val MAX_WINDOW_MIN = 60

    /** The next time the clock shows [hour]:[minute] after [fromMs]. */
    fun nextWake(fromMs: Long, hour: Int, minute: Int, zone: ZoneId): Long {
        val from = Instant.ofEpochMilli(fromMs).atZone(zone)
        var at = from.with(LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
        if (!at.isAfter(from)) at = at.plusDays(1)
        return at.toInstant().toEpochMilli()
    }

    fun windowStart(wakeMs: Long, windowMin: Int): Long = wakeMs - windowMin.coerceIn(0, MAX_WINDOW_MIN) * 60_000L

    /**
     * True when it's time to wake: at [wakeMs], or earlier inside the window once there's
     * movement. [counts] are the night's movement counts per minute from [startMs].
     */
    fun shouldWake(nowMs: Long, wakeMs: Long, windowMin: Int, startMs: Long, counts: List<Int>): Boolean {
        if (nowMs >= wakeMs) return true
        val from = windowStart(wakeMs, windowMin)
        if (nowMs < from) return false
        val now = ((nowMs - startMs) / 60_000L).toInt()
        val first = ((from - startMs) / 60_000L).toInt().coerceAtLeast(0)
        var moves = 0
        for (m in maxOf(first, now - 1)..now) moves += counts.getOrElse(m) { 0 }
        return moves >= WAKE_MOVES
    }
}
