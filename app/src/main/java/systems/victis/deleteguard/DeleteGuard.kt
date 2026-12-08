// Victis "Delete protection" for native Android apps. Apache-2.0. Android framework classes only, no AndroidX, no libraries.
//
// Derek, 2026-12-08, on whether a child with a parent's phone could delete their data: "Add it to all apps".
// Two parts, both on this phone only, with no network at all:
//   - an optional delete PIN, off until someone sets it, asked before anything is deleted. It is kept only as a
//     PBKDF2WithHmacSHA256 hash (random salt, 150,000 rounds). Five wrong tries in a row mean a 1-minute wait,
//     doubling with each further miss, kept when the app closes. Forgot it: a 24-hour wait, then it turns off by itself.
//   - Recently deleted: a copy of everything deleted, kept for 30 days so it can be brought back. A forgotten PIN
//     costs nothing because of it.
//
// Setup (keep this file identical in every app; master copy Z:\Workshop\VictisApps\_kits\delete-guard\android\):
//   1. Put this file at app/src/main/java/systems/victis/deleteguard/DeleteGuard.kt. No manifest entries needed.
//   2. In the main activity's onCreate:
//        DeleteGuard.configure(this, "plant-care")                       // the repo name
//        DeleteGuard.setRestorer { item -> restore(item) }               // puts item.json back; true when it's back
//   3. Every delete:
//        DeleteGuard.allow(this, "this plant") { ok ->
//            if (!ok) return@allow
//            try { DeleteGuard.keep(this, "plant", "Plant: Fern", plant.toString()) } catch (e: java.io.IOException) { toast(e.message); return@allow }
//            ...the delete itself...
//        }
//   4. On the settings / More screen: a "Delete protection" row -> DeleteGuard.openSettings(this), and a
//      "Recently deleted" row -> DeleteGuard.openTrash(this).
// Storage: SharedPreferences file "victis-delete-guard.<repo name>", keys pin, tries, forgot and trash.
package systems.victis.deleteguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom
import java.text.DateFormat
import java.util.Date
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

object DeleteGuard {
    const val KEEP_DAYS = 30
    const val ITERATIONS = 150_000
    const val NOT_KEPT = "Couldn't keep a copy in Recently deleted, so nothing was deleted. The phone's storage may be full: emptying Recently deleted or freeing some space makes room."
    private const val DAY = 86_400_000L
    private const val FORGOT_WAIT = DAY
    private const val FREE_TRIES = 5
    private const val FIRST_WAIT = 60_000L
    private const val MAX_WAIT = DAY
    private val PIN_RE = Regex("^[0-9]{4,8}$")

    /** One thing in Recently deleted. json is exactly what the app passed to keep(). */
    data class Item(val id: String, val kind: String, val label: String, val json: String, val at: Long)

    @Volatile private var app = ""
    @Volatile private var restorer: ((Item) -> Boolean)? = null
    /** Milliseconds now. A test may swap it to move the clock. */
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var asking = false

    /** Call from the main activity's onCreate with the repo name. Also drops trash older than 30 days. */
    fun configure(c: Context, app: String) {
        require(app.isNotBlank()) { "DeleteGuard.configure needs the repo name" }
        this.app = app
        tick(c)
    }

    /** Puts an item back into the app. Return true only once it is back; then it leaves Recently deleted. */
    fun setRestorer(r: (Item) -> Boolean) { restorer = r }

    private fun prefs(c: Context): SharedPreferences {
        check(app.isNotEmpty()) { "DeleteGuard.configure() first" }
        return c.applicationContext.getSharedPreferences("victis-delete-guard.$app", Context.MODE_PRIVATE)
    }

    // ---- Recently deleted -------------------------------------------------------------------------------------
    /** Runs on configure and every call: drops old trash, and turns the PIN off once a forgotten-PIN wait has ended. */
    @Synchronized private fun tick(c: Context): JSONArray {
        val p = prefs(c)
        val f = p.getLong("forgot", 0L)
        if (f in 1..clock()) p.edit().remove("pin").remove("tries").remove("forgot").commit()
        val all = try { JSONArray(p.getString("trash", "[]")) } catch (e: Exception) { JSONArray() }
        val cutoff = clock() - KEEP_DAYS * DAY
        val fresh = JSONArray()
        for (i in 0 until all.length()) {
            val o = all.optJSONObject(i) ?: continue
            if (o.optString("id").isNotEmpty() && o.optLong("at", Long.MIN_VALUE) >= cutoff) fresh.put(o)
        }
        if (fresh.length() != all.length()) {
            val e = p.edit()
            if (fresh.length() == 0) e.remove("trash") else e.putString("trash", fresh.toString())
            e.commit()
        }
        return fresh
    }

    /**
     * Keeps a copy of what is about to be deleted and returns its id. Throws IOException (with a sentence to show)
     * when it can't be written: then the app deletes nothing.
     */
    @Synchronized @Throws(IOException::class)
    fun keep(c: Context, kind: String, label: String, json: String): String {
        val id = newId()
        try {
            val list = tick(c)
            list.put(JSONObject().put("id", id).put("kind", kind.take(40)).put("label", label.ifBlank { "Something deleted" }.take(200)).put("data", json).put("at", clock()))
            if (!prefs(c).edit().putString("trash", list.toString()).commit()) throw IOException("not written")
            if ((prefs(c).getString("trash", "") ?: "").indexOf(id) < 0) throw IOException("not kept")
        } catch (e: Throwable) {
            throw IOException(NOT_KEPT, e)
        }
        return id
    }

    /** What is in Recently deleted, newest first. */
    fun list(c: Context): List<Item> {
        val a = tick(c)
        val out = ArrayList<Item>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            out.add(Item(o.getString("id"), o.optString("kind"), o.optString("label"), o.optString("data"), o.optLong("at")))
        }
        out.sortByDescending { it.at }
        return out
    }

    @Synchronized fun remove(c: Context, id: String): Boolean {
        val a = tick(c)
        val left = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") != id) left.put(a.get(i))
        if (left.length() == a.length()) return false
        val e = prefs(c).edit()
        if (left.length() == 0) e.remove("trash") else e.putString("trash", left.toString())
        return e.commit()
    }

    private fun newId(): String {
        val b = ByteArray(12)
        SecureRandom().nextBytes(b)
        return "d" + java.lang.Long.toString(clock(), 36) + b.joinToString("") { "%02x".format(it) }
    }

    // ---- The PIN ----------------------------------------------------------------------------------------------
    private fun pbkdf2(pin: String, salt: ByteArray, rounds: Int): ByteArray = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, rounds, 256)).encoded
    } catch (e: java.security.GeneralSecurityException) {
        // Android 7 has no PBKDF2WithHmacSHA256 key factory: the same sum, one 32-byte block, by hand.
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        mac.update(salt); mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val out = u.copyOf()
        for (i in 1 until rounds) { u = mac.doFinal(u); for (j in out.indices) out[j] = (out[j].toInt() xor u[j].toInt()).toByte() }
        out
    }
    private fun pinRecord(c: Context): JSONObject? = try {
        prefs(c).getString("pin", null)?.let { JSONObject(it) }?.takeIf { it.has("salt") && it.has("hash") }
    } catch (e: Exception) { null }

    fun hasPin(c: Context): Boolean { tick(c); return pinRecord(c) != null }

    /** Hashes on a background thread. done(true) once saved, on the main thread. */
    private fun savePin(c: Context, pin: String, done: (Boolean) -> Unit) {
        thread(name = "delete-guard-pin") {
            val ok = try {
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val h = pbkdf2(pin, salt, ITERATIONS)
                val rec = JSONObject().put("v", 1).put("alg", "PBKDF2-SHA256").put("iter", ITERATIONS)
                    .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP)).put("hash", Base64.encodeToString(h, Base64.NO_WRAP))
                prefs(c).edit().putString("pin", rec.toString()).remove("tries").remove("forgot").commit()
            } catch (e: Exception) { false }
            main.post { done(ok) }
        }
    }

    private class Tries(val n: Int, val until: Long)
    private fun tries(c: Context): Tries = try {
        prefs(c).getString("tries", null)?.let { JSONObject(it) }?.let { Tries(it.optInt("n"), it.optLong("until")) } ?: Tries(0, 0)
    } catch (e: Exception) { Tries(0, 0) }
    private fun lockedUntil(c: Context): Long = tries(c).until.let { if (it > clock()) it else 0L }
    private fun missed(c: Context) {
        val n = tries(c).n + 1
        var until = 0L
        if (n >= FREE_TRIES) until = clock() + minOf(MAX_WAIT, FIRST_WAIT shl minOf(30, n - FREE_TRIES))
        prefs(c).edit().putString("tries", JSONObject().put("n", n).put("until", until).toString()).commit()
    }

    /** "ok", "wrong" or "locked", on the main thread. A right PIN during a wait still counts as locked. */
    private fun checkPin(c: Context, pin: String, done: (String) -> Unit) {
        val rec = pinRecord(c) ?: run { done("ok"); return }
        if (lockedUntil(c) > 0) { done("locked"); return }
        thread(name = "delete-guard-check") {
            val r = try {
                val h = pbkdf2(pin, Base64.decode(rec.getString("salt"), Base64.NO_WRAP), rec.optInt("iter", ITERATIONS))
                if (java.security.MessageDigest.isEqual(h, Base64.decode(rec.getString("hash"), Base64.NO_WRAP))) {
                    prefs(c).edit().remove("tries").commit(); "ok"
                } else { missed(c); if (lockedUntil(c) > 0) "locked" else "wrong" }
            } catch (e: Exception) { "wrong" }
            main.post { done(r) }
        }
    }
    private fun forgotUntil(c: Context): Long = prefs(c).getLong("forgot", 0L).let { if (it > clock()) it else 0L }

    // ---- Words ------------------------------------------------------------------------------------------------
    private fun fmtDate(t: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))
    private fun fmtTime(t: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))
    private fun fmtWhen(t: Long) = fmtDate(t) + " at " + fmtTime(t)
    private fun plural(n: Int, one: String, many: String) = "$n " + if (n == 1) one else many
    private fun waitWords(until: Long): String {
        val mins = maxOf(1L, (until - clock() + 59_999) / 60_000)
        val span = if (mins < 60) plural(mins.toInt(), "minute", "minutes") else plural(((mins + 59) / 60).toInt(), "hour", "hours")
        return "Too many tries. You can try again in $span, at ${fmtTime(until)}."
    }

    // ---- Dialogs ----------------------------------------------------------------------------------------------
    private fun dp(c: Context, v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()
    private fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(c, 24), dp(c, 8), dp(c, 24), dp(c, 8)) }
    private fun scroll(c: Context, v: View) = ScrollView(c).apply { addView(v) }
    private fun text(c: Context, s: String, size: Float = 16f, bold: Boolean = false) = TextView(c).apply {
        text = s; textSize = size; if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(c, 4), 0, dp(c, 8))
    }
    private fun button(c: Context, s: String, onClick: () -> Unit) = Button(c).apply { text = s; minHeight = dp(c, 48); isAllCaps = false; setOnClickListener { onClick() } }
    private fun pinField(c: Context, label: String) = EditText(c).apply {
        // Single line first: setting it afterwards swaps out the dots and shows the PIN in plain digits.
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        transformationMethod = PasswordTransformationMethod.getInstance()
        typeface = Typeface.DEFAULT
        filters = arrayOf(InputFilter.LengthFilter(8))
        hint = label; contentDescription = label; textSize = 22f; minHeight = dp(c, 52)
    }
    private fun live(t: TextView) = t.apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    private fun row(c: Context, vararg views: View) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START
        views.forEach { addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(c, 8) }) }
    }

    private fun confirm(a: Activity, title: String, message: String, yes: String, done: (Boolean) -> Unit) {
        if (a.isFinishing) { done(false); return }
        var finished = false
        fun finish(ok: Boolean) { if (!finished) { finished = true; done(ok) } }
        AlertDialog.Builder(a).setTitle(title).setMessage(message)
            .setPositiveButton(yes) { _, _ -> finish(true) }
            .setNegativeButton("Cancel") { _, _ -> finish(false) }
            .setOnCancelListener { finish(false) }
            .show()
    }

    /** Asks for the PIN. done(true) on the right PIN, done(false) on Cancel or Back. */
    private fun askPin(a: Activity, title: String, message: String, action: String, showWait: Boolean, done: (Boolean) -> Unit) {
        if (a.isFinishing) { done(false); return }
        val col = column(a)
        col.addView(text(a, message))
        val fu = forgotUntil(a)
        if (showWait && fu > 0) col.addView(text(a, "Someone tapped \"Forgot the PIN?\" on this phone. The PIN turns off by itself on ${fmtWhen(fu)}. Entering it stops that.", 14f))
        val input = pinField(a, "PIN")
        col.addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val status = live(text(a, "", 15f))
        col.addView(status)
        val d = AlertDialog.Builder(a).setTitle(title).setView(scroll(a, col))
            .setPositiveButton(action, null).setNegativeButton("Cancel", null).create()
        var finished = false
        var busy = false
        var wasLocked = false
        lateinit var ticker: Runnable
        fun finish(ok: Boolean) {
            if (finished) return
            finished = true
            main.removeCallbacks(ticker)
            if (d.isShowing) d.dismiss()
            done(ok)
        }
        fun paintLock() {
            val u = lockedUntil(a)
            val ok = d.getButton(AlertDialog.BUTTON_POSITIVE)
            if (u > 0) {
                input.isEnabled = false; ok?.isEnabled = false
                val w = waitWords(u)
                if (status.text.toString() != w) status.text = w
                wasLocked = true
            } else if (wasLocked) {
                wasLocked = false
                if (!busy) { input.isEnabled = true; ok?.isEnabled = true }
                status.text = "You can try the PIN again."
                input.requestFocus()
            }
        }
        ticker = Runnable { if (!finished) { paintLock(); main.postDelayed(ticker, 1000) } }
        fun submit() {
            if (busy || lockedUntil(a) > 0) return
            val pin = input.text.toString().trim()
            if (pin.isEmpty()) { status.text = "Type the PIN first."; return }
            busy = true; input.isEnabled = false; d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = false
            status.text = "Checking…"
            checkPin(a, pin) { r ->
                busy = false
                if (finished) return@checkPin
                if (r == "ok") { finish(true); return@checkPin }
                input.setText("")
                if (r == "locked") { paintLock(); return@checkPin }
                val left = maxOf(0, FREE_TRIES - tries(a).n)
                input.isEnabled = true; d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
                status.text = "That PIN isn't right. " + (if (left == 1) "1 more try" else "$left more tries") + " before a short wait."
                input.requestFocus()
            }
        }
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { submit(); true } else false }
        d.setOnCancelListener { finish(false) }
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { finish(false) }
            paintLock()
            main.post(ticker)
            if (input.isEnabled) input.requestFocus()
        }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) // the buttons stay above the keyboard
        d.show()
    }

    /** Asks for a new PIN twice and saves it. done(true) once it's saved. */
    private fun newPin(a: Activity, title: String, done: (Boolean) -> Unit) {
        if (a.isFinishing) { done(false); return }
        val name = a.applicationInfo.loadLabel(a.packageManager).toString()
        val col = column(a)
        col.addView(text(a, "The PIN is asked before anything in $name is deleted. Pick 4 to 8 numbers that others who use this phone don't know."))
        col.addView(text(a, "If you forget it, nothing is lost: it turns off by itself 24 hours after you tap \"Forgot the PIN?\", and Recently deleted keeps what you delete for 30 days.", 14f))
        col.addView(text(a, "New PIN (4 to 8 numbers)", 15f, true))
        val first = pinField(a, "New PIN (4 to 8 numbers)")
        col.addView(first, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        col.addView(text(a, "Type it again", 15f, true))
        val again = pinField(a, "Type it again")
        col.addView(again, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val status = live(text(a, "", 15f))
        col.addView(status)
        val d = AlertDialog.Builder(a).setTitle(title).setView(scroll(a, col))
            .setPositiveButton("Save the PIN", null).setNegativeButton("Cancel", null).create()
        var finished = false
        fun finish(ok: Boolean) { if (!finished) { finished = true; if (d.isShowing) d.dismiss(); done(ok) } }
        fun submit() {
            val p1 = first.text.toString().trim()
            val p2 = again.text.toString().trim()
            if (!PIN_RE.matches(p1)) { status.text = "A PIN is 4 to 8 numbers."; first.requestFocus(); return }
            if (p1 != p2) { status.text = "The two PINs don't match. Please type them again."; again.setText(""); again.requestFocus(); return }
            val save = d.getButton(AlertDialog.BUTTON_POSITIVE)
            save.isEnabled = false
            status.text = "Saving…"
            savePin(a, p1) { ok -> if (ok) finish(true) else { save.isEnabled = true; status.text = "Couldn't save the PIN on this phone. Its storage may be full." } }
        }
        again.imeOptions = EditorInfo.IME_ACTION_DONE
        again.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { submit(); true } else false }
        d.setOnCancelListener { finish(false) }
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { finish(false) }
            first.requestFocus()
        }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) // the buttons stay above the keyboard
        d.show()
    }

    // ---- What apps call ---------------------------------------------------------------------------------------
    /**
     * Before any delete. done(true) straight away when no PIN is set; otherwise asks for it and calls done(true)
     * only on the right PIN (done(false) on Cancel). Always on the main thread.
     */
    fun allow(a: Activity, what: String, done: (Boolean) -> Unit) {
        tick(a)
        if (pinRecord(a) == null) { done(true); return }
        if (asking) { done(false); return } // one PIN dialog at a time (a second tap on Delete)
        asking = true
        askPin(a, "Enter the delete PIN", "To delete ${what.ifBlank { "this" }}, enter the delete PIN.", "Delete", true) { ok -> asking = false; done(ok) }
    }

    /** Recently deleted: each item with Bring back, and Empty now. */
    fun openTrash(a: Activity, onClose: (() -> Unit)? = null) {
        if (a.isFinishing) return
        tick(a)
        val name = a.applicationInfo.loadLabel(a.packageManager).toString()
        val col = column(a)
        col.addView(text(a, "What you delete in $name stays here for 30 days, on this phone only. Then it's removed for good.", 14f))
        val holder = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(holder)
        val status = live(text(a, "", 15f))
        col.addView(status)
        val d = AlertDialog.Builder(a).setTitle("Recently deleted").setView(scroll(a, col))
            .setPositiveButton("Close", null).setNegativeButton("Empty now", null).create()
        lateinit var paint: () -> Unit
        paint = {
            holder.removeAllViews()
            val items = list(a)
            d.getButton(AlertDialog.BUTTON_NEGATIVE)?.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            if (items.isEmpty()) holder.addView(text(a, "Nothing here. Things you delete will show up here for 30 days."))
            for (it in items) {
                val days = maxOf(0L, (clock() - it.at) / DAY).toInt()
                val r = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(a, 8), 0, dp(a, 8)) }
                r.addView(text(a, it.label, 16f, true))
                r.addView(text(a, (if (days == 0) "Deleted today" else "Deleted " + plural(days, "day", "days") + " ago") + ", kept until " + fmtDate(it.at + KEEP_DAYS * DAY), 14f))
                val item = it
                val bring = button(a, "Bring back") {}
                bring.contentDescription = "Bring back ${item.label}"
                bring.setOnClickListener {
                    bring.isEnabled = false
                    val ok = try { restorer?.invoke(item) == true } catch (e: Exception) { false }
                    if (ok) { remove(a, item.id); paint(); status.text = "Brought back: ${item.label}." }
                    else { bring.isEnabled = true; status.text = "Couldn't bring that back. It's still here, so nothing is lost." }
                }
                r.addView(row(a, bring))
                holder.addView(r)
            }
        }
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { d.dismiss() }
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                val n = list(a).size
                val afterPin: (Boolean) -> Unit = { ok ->
                    if (ok) confirm(a, "Empty Recently deleted?", "The " + plural(n, "thing", "things") + " in it will be gone for good. This can't be undone.", "Empty now") { yes ->
                        if (yes) { prefs(a).edit().remove("trash").commit(); status.text = "Recently deleted is empty." }
                        paint()
                    }
                }
                if (pinRecord(a) != null) askPin(a, "Enter the delete PIN", "To empty Recently deleted, enter the delete PIN.", "Continue", true, afterPin) else afterPin(true)
            }
            paint()
        }
        d.setOnDismissListener { onClose?.invoke() }
        d.show()
    }

    /** The "Delete protection" screen: the PIN on, off or changed, the forgotten-PIN wait, and Recently deleted. */
    fun openSettings(a: Activity) {
        if (a.isFinishing) return
        tick(a)
        val name = a.applicationInfo.loadLabel(a.packageManager).toString()
        val col = column(a)
        col.addView(text(a, "Two things keep what's deleted in $name safe, on this phone only: an optional PIN asked before anything is deleted, and Recently deleted, which keeps what you delete for 30 days so you can bring it back."))
        val holder = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(holder)
        val status = live(text(a, "", 15f))
        col.addView(status)
        val d = AlertDialog.Builder(a).setTitle("Delete protection").setView(scroll(a, col)).setPositiveButton("Close", null).create()
        lateinit var paint: () -> Unit
        fun after(said: String): (Boolean) -> Unit = { ok -> paint(); if (ok) status.text = said }
        paint = {
            tick(a)
            holder.removeAllViews()
            holder.addView(text(a, "Delete PIN", 18f, true))
            if (pinRecord(a) == null) {
                holder.addView(text(a, "Off. Anyone using this phone can delete things in $name."))
                holder.addView(row(a, button(a, "Set a PIN") { newPin(a, "Set a delete PIN", after("The delete PIN is on.")) }))
            } else {
                holder.addView(text(a, "On. It's asked before anything is deleted."))
                val lu = lockedUntil(a)
                if (lu > 0) holder.addView(text(a, waitWords(lu), 14f))
                holder.addView(row(a,
                    button(a, "Change the PIN") {
                        askPin(a, "Enter your current PIN", "To change the delete PIN, enter the one you have now.", "Next", false) { ok ->
                            if (ok) newPin(a, "Pick a new PIN", after("The delete PIN is changed.")) else paint()
                        }
                    },
                    button(a, "Turn off the PIN") {
                        askPin(a, "Enter your current PIN", "To turn off the delete PIN, enter it.", "Turn it off", false) { ok ->
                            val off = ok && prefs(a).edit().remove("pin").remove("tries").remove("forgot").commit()
                            after("The delete PIN is off.")(off)
                        }
                    }))
                val fu = forgotUntil(a)
                if (fu > 0) {
                    holder.addView(text(a, "Forgot the PIN: it turns off by itself on ${fmtWhen(fu)}. Until then it's still asked before anything is deleted. If you remember it, enter it to stop the wait.", 14f))
                    holder.addView(row(a, button(a, "I remember it") {
                        askPin(a, "Enter the PIN", "Enter the delete PIN to stop the wait and keep it.", "Keep my PIN", false) { ok ->
                            if (ok) prefs(a).edit().remove("forgot").commit()
                            after("The wait is stopped. The PIN stays on.")(ok)
                        }
                    }))
                } else {
                    holder.addView(row(a, button(a, "Forgot the PIN?") {
                        val until = clock() + FORGOT_WAIT
                        confirm(a, "Forgot the PIN?", "The PIN will turn off by itself in 24 hours, on ${fmtWhen(until)}. Until then it's still asked before anything is deleted. Nothing you delete is lost: Recently deleted keeps it for 30 days.", "Start the 24-hour wait") { yes ->
                            after("The 24-hour wait has started.")(yes && prefs(a).edit().putLong("forgot", clock() + FORGOT_WAIT).commit())
                        }
                    }))
                }
            }
            val n = list(a).size
            holder.addView(text(a, "Recently deleted", 18f, true).apply { setPadding(0, dp(a, 16), 0, dp(a, 4)) })
            holder.addView(text(a, (if (n > 0) plural(n, "thing", "things") + " kept." else "Nothing kept right now.") + " Each stays for 30 days, then it's removed for good."))
            holder.addView(row(a, button(a, "Open Recently deleted") { openTrash(a) { paint() } }))
        }
        d.setOnShowListener { d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { d.dismiss() }; paint() }
        d.show()
    }
}
