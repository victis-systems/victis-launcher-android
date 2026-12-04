package systems.victis.launcher

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import systems.victis.launcher.core.RestEstimator
import systems.victis.launcher.core.RestEstimator.ScreenEvent

/**
 * The rest shown on the home screen: the newest one the person set, or the
 * one worked out from the screen log. If the person gave Usage access, the
 * phone's own record of screen on and off fills gaps (after a restart, say).
 */
object Rest {

    data class Shown(val startMs: Long, val endMs: Long, val edited: Boolean, val briefWakes: Int) {
        val minutes: Long get() = (endMs - startMs) / 60_000
    }

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Screen events from the phone's own usage record, if allowed. No step counts in these. */
    private fun systemEvents(context: Context, fromMs: Long, toMs: Long): List<ScreenEvent> {
        if (!hasUsageAccess(context)) return emptyList()
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val out = mutableListOf<ScreenEvent>()
        val events = try { usm.queryEvents(fromMs, toMs) } catch (_: SecurityException) { return emptyList() }
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> out += ScreenEvent(e.timeStamp, true)
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> out += ScreenEvent(e.timeStamp, false)
            }
        }
        return out
    }

    /** Own log first; a system event close to one of ours (same kind, within 10 s) is dropped. */
    fun events(context: Context, nowMs: Long): List<ScreenEvent> {
        val own = Store(context).screenLog()
        val sys = systemEvents(context, nowMs - Store.KEEP_SCREEN_MS, nowMs)
        val extra = sys.filter { s -> own.none { o -> o.on == s.on && kotlin.math.abs(o.timeMs - s.timeMs) < 10_000 } }
        return (own + extra).sortedBy { it.timeMs }
    }

    /** Works out the last rest, saves it if it's new, and returns what to show. */
    fun latest(context: Context, nowMs: Long = System.currentTimeMillis()): Shown? {
        val store = Store(context)
        RestEstimator.lastRest(events(context, nowMs), nowMs)?.let { store.saveRest(it.startMs, it.endMs, edited = false) }
        val newest = store.rests().filter { it.endMs >= nowMs - RestEstimator.LOOK_BACK_MS }.maxByOrNull { it.endMs }
            ?: return null
        val wakes = if (newest.edited) 0
            else RestEstimator.lastRest(events(context, nowMs), nowMs)?.takeIf { it.startMs == newest.startMs }?.briefWakes ?: 0
        return Shown(newest.startMs, newest.endMs, newest.edited, wakes)
    }
}
