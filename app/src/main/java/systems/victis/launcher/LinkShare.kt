package systems.victis.launcher

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.time.ZoneId
import java.util.concurrent.Executors
import systems.victis.launcher.core.LinkCopy

/**
 * Victis link, the giving side for this app (the Victis kit, _kits/link).
 *
 * While "Share with Victis apps on this phone" is on (it is on until the person turns it off), the launcher keeps
 * a copy of its sensor readings in its own private files, files/victis-link/link.json. VictisLinkProvider (an
 * unchanged copy of the kit's) hands that file only to an app signed with the same key as this one, read only.
 * No permission, no network: nothing here leaves the phone. Turning the switch off removes the file.
 *
 * What is in the copy is decided in core/LinkCopy: steps, floors, rest, bed mode nights and strap workouts.
 */
object LinkShare {
    private const val TAG = "VictisLink"
    /** Its own small file, so the switch and the change times never land in a backup. */
    private const val PREFS = "victis_link"
    private const val SHARE = "share"
    private const val SEEN = "seen."
    private const val SOON_MS = 4_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    // Android keeps only a weak reference to a listener, so it and the file it watches are held here.
    private var watched: SharedPreferences? = null
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var soon: Runnable? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun file(c: Context): File = File(File(c.applicationContext.filesDir, "victis-link"), "link.json")

    fun on(c: Context): Boolean = prefs(c).getBoolean(SHARE, true)

    fun setOn(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(SHARE, on).apply()
        publish(c)
    }

    /** Called once when the app starts: keeps the copy up to date as readings come in. */
    fun start(c: Context) {
        val app = c.applicationContext
        if (listener == null) {
            val l = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> publishSoon(app) }
            watched = app.getSharedPreferences(Store.FILE, Context.MODE_PRIVATE).also { it.registerOnSharedPreferenceChangeListener(l) }
            listener = l
        }
        publishSoon(app)
    }

    /** A few seconds after the last change, so a burst of readings writes the copy once. */
    fun publishSoon(c: Context) {
        val app = c.applicationContext
        soon?.let { main.removeCallbacks(it) }
        val r = Runnable { publish(app) }
        soon = r
        main.postDelayed(r, SOON_MS)
    }

    fun publish(c: Context) {
        val app = c.applicationContext
        worker.execute { try { write(app) } catch (e: Exception) { Log.w(TAG, "copy not written", e) } }
    }

    /** Writes the copy if anything changed, or removes it when sharing is off. Returns true if the file is there. */
    @Synchronized
    fun write(c: Context): Boolean {
        val file = file(c)
        val p = prefs(c)
        if (!on(c)) {
            if (file.exists()) file.delete()
            p.edit().apply { p.all.keys.filter { it.startsWith(SEEN) }.forEach { remove(it) } }.apply()
            return false
        }
        val store = Store(c)
        val zone = ZoneId.systemDefault()
        val keys = LinkCopy.filled(mapOf(
            LinkCopy.STEPS to LinkCopy.steps(store.ledger(), store.strideCm),
            LinkCopy.FLOORS to LinkCopy.floors(store.floors()),
            LinkCopy.RESTS to LinkCopy.rests(store.rests().map { LinkCopy.Rest(it.startMs, it.endMs, it.edited) }, zone),
            LinkCopy.NIGHTS to LinkCopy.nights(store.nights(), zone),
            LinkCopy.WORKOUTS to LinkCopy.workouts(store.workouts().map { LinkCopy.Workout(it.startMs, it.minutes, it.average, it.max) }, zone),
        ))
        val seen = p.all.filter { it.key.startsWith(SEEN) && it.value is String }.map { it.key.removePrefix(SEEN) to it.value as String }.toMap()
        val now = System.currentTimeMillis()
        val stamps = LinkCopy.stamp(keys, seen, now)
        if (stamps == seen && file.isFile) return true
        val bytes = LinkCopy.build(now, keys, LinkCopy.changed(stamps)).toByteArray(Charsets.UTF_8)
        file.parentFile?.mkdirs()
        // Written beside it and moved into place, so a reader never sees half a file.
        val tmp = File(file.parentFile, "link.json.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) { file.writeBytes(bytes); tmp.delete() }
        p.edit().apply {
            seen.keys.forEach { remove(SEEN + it) }
            stamps.forEach { (k, v) -> putString(SEEN + k, v) }
        }.apply()
        Log.i(TAG, "shared ${bytes.size} bytes")
        return true
    }
}
