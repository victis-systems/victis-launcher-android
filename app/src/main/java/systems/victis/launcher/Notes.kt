package systems.victis.launcher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** Notification channels and the few notifications the launcher shows. */
object Notes {
    const val CH_COUNTING = "counting"
    const val CH_BED = "bed"
    /** Move reminders buzz and make no sound. (The first version's "move" channel made a sound.) */
    const val CH_MOVE = "move_buzz"
    private const val CH_MOVE_OLD = "move"
    const val CH_ALARM = "alarm"
    const val CH_HEART = "heart"
    const val ID_COUNTING = 1
    const val ID_BED = 2
    const val ID_MOVE = 3
    const val ID_SENSORS_OFF = 4
    const val ID_ALARM = 5
    const val ID_HEART = 6

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_COUNTING, context.getString(R.string.ch_counting), NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel(CH_BED, context.getString(R.string.ch_bed), NotificationManager.IMPORTANCE_LOW))
        nm.deleteNotificationChannel(CH_MOVE_OLD)
        nm.createNotificationChannel(NotificationChannel(CH_MOVE, context.getString(R.string.ch_move), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = Buzz.MOVE_PATTERN
        })
        // The alarm buzzes on its own (see Buzz), so the notification itself is silent and still.
        nm.createNotificationChannel(NotificationChannel(CH_ALARM, context.getString(R.string.ch_alarm), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
        })
        nm.createNotificationChannel(NotificationChannel(CH_HEART, context.getString(R.string.ch_heart), NotificationManager.IMPORTANCE_LOW))
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openToday(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, TodayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun build(context: Context, channel: String, title: String, text: String, ongoing: Boolean): Notification =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setContentIntent(openToday(context))
            .setShowWhen(!ongoing)
            .build()

    fun cancel(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
    }

    fun post(context: Context, id: Int, n: Notification) {
        if (!canPost(context)) return
        context.getSystemService(NotificationManager::class.java)?.notify(id, n)
    }
}
