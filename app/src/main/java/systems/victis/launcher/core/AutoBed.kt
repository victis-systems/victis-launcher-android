package systems.victis.launcher.core

/**
 * Starting bed mode on its own. The signs together: it's within the hours you chose, the phone
 * is charging, the room is dark, and the phone is face-down or its top sensor is covered.
 * One sign alone is too common in the day (a phone face-down on a desk, a dark cinema).
 */
object AutoBed {
    /** Darker than this (lux) counts as a dark room. A lamp-lit room is 50 or more. */
    const val DARK_LUX = 10f
    /** Gravity on the screen side: lying face-down reads about -9.8. */
    const val FACE_DOWN_Z = -7f

    data class Signs(
        val charging: Boolean,
        /** null when the phone has no light sensor or it didn't answer. */
        val lux: Float?,
        /** true when something covers the top of the phone; null when unknown. */
        val near: Boolean?,
        /** Accelerometer z (m/s²); null when unknown. */
        val z: Float?,
    )

    fun inHours(hour: Int, fromHour: Int, toHour: Int): Boolean =
        if (fromHour == toHour) true
        else if (fromHour < toHour) hour in fromHour until toHour
        else hour >= fromHour || hour < toHour

    fun faceDown(z: Float?): Boolean = z != null && z <= FACE_DOWN_Z

    fun looksLikeBed(s: Signs): Boolean {
        if (!s.charging) return false
        // With a light sensor, the room must be dark. Without one, the other signs decide.
        if (s.lux != null && s.lux > DARK_LUX) return false
        return faceDown(s.z) || s.near == true
    }
}
