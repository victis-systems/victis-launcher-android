package systems.victis.launcher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import systems.victis.launcher.core.AutoBed
import java.time.LocalTime

/**
 * Starts bed mode on its own when it's your bedtime hours, the phone is charging, the room is dark
 * and the phone is face-down (or its top is covered). The signs have to hold at two looks a few
 * minutes apart, so putting the phone down for a moment doesn't start it. Sensors are read for a
 * few seconds at each look and then switched off again.
 */
object AutoBedCheck {
    private const val CONFIRM_MS = 5 * 60_000L
    private const val RECHECK_MS = 15 * 60_000L
    private const val READ_MS = 3_000L

    /** Debug builds only: the test sets a few seconds instead of minutes. */
    private fun debugDelayMs(context: Context): Long? {
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return null
        val s = try { Store(context).prefs.getInt("debug_auto_delay", 0) } catch (_: ClassCastException) { 0 }
        return if (s > 0) s * 1000L else null
    }

    private fun bedOn(store: Store) = BedService.running || store.bedStartMs > 0

    fun inHoursNow(store: Store) = AutoBed.inHours(LocalTime.now().hour, store.autoFromHour, store.autoToHour)

    fun charging(context: Context): Boolean {
        val battery = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** The screen went off or the charger went in: take a look in a few minutes. */
    fun arm(context: Context) {
        val store = Store(context)
        if (!store.autoBed || bedOn(store)) return
        if (!inHoursNow(store) || !charging(context)) { disarm(context); return }
        Alarms.setAutoCheck(context, System.currentTimeMillis() + (debugDelayMs(context) ?: CONFIRM_MS))
    }

    fun disarm(context: Context) {
        Store(context).autoArmedMs = 0
        Alarms.cancelAutoCheck(context)
    }

    /** Taken off the charger: a night that started on its own ends once bedtime hours are over. */
    fun unplugged(context: Context) {
        val store = Store(context)
        disarm(context)
        if (store.bedAuto && bedOn(store) && !inHoursNow(store)) BedService.stop(context)
    }

    /** One look. Calls [done] when finished. */
    fun check(context: Context, done: () -> Unit) {
        val app = context.applicationContext
        val store = Store(app)
        if (!store.autoBed || bedOn(store) || !inHoursNow(store) || !charging(app)) { disarm(app); done(); return }
        val now = System.currentTimeMillis()
        if (app.getSystemService(PowerManager::class.java)?.isInteractive == true) {
            // Someone is using the phone. Look again later.
            store.autoArmedMs = 0
            Alarms.setAutoCheck(app, now + (debugDelayMs(app) ?: RECHECK_MS)); done(); return
        }
        readSigns(app) { signs ->
            val t = System.currentTimeMillis()
            if (!AutoBed.looksLikeBed(signs)) {
                store.autoArmedMs = 0
                Alarms.setAutoCheck(app, t + (debugDelayMs(app) ?: RECHECK_MS))
            } else if (store.autoArmedMs == 0L) {
                // First time the signs line up: confirm in a few minutes.
                store.autoArmedMs = t
                Alarms.setAutoCheck(app, t + (debugDelayMs(app) ?: CONFIRM_MS))
            } else {
                val start = store.autoArmedMs
                store.autoArmedMs = 0
                BedService.start(app, auto = true, startMs = start)
            }
            done()
        }
    }

    /** Reads light, proximity and gravity once each (or gives up after [READ_MS]). */
    fun readSigns(context: Context, result: (AutoBed.Signs) -> Unit) {
        val charging = charging(context)
        val sm = context.getSystemService(SensorManager::class.java)
        if (sm == null) { result(AutoBed.Signs(charging, null, null, null)); return }
        val light = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
        val prox = sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var lux: Float? = null
        var near: Boolean? = null
        var z: Float? = null
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        lateinit var listener: SensorEventListener
        fun finish() {
            if (finished) return
            finished = true
            sm.unregisterListener(listener)
            handler.removeCallbacksAndMessages(null)
            result(AutoBed.Signs(charging, lux, near, z))
        }
        listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                when (e.sensor.type) {
                    Sensor.TYPE_LIGHT -> lux = e.values[0]
                    Sensor.TYPE_PROXIMITY -> near = e.values[0] < minOf(5f, e.sensor.maximumRange)
                    Sensor.TYPE_ACCELEROMETER -> z = e.values[2]
                }
                if ((light == null || lux != null) && (prox == null || near != null) && (accel == null || z != null)) finish()
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        for (s in listOfNotNull(light, prox, accel)) sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL, handler)
        handler.postDelayed({ finish() }, READ_MS)
    }
}
