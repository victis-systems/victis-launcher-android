package systems.victis.launcher

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.time.LocalTime

/**
 * "Count steps all day": keeps the step counter switched on so steps are
 * caught minute by minute, which gives active minutes and move reminders.
 * The phone's sensor chip collects steps while the phone sleeps and hands
 * them over in batches, so this stays light on battery. Android requires a
 * small notification while it runs. Off by default.
 */
class StepService : Service(), SensorEventListener {

    companion object {
        /** Let the sensor chip hold steps this long before waking the phone. */
        private const val BATCH_US = 5 * 60 * 1_000_000
        private const val CHECK_EVERY_MS = 15 * 60_000L
        const val STILL_MS = 60 * 60_000L
        const val REMIND_GAP_MS = 2 * 60 * 60_000L

        fun start(context: Context) {
            if (!StepReader.hasPermission(context) || !StepReader.hasSensor(context)) return
            context.startForegroundService(Intent(context, StepService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StepService::class.java))
        }

        /** True when a move reminder is due at [nowMs]. Kept here so it can be tested. */
        fun reminderDue(nowMs: Long, lastMovedMs: Long, lastReminderMs: Long, hour: Int, fromHour: Int, toHour: Int): Boolean {
            val inHours = if (fromHour <= toHour) hour in fromHour until toHour else hour >= fromHour || hour < toHour
            return inHours && lastMovedMs > 0 && nowMs - lastMovedMs >= STILL_MS && nowMs - lastReminderMs >= REMIND_GAP_MS
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var sensorManager: SensorManager? = null
    private val check = object : Runnable {
        override fun run() {
            maybeRemind()
            handler.postDelayed(this, CHECK_EVERY_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notes.build(this, Notes.CH_COUNTING, getString(R.string.counting_title), getString(R.string.counting_text), true)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notes.ID_COUNTING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            else startForeground(Notes.ID_COUNTING, n)
        } catch (e: RuntimeException) {
            // Android refused (a missing permission, or started from the background). Stop quietly.
            stopSelf(); return START_NOT_STICKY
        }
        if (sensorManager == null) {
            val sm = getSystemService(SensorManager::class.java)
            val sensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (sm == null || sensor == null) { stopSelf(); return START_NOT_STICKY }
            sensorManager = sm
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US, handler)
            handler.postDelayed(check, CHECK_EVERY_MS)
        }
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent) {
        // event.timestamp is time since boot in nanoseconds; turn it into wall-clock time.
        val timeMs = StepReader.bootTimeMs() + event.timestamp / 1_000_000
        StepReader.record(this, event.values[0].toLong(), timeMs.coerceAtMost(System.currentTimeMillis()))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun maybeRemind() {
        val store = Store(this)
        if (!store.moveReminders) return
        val now = System.currentTimeMillis()
        val due = reminderDue(now, store.ledger().lastMovedMs, store.lastReminderMs, LocalTime.now().hour, store.remindFromHour, store.remindToHour)
        if (!due) return
        store.lastReminderMs = now
        Notes.post(this, Notes.ID_MOVE, Notes.build(this, Notes.CH_MOVE, getString(R.string.move_title), getString(R.string.move_text), false))
    }

    override fun onDestroy() {
        sensorManager?.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
