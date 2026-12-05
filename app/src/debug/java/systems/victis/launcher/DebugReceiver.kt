package systems.victis.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File
import java.time.LocalTime
import systems.victis.launcher.core.HeartRate
import systems.victis.launcher.core.RestEstimator.ScreenEvent

/**
 * Emulator test hook (debug builds only).
 *
 *   adb shell am broadcast -a systems.victis.launcher.debug.STEPS -n systems.victis.launcher/.DebugReceiver --el count 1200 [--el time <ms>] [--el boot <ms>]
 *   adb shell am broadcast -a systems.victis.launcher.debug.SCREEN -n systems.victis.launcher/.DebugReceiver --ez on false [--el time <ms>] [--el steps <n>]
 *   adb shell am broadcast -a systems.victis.launcher.debug.CLEAR -n systems.victis.launcher/.DebugReceiver
 *   adb shell am broadcast -a systems.victis.launcher.debug.REMIND -n systems.victis.launcher/.DebugReceiver
 *       (last walk an hour ago, reminder hours around now, then the all-day counter checks at once)
 *   adb shell am broadcast -a systems.victis.launcher.debug.BACKUP -n systems.victis.launcher/.DebugReceiver
 *       (saves a backup, wipes everything, loads it back, and answers "ok" if nothing changed)
 *   ... debug.FLOORS --ef hpa 1013.2 [--el time <ms>]   one barometer reading, for an emulator with no barometer
 *   ... debug.ALARM --el at <ms> --ei window <min>      tonight's smart alarm, then bed mode reschedules
 *                                                        (--ez on false turns the smart alarm off)
 *   ... debug.AUTOBED --ei delay <s>                     auto bed on, hours around now, checks <s> seconds apart
 *   ... debug.AUTOBED_HOURS_OUT                          auto bed hours moved away from now
 *   ... debug.HEART_START                                a workout with no strap; readings come from HEART
 *   ... debug.HEART --es hex "00 78" [--el time <ms>]    one Heart Rate Measurement value, as a strap sends it
 *   ... debug.HEART_STOP                                 ends the workout and saves it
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
            "systems.victis.launcher.debug.REMIND" -> {
                val store = Store(context)
                val ledger = store.ledger()
                ledger.lastMovedMs = now - StepService.STILL_MS - 60_000
                store.saveLedger(ledger)
                store.lastReminderMs = 0
                val hour = LocalTime.now().hour
                store.remindFromHour = hour
                store.remindToHour = (hour + 1) % 24
                context.startForegroundService(Intent(context, StepService::class.java).setAction(StepService.ACTION_CHECK_NOW))
            }
            "systems.victis.launcher.debug.BACKUP" -> { resultData = backupRoundTrip(context); return }
            "systems.victis.launcher.debug.FLOORS" -> Floors.reading(context, time, intent.getFloatExtra("hpa", 1013.25f))
            "systems.victis.launcher.debug.ALARM" -> {
                val store = Store(context)
                store.smartAlarm = intent.getBooleanExtra("on", true)
                store.alarmWindowMin = intent.getIntExtra("window", 30)
                store.alarmAtMs = intent.getLongExtra("at", now + 30 * 60_000L)
                store.snoozeUntilMs = 0
                store.wokeAtMs = 0
                store.wokeEarlyMin = 0
                if (BedService.running) context.startService(Intent(context, BedService::class.java).setAction(BedService.ACTION_RESCHEDULE))
            }
            "systems.victis.launcher.debug.AUTOBED" -> {
                val store = Store(context)
                val hour = LocalTime.now().hour
                store.autoFromHour = (hour + 23) % 24
                store.autoToHour = (hour + 2) % 24
                store.prefs.edit().putInt("debug_auto_delay", intent.getIntExtra("delay", 8)).commit()
                store.autoBed = true
                AutoBedCheck.arm(context)
            }
            "systems.victis.launcher.debug.AUTOBED_HOURS_OUT" -> {
                val store = Store(context)
                val hour = LocalTime.now().hour
                store.autoFromHour = (hour + 3) % 24
                store.autoToHour = (hour + 5) % 24
            }
            "systems.victis.launcher.debug.HEART_START" -> HeartService.startFake(context)
            "systems.victis.launcher.debug.HEART" -> HeartService.measurement(HeartRate.hex(intent.getStringExtra("hex") ?: ""), time)
            "systems.victis.launcher.debug.HEART_STOP" -> HeartService.stop(context)
        }
        Home.refresh()
        resultData = "ok"
    }

    private fun backupRoundTrip(context: Context): String {
        val store = Store(context)
        val before = HashMap<String, Any?>(store.prefs.all)
        if (before.isEmpty()) return "nothing to back up"
        val file = File(context.cacheDir, "backup-test.txt")
        file.outputStream().use { Backup.write(store, it) }
        // A file that isn't a backup must be refused and change nothing.
        if (Backup.read(store, "not a backup\n".byteInputStream())) return "accepted a file that is not a backup"
        if (HashMap(store.prefs.all) != before) return "a refused file changed the data"
        store.prefs.edit().clear().commit()
        if (store.prefs.all.isNotEmpty()) return "wipe failed"
        if (!file.inputStream().use { Backup.read(store, it) }) return "refused its own backup"
        val after = HashMap(store.prefs.all)
        file.delete()
        // Loading a backup forgets the last step counter reading on purpose (it belongs to the phone the
        // backup came from); everything else must come back exactly.
        (before[Store.LEDGER] as? String)?.let { before[Store.LEDGER] = Backup.withoutBaseline(it) }
        if (after != before) {
            val diff = (before.keys + after.keys).filter { before[it] != after[it] }
            return "changed after loading: " + diff.joinToString(",")
        }
        Home.refresh()
        return "ok ${before.size} settings"
    }
}
