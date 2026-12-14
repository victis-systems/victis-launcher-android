package systems.victis.launcher

import android.content.Context
import android.text.format.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Times in the phone's own 12- or 24-hour style. */
object Fmt {
    fun time(context: Context, ms: Long): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }

    /** "Tue 6:30 AM": a day and a time, for the next alarm. */
    fun dayAndTime(context: Context, ms: Long): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "EEE HH:mm" else "EEE h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }

    fun dayShort(dayKey: String): String =
        java.time.LocalDate.parse(dayKey).dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault())

    fun dayLong(ms: Long): String =
        DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
}
