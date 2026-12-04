package systems.victis.launcher

import android.content.Context
import android.content.SharedPreferences
import systems.victis.launcher.core.RestEstimator.ScreenEvent
import systems.victis.launcher.core.StepLedger

/**
 * Everything the launcher keeps, in one private file on the phone.
 * Nothing here ever leaves the phone unless the person saves a backup file.
 */
class Store(context: Context) {
    val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    companion object {
        const val FILE = "victis"
        private const val LEDGER = "steps.ledger"
        private const val SCREEN_LOG = "screen.log"
        private const val RESTS = "rests"
        private const val NIGHTS = "nights"
        private const val FAVORITES = "favorites"
        const val KEEP_SCREEN_MS = 3L * 24 * 3_600_000
        const val KEEP_NIGHTS = 30
        const val KEEP_RESTS = 60
    }

    // ---- Settings ----
    var stepGoal: Int
        get() = prefs.getInt("goal", 7000)
        set(v) = prefs.edit().putInt("goal", v.coerceIn(500, 100_000)).apply()
    /** Step length in centimetres, for the distance estimate. */
    var strideCm: Int
        get() = prefs.getInt("stride", 75)
        set(v) = prefs.edit().putInt("stride", v.coerceIn(30, 150)).apply()
    var countAllDay: Boolean
        get() = prefs.getBoolean("all_day", false)
        set(v) = prefs.edit().putBoolean("all_day", v).apply()
    var moveReminders: Boolean
        get() = prefs.getBoolean("move_reminders", false)
        set(v) = prefs.edit().putBoolean("move_reminders", v).apply()
    /** Hours of the day (0-23) when move reminders may come. */
    var remindFromHour: Int
        get() = prefs.getInt("remind_from", 9)
        set(v) = prefs.edit().putInt("remind_from", v.coerceIn(0, 23)).apply()
    var remindToHour: Int
        get() = prefs.getInt("remind_to", 20)
        set(v) = prefs.edit().putInt("remind_to", v.coerceIn(0, 23)).apply()
    var lastReminderMs: Long
        get() = prefs.getLong("last_reminder", 0)
        set(v) = prefs.edit().putLong("last_reminder", v).apply()
    var bedStartMs: Long
        get() = prefs.getLong("bed_start", 0)
        set(v) = prefs.edit().putLong("bed_start", v).apply()
    var askedSteps: Boolean
        get() = prefs.getBoolean("asked_steps", false)
        set(v) = prefs.edit().putBoolean("asked_steps", v).apply()

    // ---- Steps ----
    fun ledger(): StepLedger = StepLedger.load(prefs.getString(LEDGER, null))
    fun saveLedger(l: StepLedger) = prefs.edit().putString(LEDGER, l.save()).apply()

    // ---- Screen on/off log (for the rest estimate) ----
    fun screenLog(): List<ScreenEvent> =
        (prefs.getString(SCREEN_LOG, "") ?: "").lineSequence().mapNotNull { line ->
            val p = line.split(' ')
            if (p.size < 3) null else try {
                ScreenEvent(p[0].toLong(), p[1] == "1", p[2].toLong())
            } catch (_: NumberFormatException) { null }
        }.toList()

    fun addScreenEvent(e: ScreenEvent) {
        val keep = screenLog().filter { it.timeMs >= e.timeMs - KEEP_SCREEN_MS }.toMutableList()
        // A second event of the same kind in a row adds nothing (keeps the first "off").
        if (keep.lastOrNull()?.on == e.on) {
            if (e.on || keep.last().steps >= 0) return
            keep[keep.size - 1] = keep.last().copy(steps = e.steps)
        } else keep += e
        prefs.edit().putString(SCREEN_LOG, keep.joinToString("\n") { "${it.timeMs} ${if (it.on) 1 else 0} ${it.steps}" }).apply()
    }

    /** Fills in the step count for the newest screen event, once the counter has answered. */
    fun setLastScreenSteps(timeMs: Long, steps: Long) {
        val log = screenLog().toMutableList()
        val i = log.indexOfLast { it.timeMs == timeMs }
        if (i < 0) return
        log[i] = log[i].copy(steps = steps)
        prefs.edit().putString(SCREEN_LOG, log.joinToString("\n") { "${it.timeMs} ${if (it.on) 1 else 0} ${it.steps}" }).apply()
    }

    // ---- Rests: "start end edited" per line, newest last. edited=1 when the person set the times. ----
    data class SavedRest(val startMs: Long, val endMs: Long, val edited: Boolean)

    fun rests(): List<SavedRest> =
        (prefs.getString(RESTS, "") ?: "").lineSequence().mapNotNull { line ->
            val p = line.split(' ')
            if (p.size < 2) null else try {
                SavedRest(p[0].toLong(), p[1].toLong(), p.getOrNull(2) == "1")
            } catch (_: NumberFormatException) { null }
        }.toList()

    /**
     * Saves a rest. One the person set replaces anything it overlaps. One the
     * app worked out never replaces one the person set.
     */
    fun saveRest(startMs: Long, endMs: Long, edited: Boolean) {
        if (endMs <= startMs) return
        val all = rests()
        val overlapping = all.filter { it.startMs < endMs && it.endMs > startMs }
        if (!edited && overlapping.any { it.edited }) return
        val list = (all - overlapping.toSet()).toMutableList()
        list += SavedRest(startMs, endMs, edited)
        list.sortBy { it.startMs }
        prefs.edit().putString(RESTS, list.takeLast(KEEP_RESTS).joinToString("\n") {
            "${it.startMs} ${it.endMs} ${if (it.edited) 1 else 0}"
        }).apply()
    }

    // ---- Bed mode nights: "start minutes" per line, newest last ----
    fun nights(): List<Pair<Long, String>> =
        (prefs.getString(NIGHTS, "") ?: "").lineSequence().mapNotNull { line ->
            val p = line.split(' ')
            if (p.size < 2) null else try { p[0].toLong() to p[1] } catch (_: NumberFormatException) { null }
        }.toList()

    fun saveNight(startMs: Long, minutes: String) {
        if (minutes.isEmpty()) return
        val list = nights().filter { it.first != startMs } + (startMs to minutes)
        prefs.edit().putString(NIGHTS, list.takeLast(KEEP_NIGHTS).joinToString("\n") { "${it.first} ${it.second}" }).apply()
    }

    // ---- Home screen apps, in order: "package/activity/user" per line ----
    fun favorites(): List<String> =
        (prefs.getString(FAVORITES, "") ?: "").lines().filter { it.isNotBlank() }

    fun setFavorites(list: List<String>) =
        prefs.edit().putString(FAVORITES, list.distinct().joinToString("\n")).apply()
}
