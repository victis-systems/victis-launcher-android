package systems.victis.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a restart: take a fresh step reading and turn all-day counting back on if it was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        StepReader.readOnce(context) { pending.finish() }
        val store = Store(context)
        if (store.countAllDay) StepService.start(context)
        val bed = store.bedStartMs
        if (bed > 0 && System.currentTimeMillis() - bed < 12 * 60 * 60_000L) {
            context.startForegroundService(Intent(context, BedService::class.java))
        } else if (bed > 0) store.bedStartMs = 0
    }
}
