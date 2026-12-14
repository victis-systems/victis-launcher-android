package systems.victis.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings

/**
 * Asking for notifications: the reason in plain words first, then Android's own question. When Android won't
 * ask any more (it stops after two "Don't allow"), the way to the phone's settings is offered instead.
 */
object NoteAsk {
    const val REQ = 40
    /** Android answering faster than this means it never showed its question. */
    private const val NO_QUESTION_MS = 500L
    private var askedAt = 0L

    fun ask(activity: Activity) {
        if (Build.VERSION.SDK_INT < 33 || Notes.canPost(activity) || activity.isFinishing) return
        AlertDialog.Builder(activity)
            .setMessage(R.string.notes_why)
            .setPositiveButton(R.string.notes_continue) { _, _ ->
                askedAt = SystemClock.elapsedRealtime()
                activity.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ)
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }

    /** Call from onRequestPermissionsResult. */
    fun result(activity: Activity, requestCode: Int) {
        if (requestCode != REQ || Build.VERSION.SDK_INT < 33 || Notes.canPost(activity) || activity.isFinishing) return
        val answeredAtOnce = SystemClock.elapsedRealtime() - askedAt < NO_QUESTION_MS
        if (!answeredAtOnce || activity.shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) return
        AlertDialog.Builder(activity)
            .setMessage(R.string.notes_blocked)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                try {
                    activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
                } catch (_: RuntimeException) {
                    // No such settings screen on this phone.
                }
            }
            .setNegativeButton(R.string.not_now, null)
            .show()
    }
}
