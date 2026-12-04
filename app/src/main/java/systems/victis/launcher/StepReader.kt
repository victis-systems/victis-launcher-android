package systems.victis.launcher

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.time.ZoneId

/**
 * Reads the phone's hardware step counter once and adds it to the step history.
 *
 * The counter lives in the phone's low-power sensor chip, so reading it now
 * and then costs almost no battery. Needs the Physical activity permission.
 */
object StepReader {
    private const val TIMEOUT_MS = 4_000L

    /** Set only by the debug build's test hook, so the emulator (which has no step counter) can show steps. */
    const val DEBUG_FAKE_SENSOR = "debug_fake_sensor"

    fun hasSensor(context: Context): Boolean =
        sensorManager(context)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null || debugFakeSensor(context)

    /** Only a debug build honours the test hook's flag; in a release build a backup can't switch it on. */
    fun debugFakeSensor(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 && Store(context).bool(DEBUG_FAKE_SENSOR)

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun sensorManager(context: Context) = context.getSystemService(SensorManager::class.java)

    /** Wall-clock time the phone last started. */
    fun bootTimeMs(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    /**
     * Reads the counter, records it, and calls [done] with the raw count
     * (or -1 if there's no sensor, no permission, or no answer in time).
     */
    fun readOnce(context: Context, done: (Long) -> Unit = {}) {
        val app = context.applicationContext
        val sm = sensorManager(app)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sm == null || sensor == null || !hasPermission(app)) { done(-1); return }
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (finished) return
                finished = true
                sm.unregisterListener(this)
                val count = event.values[0].toLong()
                record(app, count)
                done(count)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler)
        handler.postDelayed({
            if (!finished) {
                finished = true
                sm.unregisterListener(listener)
                done(-1)
            }
        }, TIMEOUT_MS)
    }

    /** Adds a raw count to the history. Also used by the all-day counter and the test hook. */
    fun record(context: Context, count: Long, timeMs: Long = System.currentTimeMillis(), bootMs: Long = bootTimeMs()) {
        val store = Store(context)
        val ledger = store.ledger()
        ledger.add(count, timeMs, bootMs, ZoneId.systemDefault())
        store.saveLedger(ledger)
        Home.refresh()
    }
}
