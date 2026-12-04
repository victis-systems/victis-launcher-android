package systems.victis.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import systems.victis.launcher.core.RestEstimator.ScreenEvent

/**
 * Emulator test hook (debug builds only).
 *
 *   adb shell am broadcast -a systems.victis.launcher.debug.STEPS -n systems.victis.launcher/.DebugReceiver --el count 1200 [--el time <ms>] [--el boot <ms>]
 *   adb shell am broadcast -a systems.victis.launcher.debug.SCREEN -n systems.victis.launcher/.DebugReceiver --ez on false [--el time <ms>] [--el steps <n>]
 *   adb shell am broadcast -a systems.victis.launcher.debug.CLEAR -n systems.victis.launcher/.DebugReceiver
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val time = intent.getLongExtra("time", now)
        when (intent.action) {
            "systems.victis.launcher.debug.STEPS" -> {
                context.getSharedPreferences(Store.FILE, Context.MODE_PRIVATE).edit()
                    .putBoolean(StepReader.DEBUG_FAKE_SENSOR, true).commit()
                StepReader.record(context, intent.getLongExtra("count", 0), time, intent.getLongExtra("boot", StepReader.bootTimeMs()))
            }
            "systems.victis.launcher.debug.SCREEN" ->
                Store(context).addScreenEvent(ScreenEvent(time, intent.getBooleanExtra("on", true), intent.getLongExtra("steps", -1)))
            "systems.victis.launcher.debug.CLEAR" ->
                context.getSharedPreferences(Store.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        }
        Home.refresh()
        resultData = "ok"
    }
}
