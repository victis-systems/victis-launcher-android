package systems.victis.launcher.core

import java.util.UUID

/** The standard Bluetooth heart-rate profile, which every chest strap and most bands speak. */
object HeartRate {
    val SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
    val MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    /** The descriptor that switches notifications on. */
    val CLIENT_CONFIG: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val MIN_BPM = 25
    const val MAX_BPM = 250

    /**
     * Beats a minute from a Heart Rate Measurement value, or null if it isn't one.
     * Byte 0 is flags; bit 0 set means the rate is 16 bits, little-endian.
     */
    fun parse(value: ByteArray?): Int? {
        if (value == null || value.size < 2) return null
        val wide = (value[0].toInt() and 0x01) != 0
        val bpm = if (wide) {
            if (value.size < 3) return null
            (value[1].toInt() and 0xFF) or ((value[2].toInt() and 0xFF) shl 8)
        } else value[1].toInt() and 0xFF
        return if (bpm in MIN_BPM..MAX_BPM) bpm else null
    }

    /** Hex like "00 78" or "0178" to bytes (the test hook uses this). Null if it isn't hex. */
    fun hex(s: String): ByteArray? {
        val clean = s.replace(" ", "").replace(":", "")
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return try { ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }
        catch (_: NumberFormatException) { null }
    }
}

/** One workout with a strap: from the first reading to the last. */
class HeartSession(val startMs: Long) {
    var firstMs = 0L; private set
    var lastMs = 0L; private set
    var count = 0; private set
    private var sum = 0L
    var max = 0; private set
    var latest = 0; private set

    fun add(timeMs: Long, bpm: Int) {
        if (bpm !in HeartRate.MIN_BPM..HeartRate.MAX_BPM) return
        if (count == 0) firstMs = timeMs
        lastMs = maxOf(lastMs, timeMs)
        count++; sum += bpm; latest = bpm
        if (bpm > max) max = bpm
    }

    val average: Int get() = if (count == 0) 0 else Math.round(sum.toDouble() / count).toInt()
    val minutes: Int get() = ((lastMs - firstMs) / 60_000L).toInt()

    /** Worth keeping: at least two readings a minute apart. */
    fun worthSaving(): Boolean = count >= 2 && lastMs - firstMs >= 60_000L

    /** "start minutes average max" for the store. */
    fun line(): String = "$firstMs $minutes $average $max"
}
