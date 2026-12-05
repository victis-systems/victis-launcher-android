package systems.victis.launcher

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import systems.victis.launcher.core.HeartRate
import systems.victis.launcher.core.HeartSession

/**
 * A workout with a Bluetooth heart-rate strap. Connects straight to the strap with the standard
 * heart-rate profile: no account, no app from the strap's maker, nothing online. Runs only while
 * the person uses it, then saves the workout's length, average and highest rate.
 */
@SuppressLint("MissingPermission") // Checked in hasPermission() before anything Bluetooth runs.
class HeartService : Service() {

    companion object {
        private const val EXTRA_ADDRESS = "address"
        /** Debug builds only: no strap, readings come from the test hook. */
        private const val EXTRA_FAKE = "fake"
        private const val RECONNECT_MS = 5_000L
        private const val NOTE_EVERY_MS = 5_000L

        enum class State { CONNECTING, CONNECTED, NOT_A_STRAP }

        @Volatile var running = false
            private set
        @Volatile var state = State.CONNECTING
            private set
        @Volatile var latest = 0
            private set
        /** The Today screen listens while it's open. Called on the main thread. */
        var listener: (() -> Unit)? = null
        private var instance: HeartService? = null

        fun hasBluetoothLe(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

        /** Android 12 and newer ask for Nearby devices; older versions grant Bluetooth at install. */
        fun permissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= 31) arrayOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
            else emptyArray()

        fun hasPermission(context: Context) = permissions().all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

        fun start(context: Context, address: String) {
            try {
                context.startForegroundService(Intent(context, HeartService::class.java).putExtra(EXTRA_ADDRESS, address))
            } catch (_: RuntimeException) {}
        }

        fun startFake(context: Context) {
            context.startForegroundService(Intent(context, HeartService::class.java).putExtra(EXTRA_FAKE, true))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HeartService::class.java))
        }

        /** One Heart Rate Measurement value. Used by the strap and by the debug test hook. */
        fun measurement(value: ByteArray?, timeMs: Long = System.currentTimeMillis()) {
            instance?.handler?.post { instance?.onMeasurement(value, timeMs) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var address: String? = null
    private var session = HeartSession(System.currentTimeMillis())
    private var lastNoteMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notes.build(this, Notes.CH_HEART, getString(R.string.heart_note_title), getString(R.string.heart_connecting_short), true)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notes.ID_HEART, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            else startForeground(Notes.ID_HEART, n)
        } catch (e: RuntimeException) {
            stopSelf(); return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        val fake = intent?.getBooleanExtra(EXTRA_FAKE, false) == true && (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val addr = intent?.getStringExtra(EXTRA_ADDRESS)
        if (!fake && (addr.isNullOrEmpty() || !hasPermission(this))) { stopSelf(); return START_NOT_STICKY }
        running = true
        instance = this
        latest = 0
        session = HeartSession(System.currentTimeMillis())
        if (fake) setState(State.CONNECTED) else { address = addr; setState(State.CONNECTING); connect() }
        return START_NOT_STICKY
    }

    private fun setState(s: State) {
        state = s
        listener?.invoke()
        Home.refresh()
    }

    private fun connect() {
        val addr = address ?: return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { handler.postDelayed({ if (running) connect() }, RECONNECT_MS); return }
        val device = try { adapter.getRemoteDevice(addr) } catch (_: IllegalArgumentException) { stopSelf(); return }
        gatt = device.connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (!running) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) g.discoverServices()
                else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    // The strap went out of range or slept. Keep the workout and try again.
                    g.close()
                    if (gatt === g) gatt = null
                    setState(State.CONNECTING)
                    handler.postDelayed({ if (running && gatt == null) connect() }, RECONNECT_MS)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                val ch = g.getService(HeartRate.SERVICE)?.getCharacteristic(HeartRate.MEASUREMENT)
                if (ch == null) { setState(State.NOT_A_STRAP); return@post }
                g.setCharacteristicNotification(ch, true)
                val desc = ch.getDescriptor(HeartRate.CLIENT_CONFIG) ?: return@post
                switchOn(g, desc)
                setState(State.CONNECTED)
            }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            if (ch.uuid == HeartRate.MEASUREMENT) measurement(value)
        }

        @Deprecated("Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33 && ch.uuid == HeartRate.MEASUREMENT) measurement(ch.value)
        }
    }

    /** Asks the strap to send each reading as it takes it. */
    @Suppress("DEPRECATION")
    private fun switchOn(g: BluetoothGatt, desc: BluetoothGattDescriptor) {
        val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(desc, on)
        else { desc.value = on; g.writeDescriptor(desc) }
    }

    private fun onMeasurement(value: ByteArray?, timeMs: Long) {
        val bpm = HeartRate.parse(value) ?: return
        session.add(timeMs, bpm)
        latest = bpm
        if (state != State.CONNECTED) setState(State.CONNECTED) else listener?.invoke()
        val now = System.currentTimeMillis()
        if (now - lastNoteMs >= NOTE_EVERY_MS) {
            lastNoteMs = now
            Notes.post(this, Notes.ID_HEART, Notes.build(this, Notes.CH_HEART, getString(R.string.heart_note_title),
                getString(R.string.heart_bpm, bpm), true))
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        gatt?.let { it.disconnect(); it.close() }
        gatt = null
        if (session.worthSaving()) Store(this).addWorkout(session.line())
        running = false
        if (instance === this) instance = null
        latest = 0
        listener?.invoke()
        Home.refresh()
        super.onDestroy()
    }
}
