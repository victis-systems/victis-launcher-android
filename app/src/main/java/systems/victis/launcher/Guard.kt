package systems.victis.launcher

import android.content.Context
import org.json.JSONObject
import systems.victis.deleteguard.DeleteGuard
import java.text.DateFormat
import java.util.Date

/**
 * Delete protection (Derek, 2026-12-08: "Add it to all apps"): the kit's optional delete PIN and Recently deleted
 * (systems.victis.deleteguard.DeleteGuard, an unchanged copy of _kits/delete-guard/android). The launcher has no
 * person-facing deletes; the only thing that throws data away is loading a backup, which replaces everything. Before
 * that, the PIN is asked and everything here is kept as kind "everything" (a backup file's text). Bring back keeps
 * what's there by then the same way, then loads the kept copy, so nothing is lost either way.
 */
object Guard {
    const val REPO = "victis-launcher-android"

    fun setUp(c: Context) {
        DeleteGuard.configure(c, REPO, typeface = c.resources.getFont(R.font.inter))
        val app = c.applicationContext
        DeleteGuard.setRestorer { item -> restore(app, item) }
    }

    fun copy(store: Store): String = JSONObject().put("backup", Backup.text(store)).toString()

    fun label(what: String): String = what + ", " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date())

    /** Puts everything back as it was. True once it's back (then it leaves Recently deleted). */
    fun restore(c: Context, item: DeleteGuard.Item): Boolean {
        if (item.kind != "everything") return false
        val bytes = JSONObject(item.json).getString("backup").toByteArray(Charsets.UTF_8)
        if (Backup.parse(bytes) == null) return false
        val store = Store(c)
        // What's here now goes to Recently deleted first; if it can't be kept, nothing changes (keep throws).
        if (store.prefs.all.isNotEmpty()) DeleteGuard.keep(c, "everything", label(c.getString(R.string.guard_before_bring_back)), copy(store))
        return Backup.read(store, bytes.inputStream())
    }
}
