package systems.victis.launcher

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import systems.victis.launcher.core.Days
import systems.victis.launcher.core.FloorCounter
import java.time.ZoneId

/** Floors climbed, from the barometer, while all-day counting is on. */
object Floors {
    private val counter = FloorCounter()

    fun hasBarometer(context: Context): Boolean =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null

    /** One barometer reading (hPa) taken at [timeMs]. Also used by the debug test hook. */
    @Synchronized
    fun reading(context: Context, timeMs: Long, hPa: Float) {
        val n = counter.add(timeMs, hPa)
        if (n > 0) {
            Store(context).addFloors(Days.key(timeMs, ZoneId.systemDefault()), n)
            Home.refresh()
        }
    }

    fun today(context: Context): Int =
        Store(context).floors()[Days.key(System.currentTimeMillis(), ZoneId.systemDefault())] ?: 0
}
