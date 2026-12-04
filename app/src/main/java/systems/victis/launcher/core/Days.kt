package systems.victis.launcher.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Day keys like "2026-12-04" in the phone's own time zone. */
object Days {
    fun key(timeMs: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(timeMs).atZone(zone).toLocalDate().toString()

    fun startOfDay(day: LocalDate, zone: ZoneId): Long =
        day.atStartOfDay(zone).toInstant().toEpochMilli()

    fun date(timeMs: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(timeMs).atZone(zone).toLocalDate()

    /** The last [n] day keys, oldest first, ending today. */
    fun lastDays(nowMs: Long, zone: ZoneId, n: Int): List<String> {
        val today = date(nowMs, zone)
        return (n - 1 downTo 0).map { today.minusDays(it.toLong()).toString() }
    }
}
