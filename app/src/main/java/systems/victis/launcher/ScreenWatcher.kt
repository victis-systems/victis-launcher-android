package systems.victis.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import systems.victis.launcher.core.RestEstimator.ScreenEvent

/**
 * Notes each time the screen goes off or on, with the step count at that
 * moment. The rest estimate is built from this. A home screen app stays
 * running, so this keeps working without a notification or a service.
 * The screen going off and the charger going in or out also feed bed mode on its own.
 */
class ScreenWatcher : BroadcastReceiver() {

    companion object {
        fun register(context: Context) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            // System broadcasts: no other app can send these, so the receiver isn't exported.
            val app = context.applicationContext
            if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(ScreenWatcher(), filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(ScreenWatcher(), filter)
        }

        fun note(context: Context, on: Boolean, timeMs: Long = System.currentTimeMillis()) {
            val store = Store(context)
            store.addScreenEvent(ScreenEvent(timeMs, on, -1))
            StepReader.readOnce(context) { count ->
                if (count >= 0) store.setLastScreenSteps(timeMs, count)
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SCREEN_ON -> note(context, true)
            Intent.ACTION_SCREEN_OFF -> { note(context, false); AutoBedCheck.arm(context) }
            Intent.ACTION_POWER_CONNECTED -> AutoBedCheck.arm(context)
            Intent.ACTION_POWER_DISCONNECTED -> AutoBedCheck.unplugged(context)
            // Catch the steps since the last reading before the counter resets on restart.
            Intent.ACTION_SHUTDOWN -> StepReader.readOnce(context)
        }
    }
}
