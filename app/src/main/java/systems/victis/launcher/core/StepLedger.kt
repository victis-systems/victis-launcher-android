package systems.victis.launcher.core

import java.time.ZoneId

/**
 * Turns readings of the phone's hardware step counter into steps per day.
 *
 * The hardware counter only goes up, and starts again from 0 when the phone
 * restarts. We remember the last reading and add the difference each time we
 * read it again. Readings can be minutes or hours apart; when a gap crosses
 * midnight the steps are shared between the days by time, which is the best
 * guess without a reading at midnight itself.
 *
 * Pure Kotlin, no Android, so it can be tested on a computer.
 */
class StepLedger(
    var lastCounter: Long = -1,
    var lastTimeMs: Long = 0,
    var lastBootMs: Long = 0,
    /** Day key -> steps. */
    val days: MutableMap<String, Long> = mutableMapOf(),
    /** Day key -> minutes spent walking briskly (only from close readings). */
    val activeMinutes: MutableMap<String, Int> = mutableMapOf(),
    /** Time of the last reading that showed real walking. */
    var lastMovedMs: Long = 0,
) {
    companion object {
        /** A jump bigger than this between two readings is treated as a sensor fault. */
        const val MAX_STEPS_PER_HOUR = 20_000L
        /** A restart is noticed when boot time moves by more than this. */
        const val BOOT_SLACK_MS = 120_000L
        /** Steps per minute that count as active walking. */
        const val ACTIVE_STEPS_PER_MIN = 60
        /** Readings further apart than this are too coarse to judge active minutes. */
        const val ACTIVE_WINDOW_MS = 15 * 60_000L
        /** Steps in one reading that count as having moved. */
        const val MOVED_STEPS = 20L
        const val KEEP_DAYS = 400

        fun load(text: String?): StepLedger {
            val l = StepLedger()
            if (text.isNullOrBlank()) return l
            for (line in text.lineSequence()) {
                try {
                    when {
                        line.startsWith("last=") -> {
                            val p = line.removePrefix("last=").split(',')
                            // Parse all three before setting any, so a damaged line can't leave half a baseline.
                            val c = p[0].toLong(); val t = p[1].toLong(); val b = p[2].toLong()
                            l.lastCounter = c; l.lastTimeMs = t; l.lastBootMs = b
                        }
                        line.startsWith("moved=") -> l.lastMovedMs = line.removePrefix("moved=").toLong()
                        line.startsWith("d ") -> line.split(' ').let { l.days[it[1]] = it[2].toLong() }
                        line.startsWith("a ") -> line.split(' ').let { l.activeMinutes[it[1]] = it[2].toInt() }
                    }
                } catch (_: RuntimeException) {
                    // Skip a damaged line rather than lose the whole history.
                }
            }
            return l
        }
    }

    /**
     * Adds one reading. [counter] is the raw hardware count since boot,
     * [timeMs] the wall-clock time, [bootMs] the wall-clock time the phone
     * started (now minus time since boot). Returns the steps added.
     */
    fun add(counter: Long, timeMs: Long, bootMs: Long, zone: ZoneId): Long {
        if (counter < 0) return 0
        if (lastCounter < 0) {
            remember(counter, timeMs, bootMs)
            return 0
        }
        if (timeMs < lastTimeMs) {
            // The clock went backwards (time zone or manual change). Start fresh from here.
            remember(counter, timeMs, bootMs)
            return 0
        }
        val rebooted = kotlin.math.abs(bootMs - lastBootMs) > BOOT_SLACK_MS || counter < lastCounter
        val delta = if (rebooted) counter else counter - lastCounter
        val hours = ((timeMs - lastTimeMs).coerceAtLeast(60_000L)) / 3_600_000.0
        if (delta > MAX_STEPS_PER_HOUR * kotlin.math.max(1.0, hours)) {
            remember(counter, timeMs, bootMs)
            return 0
        }
        // After a restart we don't know when the steps since boot happened, so spread them from boot.
        val from = if (rebooted) kotlin.math.max(bootMs, lastTimeMs) else lastTimeMs
        spread(delta, from, timeMs, zone)
        if (!rebooted && timeMs - lastTimeMs in 1..ACTIVE_WINDOW_MS) {
            val minutes = (timeMs - lastTimeMs) / 60_000.0
            if (minutes > 0 && delta / minutes >= ACTIVE_STEPS_PER_MIN) {
                val key = Days.key(timeMs, zone)
                activeMinutes[key] = (activeMinutes[key] ?: 0) + kotlin.math.round(minutes).toInt()
            }
        }
        if (delta >= MOVED_STEPS) lastMovedMs = timeMs
        remember(counter, timeMs, bootMs)
        prune(timeMs, zone)
        return delta
    }

    fun steps(dayKey: String): Long = days[dayKey] ?: 0

    private fun remember(counter: Long, timeMs: Long, bootMs: Long) {
        lastCounter = counter
        lastTimeMs = timeMs
        lastBootMs = bootMs
    }

    private fun spread(delta: Long, fromMs: Long, toMs: Long, zone: ZoneId) {
        if (delta <= 0) return
        val startDay = Days.date(fromMs, zone)
        val endDay = Days.date(toMs, zone)
        if (startDay == endDay || toMs <= fromMs) {
            val key = endDay.toString()
            days[key] = (days[key] ?: 0) + delta
            return
        }
        val total = (toMs - fromMs).toDouble()
        var given = 0L
        var day = startDay
        while (!day.isAfter(endDay)) {
            val segStart = kotlin.math.max(fromMs, Days.startOfDay(day, zone))
            val segEnd = kotlin.math.min(toMs, Days.startOfDay(day.plusDays(1), zone))
            val share = if (day == endDay) delta - given
            else kotlin.math.round(delta * ((segEnd - segStart) / total)).toLong()
            if (share > 0) days[day.toString()] = (days[day.toString()] ?: 0) + share
            given += share
            day = day.plusDays(1)
        }
    }

    private fun prune(nowMs: Long, zone: ZoneId) {
        val oldest = Days.date(nowMs, zone).minusDays(KEEP_DAYS.toLong()).toString()
        days.keys.removeAll { it < oldest }
        activeMinutes.keys.removeAll { it < oldest }
    }

    // ---- Saving: plain text, one value per line, so a backup file is readable. ----

    fun save(): String = buildString {
        append("v1\n")
        append("last=").append(lastCounter).append(',').append(lastTimeMs).append(',').append(lastBootMs).append('\n')
        append("moved=").append(lastMovedMs).append('\n')
        for ((k, v) in days.toSortedMap()) append("d ").append(k).append(' ').append(v).append('\n')
        for ((k, v) in activeMinutes.toSortedMap()) append("a ").append(k).append(' ').append(v).append('\n')
    }
}
