package systems.victis.launcher.core

import kotlin.math.sqrt

/**
 * Bed mode: the phone lies on the bed and its motion sensor feels the person move.
 *
 * Each minute gets a movement count: how many readings moved more than a small
 * threshold once gravity is taken out. Minutes are then called still, light or
 * restless. This shows how settled a night was. It doesn't claim sleep stages,
 * which a phone on a mattress can't measure.
 */
class MotionNight(val startMs: Long) {

    companion object {
        /** Movement (m/s², gravity removed) that counts as a move. */
        const val MOVE_THRESHOLD = 0.12f
        /** Turning (rad/s) from the gyroscope that counts as a move: rolling over, shifting. */
        const val ROTATE_THRESHOLD = 0.15f
        /** How fast the gravity estimate follows the readings (0..1). */
        const val GRAVITY_ALPHA = 0.9f
        const val LIGHT_MAX = 5
        const val STILL = '0'
        const val LIGHT = '1'
        const val RESTLESS = '2'
        /** Still minutes in a row that mark settling down. */
        const val SETTLE_MINUTES = 15
        /**
         * The longest a night can be. A reading's minute comes from the wall clock, so a clock change
         * during bed mode could otherwise ask for years of minutes and run the phone out of memory.
         */
        const val MAX_MINUTES = 24 * 60

        fun classify(count: Int): Char = when {
            count <= 0 -> STILL
            count <= LIGHT_MAX -> LIGHT
            else -> RESTLESS
        }

        /** Rebuilds a saved night from its start time and its minute letters. */
        fun restore(startMs: Long, minutes: String): MotionNight =
            MotionNight(startMs).also { n -> minutes.forEach { n.counts += if (it == STILL) 0 else if (it == LIGHT) 1 else LIGHT_MAX + 1 } }
    }

    private val gravity = FloatArray(3)
    private var haveGravity = false
    /** Movement count per minute since [startMs]. */
    val counts = mutableListOf<Int>()
    var samples = 0L
        private set

    /** Adds one accelerometer reading taken at [timeMs]. */
    fun add(timeMs: Long, x: Float, y: Float, z: Float) {
        samples++
        if (!haveGravity) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            haveGravity = true
            return
        }
        gravity[0] = GRAVITY_ALPHA * gravity[0] + (1 - GRAVITY_ALPHA) * x
        gravity[1] = GRAVITY_ALPHA * gravity[1] + (1 - GRAVITY_ALPHA) * y
        gravity[2] = GRAVITY_ALPHA * gravity[2] + (1 - GRAVITY_ALPHA) * z
        val dx = x - gravity[0]; val dy = y - gravity[1]; val dz = z - gravity[2]
        val move = sqrt(dx * dx + dy * dy + dz * dz)
        val m = (timeMs - startMs) / 60_000L
        if (m < 0 || m >= MAX_MINUTES) return
        val minute = m.toInt()
        while (counts.size <= minute) counts += 0
        if (move > MOVE_THRESHOLD) counts[minute] = counts[minute] + 1
    }

    /**
     * Adds one gyroscope reading taken at [timeMs]. Turning catches small shifts (a roll of the
     * shoulder, a turned head on the pillow) that hardly move the phone up and down.
     */
    fun addRotation(timeMs: Long, x: Float, y: Float, z: Float) {
        samples++
        val m = (timeMs - startMs) / 60_000L
        if (m < 0 || m >= MAX_MINUTES) return
        val minute = m.toInt()
        while (counts.size <= minute) counts += 0
        if (sqrt(x * x + y * y + z * z) > ROTATE_THRESHOLD) counts[minute] = counts[minute] + 1
    }

    /** Pads the night with still minutes up to [timeMs] (no readings arrive while nothing moves). */
    fun closeAt(timeMs: Long) {
        val minute = ((timeMs - startMs) / 60_000L).coerceAtMost(MAX_MINUTES.toLong()).toInt()
        while (counts.size < minute) counts += 0
    }

    /** One letter per minute: '0' still, '1' light, '2' restless. */
    fun minutes(): String = counts.joinToString("") { classify(it).toString() }

    data class Summary(
        val totalMinutes: Int,
        val stillMinutes: Int,
        val lightMinutes: Int,
        val restlessMinutes: Int,
        /** Minutes from start until the first long still stretch, or -1. */
        val settledAfter: Int,
        /** Separate restless spells after settling. */
        val restlessSpells: Int,
    )

    fun summary(): Summary {
        val m = minutes()
        var settled = -1
        var run = 0
        for (i in m.indices) {
            run = if (m[i] == STILL) run + 1 else 0
            if (run >= SETTLE_MINUTES) { settled = i - SETTLE_MINUTES + 1; break }
        }
        var spells = 0
        if (settled >= 0) {
            var inSpell = false
            for (i in settled until m.length) {
                if (m[i] == RESTLESS && !inSpell) { spells++; inSpell = true }
                if (m[i] == STILL) inSpell = false
            }
        }
        return Summary(
            totalMinutes = m.length,
            stillMinutes = m.count { it == STILL },
            lightMinutes = m.count { it == LIGHT },
            restlessMinutes = m.count { it == RESTLESS },
            settledAfter = settled,
            restlessSpells = spells,
        )
    }
}
