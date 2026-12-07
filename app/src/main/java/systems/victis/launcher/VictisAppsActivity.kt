package systems.victis.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.util.Log
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import systems.victis.launcher.core.VictisCatalog

/**
 * The Victis apps shelf: the free Victis apps, each one the person's choice. Nothing comes with the
 * launcher. Get opens that app's download on victis.systems in the phone's own browser, so the launcher
 * keeps no internet permission and never installs anything itself. An app already on the phone shows
 * Open instead.
 */
class VictisAppsActivity : Activity() {

    private lateinit var column: LinearLayout
    private val main = Handler(Looper.getMainLooper())

    private val appsChanged = object : LauncherApps.Callback() {
        private fun changed(names: Collection<String>) {
            if (names.any { n -> VictisCatalog.apps.any { it.packageName == n } }) main.post { build() }
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(listOf(packageName))
        override fun onPackageAdded(packageName: String, user: UserHandle) = changed(listOf(packageName))
        override fun onPackageChanged(packageName: String, user: UserHandle) = changed(listOf(packageName))
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed(packageNames.toList())
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed(packageNames.toList())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Ui.dp(this, 20f)
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(0x06, 0x08, 0x0A))
            addView(column)
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                column.setPadding(pad, pad + bars.top, pad, pad + bars.bottom)
                insets
            }
        }
        setContentView(scroll)
        getSystemService(LauncherApps::class.java)?.registerCallback(appsChanged, main)
    }

    override fun onDestroy() {
        getSystemService(LauncherApps::class.java)?.unregisterCallback(appsChanged)
        super.onDestroy()
    }

    /** Rebuilt each time, so an app installed from the browser shows Open on the way back. */
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        column.removeAllViews()
        column.addView(Ui.text(this, 28f, bold = true).apply { text = getString(R.string.victis_apps) })
        column.addView(Ui.text(this, 16f, Ui.MUTED).apply { text = getString(R.string.victis_apps_intro) },
            Ui.lp(top = Ui.dp(this, 8f)))

        for ((group, apps) in VictisCatalog.grouped()) {
            column.addView(Ui.text(this, 13f, Ui.ACCENT, bold = true).apply { text = group.title.uppercase() },
                Ui.lp(top = Ui.dp(this, 28f)))
            for (app in apps) column.addView(appCard(app), Ui.lp(top = Ui.dp(this, 10f)))
        }

        column.addView(Ui.text(this, 14f, Ui.MUTED).apply { text = getString(R.string.victis_apps_install_help) },
            Ui.lp(top = Ui.dp(this, 28f)))
        column.addView(Ui.text(this, 14f, Ui.MUTED).apply { text = getString(R.string.victis_apps_footer) },
            Ui.lp(top = Ui.dp(this, 12f)))
    }

    private fun appCard(app: VictisCatalog.VictisApp): LinearLayout = Ui.card(this).apply {
        val installed = isInstalled(app.packageName)
        addView(Ui.text(this@VictisAppsActivity, 19f, bold = true).apply { text = app.name })
        addView(Ui.text(this@VictisAppsActivity, 15f, Ui.MUTED).apply { text = app.about }, Ui.lp(top = Ui.dp(this@VictisAppsActivity, 4f)))
        if (app.webOnly && !installed) {
            addView(Ui.text(this@VictisAppsActivity, 13f, Ui.MUTED).apply { text = getString(R.string.victis_apps_web_only) },
                Ui.lp(top = Ui.dp(this@VictisAppsActivity, 6f)))
        }
        if (installed) {
            addView(Ui.text(this@VictisAppsActivity, 13f, Ui.ACCENT).apply { text = getString(R.string.victis_apps_on_phone) },
                Ui.lp(top = Ui.dp(this@VictisAppsActivity, 6f)))
        }
        val row = LinearLayout(this@VictisAppsActivity).apply { orientation = LinearLayout.HORIZONTAL }
        val main = if (installed) Ui.button(this@VictisAppsActivity, getString(R.string.victis_apps_open), filled = true) { open(app) }
        else Ui.button(this@VictisAppsActivity, getString(R.string.victis_apps_get), filled = true) { browse(app.download, "get ${app.packageName}") }
        main.contentDescription = getString(if (installed) R.string.victis_apps_open_named else R.string.victis_apps_get_named, app.name)
        val about = Ui.button(this@VictisAppsActivity, getString(R.string.victis_apps_about)) { browse(app.page, "about ${app.packageName}") }
        about.contentDescription = getString(R.string.victis_apps_about_named, app.name)
        row.addView(main, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        row.addView(about, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = Ui.dp(this@VictisAppsActivity, 10f)
        })
        addView(row, Ui.lp(top = Ui.dp(this@VictisAppsActivity, 12f)))
    }

    /** On the phone for this person (not a work profile copy), with something to open. */
    private fun isInstalled(packageName: String): Boolean {
        val la = getSystemService(LauncherApps::class.java) ?: return false
        return try { la.getActivityList(packageName, Process.myUserHandle()).isNotEmpty() } catch (_: RuntimeException) { false }
    }

    private fun open(app: VictisCatalog.VictisApp) {
        val la = getSystemService(LauncherApps::class.java) ?: return
        val activity = try { la.getActivityList(app.packageName, Process.myUserHandle()).firstOrNull() } catch (_: RuntimeException) { null }
        if (activity == null) { build(); return } // removed a moment ago
        try {
            la.startMainActivity(activity.componentName, Process.myUserHandle(), null, null)
            Log.i(TAG, "open ${app.packageName}")
        } catch (_: RuntimeException) { build() }
    }

    /** Hands the link to the phone's browser. The launcher itself never goes online. */
    private fun browse(url: String, what: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            startActivity(intent)
            Log.i(TAG, "$what: opened in browser")
        } catch (_: ActivityNotFoundException) {
            Log.i(TAG, "$what: no browser")
            Toast.makeText(this, getString(R.string.victis_apps_no_browser, VictisCatalog.LIST_PAGE.removePrefix("https://")), Toast.LENGTH_LONG).show()
        }
    }

    private companion object { const val TAG = "VictisApps" }
}
