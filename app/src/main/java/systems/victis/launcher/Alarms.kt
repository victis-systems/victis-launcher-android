package systems.victis.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** The phone's alarm clock service: the smart alarm's wake time and window, and the bed mode check. */
object Alarms {
    const val ACTION_RING = "systems.victis.launcher.RING"
    const val ACTION_WINDOW = "systems.victis.launcher.WINDOW"
    const val ACTION_AUTO_BED = "systems.victis.launcher.AUTO_BED"
    const val ACTION_STOP = "systems.victis.launcher.ALARM_STOP"
    const val ACTION_SNOOZE = "systems.victis.launcher.ALARM_SNOOZE"

    fun intent(context: Context, action: String, request: Int): PendingIntent =
        PendingIntent.getBroadcast(context, request, Intent(context, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun manager(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun canExact(am: AlarmManager): Boolean = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

    /** The wake time: an alarm clock alarm, which the phone keeps to the minute and shows in the status bar. */
    fun setWake(context: Context, atMs: Long) {
        val am = manager(context) ?: return
        val pi = intent(context, ACTION_RING, 1)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, Notes.openToday(context)), pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        }
    }

    fun setWindow(context: Context, atMs: Long) = exact(context, atMs, intent(context, ACTION_WINDOW, 2))

    fun setAutoCheck(context: Context, atMs: Long) = exact(context, atMs, intent(context, ACTION_AUTO_BED, 3))

    fun cancelNight(context: Context) {
        val am = manager(context) ?: return
        am.cancel(intent(context, ACTION_RING, 1))
        am.cancel(intent(context, ACTION_WINDOW, 2))
    }

    fun cancelAutoCheck(context: Context) {
        manager(context)?.cancel(intent(context, ACTION_AUTO_BED, 3))
    }

    private fun exact(context: Context, atMs: Long, pi: PendingIntent) {
        val am = manager(context) ?: return
        try {
            if (canExact(am)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        }
    }
}
