package systems.victis.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The alarms and the alarm notification's buttons land here. Not exported: only this app's own alarms reach it. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Alarms.ACTION_RING, Alarms.ACTION_WINDOW, Alarms.ACTION_SNOOZE -> BedService.send(context, intent.action!!)
            Alarms.ACTION_STOP -> BedService.stop(context)
            Alarms.ACTION_AUTO_BED -> {
                val pending = goAsync()
                AutoBedCheck.check(context) { pending.finish() }
            }
        }
    }
}
