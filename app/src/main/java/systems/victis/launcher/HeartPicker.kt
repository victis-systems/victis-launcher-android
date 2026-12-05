package systems.victis.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import systems.victis.launcher.core.HeartRate

/**
 * Finds a heart-rate strap. Android 12 and newer: a short Bluetooth search for straps only, which
 * Android says can't be used to find your location. Android 10 and 11: those versions want the
 * location permission to search, which Victis Launcher never asks for, so it lists straps you've
 * already paired in Bluetooth settings instead.
 */
@SuppressLint("MissingPermission") // The caller checks HeartService.hasPermission first.
class HeartPicker(private val activity: Activity, private val picked: (BluetoothDevice) -> Unit) {

    companion object {
        private const val SCAN_MS = 15_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val found = mutableListOf<BluetoothDevice>()
    private val names = mutableListOf<String>()
    private lateinit var adapter: ArrayAdapter<String>
    private var dialog: AlertDialog? = null
    private var callback: ScanCallback? = null

    private fun label(d: BluetoothDevice) = d.name?.takeIf { it.isNotBlank() } ?: d.address

    fun show() {
        val bt = activity.getSystemService(BluetoothManager::class.java)?.adapter
        if (bt == null) { message(R.string.heart_no_ble); return }
        if (!bt.isEnabled) { message(R.string.heart_bt_off); return }
        adapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, names)
        val status = Ui.text(activity, 15f, Ui.MUTED)
        val list = ListView(activity).apply {
            this.adapter = this@HeartPicker.adapter
            setOnItemClickListener { _, _, pos, _ -> finish(); picked(found[pos]) }
        }
        val pad = Ui.dp(activity, 20f)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(activity, 8f), pad, 0)
            addView(status)
            addView(list, Ui.lp(h = Ui.dp(activity, 240f)))
        }
        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.heart_pick_title)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { stopScan() }
            .show()

        if (Build.VERSION.SDK_INT >= 31) {
            status.text = activity.getString(R.string.heart_searching)
            val scanner = bt.bluetoothLeScanner ?: run { status.text = activity.getString(R.string.heart_bt_off); return }
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post { add(result.device) }
                }
            }
            callback = cb
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(HeartRate.SERVICE)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            handler.postDelayed({
                stopScan()
                status.text = activity.getString(if (found.isEmpty()) R.string.heart_none_found else R.string.heart_tap_one)
            }, SCAN_MS)
        } else {
            bt.bondedDevices.filter { it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }.forEach { add(it) }
            status.text = activity.getString(if (found.isEmpty()) R.string.heart_pair_first else R.string.heart_tap_one)
        }
    }

    private fun add(d: BluetoothDevice) {
        if (found.any { it.address == d.address }) return
        found += d
        names += label(d)
        adapter.notifyDataSetChanged()
    }

    private fun stopScan() {
        handler.removeCallbacksAndMessages(null)
        val cb = callback ?: return
        callback = null
        try { activity.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(cb) } catch (_: RuntimeException) {}
    }

    private fun finish() {
        stopScan()
        dialog?.dismiss()
    }

    private fun message(text: Int) {
        AlertDialog.Builder(activity).setMessage(text).setPositiveButton(android.R.string.ok, null).show()
    }
}
