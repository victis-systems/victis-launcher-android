package systems.victis.launcher

import android.app.Notification
import android.app.PendingIntent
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
import android.os.PowerManager
import systems.victis.launcher.core.MotionNight
import systems.victis.launcher.core.SmartAlarm
import java.time.ZoneId

/**
 * Bed mode. Started with one tap at bedtime (or on its own, see [AutoBedCheck]) and stopped with
 * "I'm up". The phone lies on the bed and its motion sensor and gyroscope note how much the person
 * moves each minute. The sensor chip batches readings for a minute at a time so the phone itself
 * can sleep. With the smart alarm on, it watches closely in the last minutes before the wake time
 * and wakes the person with a buzz once they're stirring. Everything stays on the phone.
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
        /** How often the smart alarm looks during its window. */
        private const val WINDOW_CHECK_MS = 20_000L
        const val SNOOZE_MS = 9 * 60_000L
        /** The alarm stops buzzing after this long if nobody answers. */
        private const val RING_MAX_MS = 10 * 60_000L
        /** Debug builds only: the emulator test moves tonight's wake time with this. */
        const val ACTION_RESCHEDULE = "systems.victis.launcher.RESCHEDULE"

        @Volatile var running = false
            private set
        @Volatile var ringing = false
            private set

        fun start(context: Context, auto: Boolean = false, startMs: Long = System.currentTimeMillis()) {
            val store = Store(context)
            store.bedStartMs = startMs
            store.bedAuto = auto
            store.alarmAtMs = 0
            store.snoozeUntilMs = 0
            store.wokeAtMs = 0
            store.wokeEarlyMin = 0
            if (!launch(context)) { store.bedStartMs = 0; store.bedAuto = false }
        }

        /** Starts the service. False if Android refused (it throws when started from the background). */
        fun launch(context: Context, action: String? = null): Boolean =
            try { context.startForegroundService(Intent(context, BedService::class.java).setAction(action)); true } catch (_: RuntimeException) { false }

        /** Passes an alarm or button to the service, starting it if it was stopped in the night. */
        fun send(context: Context, action: String) {
            val i = Intent(context, BedService::class.java).setAction(action)
            // While bed mode runs the app counts as in use, so a plain start works and needs no new notification.
            if (running) try { context.startService(i); return } catch (_: RuntimeException) {}
            launch(context, action)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BedService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var night: MotionNight? = null
    private var sensorManager: SensorManager? = null
    private var sensors: List<Sensor> = emptyList()
    private var windowOpen = false
    private var wakeLock: PowerManager.WakeLock? = null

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

    private val windowCheck = object : Runnable {
        override fun run() {
            val store = Store(this@BedService)
            val n = night
            val now = System.currentTimeMillis()
            if (n != null && !ringing && store.snoozeUntilMs <= now && store.alarmAtMs > 0) {
                n.closeAt(now)
                if (SmartAlarm.shouldWake(now, store.alarmAtMs, store.alarmWindowMin, n.startMs, n.counts)) { ring(); return }
            }
            handler.postDelayed(this, WINDOW_CHECK_MS)
        }
    }

    private val ringTimeout = Runnable {
        Buzz.stop(this)
        ringing = false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val store = Store(this)
        var text = getString(if (store.bedAuto) R.string.bed_text_auto else R.string.bed_text)
        if (store.alarmAtMs > 0) text += " " + getString(R.string.bed_text_alarm, Fmt.time(this, store.alarmAtMs))
        return Notes.build(this, Notes.CH_BED, getString(R.string.bed_title), text, true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val store = Store(this)
        if (night == null && store.bedStartMs <= 0 && intent?.action != null) {
            // An alarm for a night that already ended (bed mode was stopped). Nothing to do.
            try { startForeground(Notes.ID_BED, notification()) } catch (_: RuntimeException) {}
            stopSelf(); return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notes.ID_BED, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            else startForeground(Notes.ID_BED, notification())
        } catch (e: RuntimeException) {
            // Android refused (a missing permission, or started from the background). Stop quietly.
            stopSelf(); return START_NOT_STICKY
        }
        if (night == null) {
            val start = store.bedStartMs.takeIf { it > 0 } ?: System.currentTimeMillis()
            // After a restart in the night, carry on from what was already saved.
            night = store.nights().firstOrNull { it.first == start }?.let { MotionNight.restore(start, it.second) }
                ?: MotionNight(start)
            val sm = getSystemService(SensorManager::class.java)
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sm == null || accel == null) { stopSelf(); return START_NOT_STICKY }
            sensorManager = sm
            sensors = listOfNotNull(accel, sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE))
            listen(BATCH_US)
            running = true
            AutoBedCheck.disarm(this)
            handler.postDelayed(saver, SAVE_EVERY_MS)
            handler.postDelayed(flushEarly, FLUSH_MS)
            handler.postDelayed(sensorCheck, NO_DATA_MS)
            setUpAlarm()
            Home.refresh()
        }
        when (intent?.action) {
            Alarms.ACTION_WINDOW -> openWindow()
            Alarms.ACTION_RING -> { store.snoozeUntilMs = 0; ring() }
            Alarms.ACTION_SNOOZE -> snooze()
            // The settings changed (or the debug test hook set a new wake time).
            ACTION_RESCHEDULE -> if (!ringing) {
                handler.removeCallbacks(windowCheck)
                if (windowOpen) {
                    windowOpen = false
                    wakeLock?.let { if (it.isHeld) it.release() }
                    listen(BATCH_US)
                }
                setUpAlarm()
            }
        }
        return START_STICKY
    }

    private fun listen(latencyUs: Int) {
        val sm = sensorManager ?: return
        sm.unregisterListener(this)
        for (s in sensors) sm.registerListener(this, s, SAMPLE_US, latencyUs, handler)
    }

    /** Sets tonight's wake time (once) and the alarms for it. */
    private fun setUpAlarm() {
        val store = Store(this)
        if (!store.smartAlarm) {
            Alarms.cancelNight(this)
            store.alarmAtMs = 0
            Notes.post(this, Notes.ID_BED, notification())
            return
        }
        val now = System.currentTimeMillis()
        if (store.alarmAtMs <= 0) store.alarmAtMs = SmartAlarm.nextWake(now, store.wakeHour, store.wakeMinute, ZoneId.systemDefault())
        val wake = store.alarmAtMs
        Alarms.setWake(this, if (store.snoozeUntilMs > now) store.snoozeUntilMs else wake)
        val from = SmartAlarm.windowStart(wake, store.alarmWindowMin)
        if (from > now) Alarms.setWindow(this, from) else openWindow()
        Notes.post(this, Notes.ID_BED, notification())
    }

    /** The last minutes before the wake time: readings come straight away and the phone stays awake to look. */
    private fun openWindow() {
        if (windowOpen) return
        val store = Store(this)
        if (store.alarmAtMs <= 0) return
        windowOpen = true
        val holdMs = (store.alarmAtMs - System.currentTimeMillis()).coerceAtLeast(0) + RING_MAX_MS + SNOOZE_MS
        wakeLock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "victis:smart-alarm")
            ?.apply { setReferenceCounted(false); acquire(holdMs) }
        listen(0)
        handler.post(windowCheck)
    }

    private fun ring() {
        val store = Store(this)
        if (ringing) return
        ringing = true
        val now = System.currentTimeMillis()
        if (store.wokeAtMs <= 0) {
            store.wokeAtMs = now
            store.wokeEarlyMin = ((store.alarmAtMs - now) / 60_000L).toInt().coerceAtLeast(0)
        }
        save()
        val screen = PendingIntent.getActivity(this, 1,
            Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, Notes.CH_ALARM)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(getString(R.string.alarm_title))
            .setContentText(getString(R.string.alarm_text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(Notification.Action.Builder(null, getString(R.string.bed_stop), Alarms.intent(this, Alarms.ACTION_STOP, 4)).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.alarm_snooze), Alarms.intent(this, Alarms.ACTION_SNOOZE, 5)).build())
            .build()
        Notes.post(this, Notes.ID_ALARM, n)
        Buzz.startAlarm(this)
        // A home screen app may open its own screen; if Android says no, the notification does it.
        try { startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: RuntimeException) {}
        handler.postDelayed(ringTimeout, RING_MAX_MS)
    }

    private fun snooze() {
        val store = Store(this)
        handler.removeCallbacks(ringTimeout)
        ringing = false
        Buzz.stop(this)
        Notes.cancel(this, Notes.ID_ALARM)
        AlarmActivity.close()
        store.snoozeUntilMs = System.currentTimeMillis() + SNOOZE_MS
        Alarms.setWake(this, store.snoozeUntilMs)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val timeMs = StepReader.bootTimeMs() + event.timestamp / 1_000_000
        val v = event.values
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) night?.addRotation(timeMs, v[0], v[1], v[2])
        else night?.add(timeMs, v[0], v[1], v[2])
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
        if (ringing) Buzz.stop(this)
        ringing = false
        Alarms.cancelNight(this)
        Notes.cancel(this, Notes.ID_ALARM)
        AlarmActivity.close()
        wakeLock?.let { if (it.isHeld) it.release() }
        val store = Store(this)
        store.bedStartMs = 0
        store.bedAuto = false
        store.alarmAtMs = 0
        store.snoozeUntilMs = 0
        running = false
        Home.refresh()
        super.onDestroy()
    }
}
