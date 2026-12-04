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
import systems.victis.launcher.core.MotionNight

/**
 * Bed mode. Started with one tap at bedtime and stopped with "I'm up".
 * The phone lies on the bed and its motion sensor notes how much the person
 * moves each minute. The sensor chip batches readings for a minute at a time
 * so the phone itself can sleep. Everything stays on the phone.
 */
class BedService : Service(), SensorEventListener {

    companion object {
        private const val SAMPLE_US = 200_000 // 5 readings a second
        private const val BATCH_US = 60 * 1_000_000
        private const val SAVE_EVERY_MS = 10 * 60_000L
        /**
         * No readings by now means sensors are switched off for this app (GrapheneOS can do that).
         * A phone with a sensor chip may hold readings for up to a minute (BATCH_US) before handing
         * them over, so this waits past that; [FLUSH_MS] asks the chip for what it holds sooner.
         */
        private const val NO_DATA_MS = 75_000L
        private const val FLUSH_MS = 10_000L
        /** Bed mode turns itself off after this long. */
        private const val MAX_NIGHT_MS = 16 * 60 * 60_000L

        @Volatile var running = false
            private set

        fun start(context: Context) {
            val store = Store(context)
            store.bedStartMs = System.currentTimeMillis()
            if (!launch(context)) store.bedStartMs = 0
        }

        /** Starts the service. False if Android refused (it throws when started from the background). */
        fun launch(context: Context): Boolean =
            try { context.startForegroundService(Intent(context, BedService::class.java)); true } catch (_: RuntimeException) { false }

        fun stop(context: Context) {
            context.stopService(Intent(context, BedService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var night: MotionNight? = null
    private var sensorManager: SensorManager? = null

    private val saver = object : Runnable {
        override fun run() {
            save()
            val n = night
            if (n != null && System.currentTimeMillis() - n.startMs > MAX_NIGHT_MS) { stopSelf(); return }
            handler.postDelayed(this, SAVE_EVERY_MS)
        }
    }

    private val flushEarly = Runnable { sensorManager?.flush(this) }

    private val sensorCheck = Runnable {
        if ((night?.samples ?: 0L) == 0L) {
            Notes.post(this, Notes.ID_SENSORS_OFF, Notes.build(this, Notes.CH_BED,
                getString(R.string.sensors_off_title), getString(R.string.sensors_off_text), false))
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notes.build(this, Notes.CH_BED, getString(R.string.bed_title), getString(R.string.bed_text), true)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notes.ID_BED, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            else startForeground(Notes.ID_BED, n)
        } catch (e: RuntimeException) {
            // Android refused (a missing permission, or started from the background). Stop quietly.
            stopSelf(); return START_NOT_STICKY
        }
        if (night == null) {
            val store = Store(this)
            val start = store.bedStartMs.takeIf { it > 0 } ?: System.currentTimeMillis()
            // After a restart in the night, carry on from what was already saved.
            night = store.nights().firstOrNull { it.first == start }?.let { MotionNight.restore(start, it.second) }
                ?: MotionNight(start)
            val sm = getSystemService(SensorManager::class.java)
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sm == null || accel == null) { stopSelf(); return START_NOT_STICKY }
            sensorManager = sm
            sm.registerListener(this, accel, SAMPLE_US, BATCH_US, handler)
            running = true
            handler.postDelayed(saver, SAVE_EVERY_MS)
            handler.postDelayed(flushEarly, FLUSH_MS)
            handler.postDelayed(sensorCheck, NO_DATA_MS)
            Home.refresh()
        }
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent) {
        val timeMs = StepReader.bootTimeMs() + event.timestamp / 1_000_000
        night?.add(timeMs, event.values[0], event.values[1], event.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun save() {
        val n = night ?: return
        n.closeAt(System.currentTimeMillis())
        Store(this).saveNight(n.startMs, n.minutes())
    }

    override fun onDestroy() {
        sensorManager?.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
        save()
        Store(this).bedStartMs = 0
        running = false
        Home.refresh()
        super.onDestroy()
    }
}
