package systems.victis.launcher

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Buzzes instead of sounds. Move reminders buzz through their notification channel (so the
 * phone's own silent mode still wins). The alarm buzzes here, as an alarm, so it wakes you even
 * when the phone is on silent, and keeps going until you tap I'm up or Snooze.
 */
object Buzz {
    private const val TAG = "VictisBuzz"
    /** Two short buzzes. */
    val MOVE_PATTERN = longArrayOf(0, 200, 150, 200)
    /** Gentle at first, then longer buzzes that repeat from index 3. */
    private val ALARM_PATTERN = longArrayOf(0, 300, 900, 500, 700, 800, 600)
    private const val ALARM_REPEAT = 3

    @Suppress("DEPRECATION")
    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)

    @Suppress("DEPRECATION")
    fun startAlarm(context: Context) {
        val v = vibrator(context)
        if (v == null || !v.hasVibrator()) { Log.i(TAG, "alarm: this phone has no vibrator"); return }
        val effect = VibrationEffect.createWaveform(ALARM_PATTERN, ALARM_REPEAT)
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        Log.i(TAG, "alarm buzzing")
    }

    fun stop(context: Context) {
        vibrator(context)?.cancel()
        Log.i(TAG, "buzz stopped")
    }
}
