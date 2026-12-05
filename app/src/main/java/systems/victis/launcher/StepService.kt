package systems.victis.launcher

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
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
 * On a phone with a barometer it also counts floors climbed.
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
        /** Debug builds only: run the move-reminder check now (the emulator test uses this). */
        const val ACTION_CHECK_NOW = "systems.victis.launcher.CHECK_NOW"

        /** One barometer reading a second; the sensor chip holds them like steps. */
        private const val PRESSURE_US = 1_000_000

        /** Steps (with the permission), or floors (any phone with a barometer). */
        fun canRun(context: Context): Boolean =
            (StepReader.hasPermission(context) && StepReader.hasSensor(context)) || Floors.hasBarometer(context)

        fun start(context: Context) {
            if (!canRun(context)) return
            // Android 12+ refuses to start a foreground service from the background, and throws. This is
            // called from the app's start-up, so letting that through would crash the home screen.
            try { context.startForegroundService(Intent(context, StepService::class.java)) } catch (_: RuntimeException) {}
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
    private var running = false

    /** A debug build on the emulator, where the test hook stands in for the step counter. */
    private fun debugFakeSensor(): Boolean = StepReader.debugFakeSensor(this)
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
        if (!running) {
            val sm = getSystemService(SensorManager::class.java)
            val sensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.takeIf { StepReader.hasPermission(this) }
            val pressure = sm?.getDefaultSensor(Sensor.TYPE_PRESSURE)
            if (sm != null) sensorManager = sm
            if (sm != null && sensor != null) sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US, handler)
            if (sm != null && pressure != null) sm.registerListener(this, pressure, PRESSURE_US, BATCH_US, handler)
            if (sensor == null && pressure == null && !debugFakeSensor()) { stopSelf(); return START_NOT_STICKY }
            handler.postDelayed(check, CHECK_EVERY_MS)
            running = true
        }
        if (intent?.action == ACTION_CHECK_NOW && (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) maybeRemind()
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent) {
        // event.timestamp is time since boot in nanoseconds; turn it into wall-clock time.
        val timeMs = (StepReader.bootTimeMs() + event.timestamp / 1_000_000).coerceAtMost(System.currentTimeMillis())
        when (event.sensor.type) {
            Sensor.TYPE_PRESSURE -> Floors.reading(this, timeMs, event.values[0])
            else -> StepReader.record(this, event.values[0].toLong(), timeMs)
        }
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
