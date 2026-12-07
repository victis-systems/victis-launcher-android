package systems.victis.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import java.lang.ref.WeakReference
import java.text.NumberFormat
import java.time.ZoneId
import kotlin.math.abs

/** Lets services and receivers ask the home screen to redraw. */
object Home {
    private var ref: WeakReference<HomeActivity>? = null
    private val main = Handler(Looper.getMainLooper())
    fun attach(a: HomeActivity?) { ref = a?.let { WeakReference(it) } }
    fun refresh() { main.post { ref?.get()?.render() } }
}

/** The home screen: clock, the Victis Today card, your apps, and All apps. */
class HomeActivity : Activity() {

    companion object {
        private const val REQ_STEPS = 1
        private const val REQ_HOME_ROLE = 2
    }

    private lateinit var store: Store
    private lateinit var root: FrameLayout
    private lateinit var homeColumn: LinearLayout
    private lateinit var setupBox: LinearLayout
    private lateinit var stepsText: TextView
    private lateinit var goalText: TextView
    private lateinit var progress: ProgressLine
    private lateinit var restText: TextView
    private lateinit var bedButton: TextView
    private lateinit var favoritesBox: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var list: ListView
    private val adapter = AppAdapter()
    private var apps: List<Apps.App> = emptyList()
    private val iconCache = HashMap<String, Drawable?>()
    private val number = NumberFormat.getIntegerInstance()

    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (drawer.visibility != View.VISIBLE && vy < -Ui.dp(this@HomeActivity, 600f) && abs(vy) > abs(vx)) {
                    openDrawer(); return true
                }
                return false
            }
        })
    }

    private val appsChanged = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reloadApps()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reloadApps()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reloadApps()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reloadApps()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reloadApps()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        buildViews()
        setContentView(root)
        getSystemService(LauncherApps::class.java)?.registerCallback(appsChanged, Handler(Looper.getMainLooper()))
        reloadApps()
        Home.attach(this)
    }

    override fun onDestroy() {
        getSystemService(LauncherApps::class.java)?.unregisterCallback(appsChanged)
        Home.attach(null)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        render()
        StepReader.readOnce(this) { render() }
    }

    /** Pressing Home while already home closes All apps. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeDrawer()
    }

    @Deprecated("Back on the home screen only closes All apps")
    override fun onBackPressed() {
        if (drawer.visibility == View.VISIBLE) closeDrawer()
        // A home screen has nowhere to go back to.
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (drawer.visibility != View.VISIBLE && gestures.onTouchEvent(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    // ---------------------------------------------------------------- views

    private fun buildViews() {
        val pad = Ui.dp(this, 20f)
        root = FrameLayout(this)
        homeColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(homeColumn) }
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            homeColumn.setPadding(pad, pad + bars.top, pad, pad + bars.bottom)
            drawer.setPadding(pad, pad + bars.top, pad, bars.bottom)
            insets
        }

        homeColumn.addView(TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            textSize = 64f; setTextColor(Ui.TEXT)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        })
        homeColumn.addView(TextClock(this).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"
            textSize = 18f; setTextColor(Ui.MUTED)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        })

        setupBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeColumn.addView(setupBox, Ui.lp(top = Ui.dp(this, 16f)))

        // The Victis Today card.
        val card = Ui.card(this)
        stepsText = Ui.text(this, 30f, bold = true)
        goalText = Ui.text(this, 15f, Ui.MUTED)
        progress = ProgressLine(this)
        restText = Ui.text(this, 16f)
        bedButton = Ui.button(this, getString(R.string.bed_start)) { toggleBed() }
        card.addView(Ui.text(this, 13f, Ui.ACCENT, bold = true).apply { text = getString(R.string.today) })
        card.addView(stepsText)
        card.addView(goalText)
        card.addView(progress, Ui.lp(h = Ui.dp(this, 8f), top = Ui.dp(this, 8f)))
        card.addView(restText, Ui.lp(top = Ui.dp(this, 14f)))
        card.addView(bedButton, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 12f)))
        card.setOnClickListener { startActivity(Intent(this, TodayActivity::class.java)) }
        homeColumn.addView(card, Ui.lp(top = Ui.dp(this, 16f)))

        favoritesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeColumn.addView(favoritesBox, Ui.lp(top = Ui.dp(this, 20f)))

        homeColumn.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        // Bottom row: the Victis apps shelf (nothing comes preinstalled; people pick what they want) and All apps.
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottom.addView(bottomLink(getString(R.string.victis_apps)) { openVictisApps() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(bottomLink(getString(R.string.all_apps)) { openDrawer() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        homeColumn.addView(bottom, Ui.lp(top = Ui.dp(this, 12f)))

        // All apps.
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(0x06, 0x08, 0x0A))
            visibility = View.GONE
            isClickable = true
        }
        search = EditText(this).apply {
            hint = getString(R.string.search_apps)
            setHintTextColor(Ui.MUTED); setTextColor(Ui.TEXT)
            textSize = 18f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            minHeight = Ui.dp(this@HomeActivity, 56f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = adapter.filter(s?.toString() ?: "")
            })
            setOnEditorActionListener { _, action, event ->
                val go = action == EditorInfo.IME_ACTION_GO || event?.keyCode == KeyEvent.KEYCODE_ENTER
                if (go) adapter.shown.firstOrNull()?.let { launch(it) }
                go
            }
        }
        list = ListView(this).apply {
            adapter = this@HomeActivity.adapter
            divider = null
            setOnItemClickListener { _, _, pos, _ -> launch(this@HomeActivity.adapter.shown[pos]) }
            setOnItemLongClickListener { _, view, pos, _ -> appMenu(view, this@HomeActivity.adapter.shown[pos]); true }
        }
        drawer.addView(search, Ui.lp())
        drawer.addView(Ui.text(this, 16f, Ui.ACCENT, bold = true).apply {
            text = getString(R.string.drawer_victis_apps)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = Ui.dp(this@HomeActivity, 48f)
            setOnClickListener { openVictisApps() }
        }, Ui.lp())
        drawer.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // --------------------------------------------------------------- render

    fun render() {
        if (!::stepsText.isInitialized) return
        renderSetup()
        val hasSensor = StepReader.hasSensor(this)
        val allowed = StepReader.hasPermission(this)
        val today = store.ledger().steps(java.time.LocalDate.now(ZoneId.systemDefault()).toString())
        val goal = store.stepGoal
        when {
            !hasSensor -> {
                stepsText.text = getString(R.string.no_step_sensor)
                goalText.text = getString(R.string.no_step_sensor_more)
                progress.visibility = View.GONE
            }
            !allowed -> {
                stepsText.text = getString(R.string.steps_off)
                goalText.text = getString(R.string.steps_off_more)
                progress.visibility = View.GONE
            }
            else -> {
                stepsText.text = getString(R.string.steps_count, number.format(today))
                val floors = store.floors()[java.time.LocalDate.now(ZoneId.systemDefault()).toString()] ?: 0
                goalText.text = if (floors > 0) getString(R.string.steps_goal_floors, number.format(goal), resources.getQuantityString(R.plurals.floors, floors, floors))
                else getString(R.string.steps_goal, number.format(goal))
                progress.visibility = View.VISIBLE
                progress.fraction = today / goal.toFloat()
            }
        }
        val rest = Rest.latest(this)
        restText.text = if (rest == null) getString(R.string.rest_none)
        else getString(R.string.rest_line, Fmt.time(this, rest.startMs), Fmt.time(this, rest.endMs), Ui.hoursMinutes(this, rest.minutes))
        bedButton.text = getString(if (BedService.running || store.bedStartMs > 0) R.string.bed_stop else R.string.bed_start)
        renderFavorites()
    }

    /** One-time cards: be the home screen, and count steps. */
    private fun renderSetup() {
        setupBox.removeAllViews()
        val roles = getSystemService(RoleManager::class.java)
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            setupBox.addView(setupCard(getString(R.string.setup_home), getString(R.string.setup_home_button)) {
                @Suppress("DEPRECATION")
                startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME_ROLE)
            }, Ui.lp(top = Ui.dp(this, 8f)))
        }
        if (StepReader.hasSensor(this) && !StepReader.hasPermission(this) && !store.askedSteps) {
            setupBox.addView(setupCard(getString(R.string.setup_steps), getString(R.string.setup_steps_button)) {
                store.askedSteps = true
                requestPermissions(arrayOf(android.Manifest.permission.ACTIVITY_RECOGNITION), REQ_STEPS)
            }, Ui.lp(top = Ui.dp(this, 8f)))
        }
    }

    private fun setupCard(message: String, button: String, action: () -> Unit): View =
        Ui.card(this).apply {
            addView(Ui.text(this@HomeActivity, 16f).apply { text = message })
            addView(Ui.button(this@HomeActivity, button, filled = true, onClick = action),
                Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this@HomeActivity, 12f)))
        }

    @Deprecated("Framework callback")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_STEPS && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            StepReader.readOnce(this) { render() }
        }
        render()
    }

    @Deprecated("Framework callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        render()
    }

    private fun renderFavorites() {
        favoritesBox.removeAllViews()
        val favs = store.favorites().mapNotNull { Apps.byKey(this, apps, it) }
        if (favs.isEmpty()) {
            favoritesBox.addView(Ui.text(this, 15f, Ui.MUTED).apply {
                text = getString(R.string.favorites_empty)
                setShadowLayer(8f, 0f, 2f, Color.BLACK)
            })
            return
        }
        for (app in favs) {
            favoritesBox.addView(Ui.text(this, 24f).apply {
                text = app.label
                gravity = Gravity.CENTER_VERTICAL
                minHeight = Ui.dp(this@HomeActivity, 56f)
                setShadowLayer(8f, 0f, 2f, Color.BLACK)
                setOnClickListener { Apps.open(this@HomeActivity, app) }
                setOnLongClickListener { appMenu(it, app); true }
            })
        }
    }

    // ------------------------------------------------------------- actions

    private fun toggleBed() {
        if (BedService.running || store.bedStartMs > 0) {
            BedService.stop(this)
            // Bed mode marked on with no service running (the app was force-stopped in the night, or a
            // backup saved during bed mode was loaded): the service isn't there to clear the mark when it
            // stops, so clear it here, or the button would say "I'm up" for good.
            if (!BedService.running) store.bedStartMs = 0
            startActivity(Intent(this, TodayActivity::class.java))
        } else {
            if (android.os.Build.VERSION.SDK_INT >= 33 && !Notes.canPost(this)) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 3)
            }
            BedService.start(this)
        }
        render()
    }

    private fun reloadApps() {
        Thread {
            val loaded = Apps.load(this)
            runOnUiThread {
                apps = loaded
                iconCache.clear()
                adapter.filter(search.text?.toString() ?: "")
                renderFavorites()
            }
        }.start()
    }

    private fun openDrawer() {
        drawer.visibility = View.VISIBLE
        search.setText("")
        list.setSelection(0)
    }

    private fun closeDrawer() {
        if (drawer.visibility != View.VISIBLE) return
        drawer.visibility = View.GONE
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun bottomLink(label: String, onClick: () -> Unit): TextView = Ui.text(this, 16f, Ui.MUTED).apply {
        text = label
        gravity = Gravity.CENTER
        minHeight = Ui.dp(this@HomeActivity, 48f)
        setShadowLayer(8f, 0f, 2f, Color.BLACK)
        setOnClickListener { onClick() }
    }

    private fun openVictisApps() {
        closeDrawer()
        startActivity(Intent(this, VictisAppsActivity::class.java))
    }

    private fun launch(app: Apps.App) {
        Apps.open(this, app)
        closeDrawer()
    }

    private fun appMenu(anchor: View, app: Apps.App) {
        val key = app.key(this)
        val favs = store.favorites()
        val isFav = key in favs
        PopupMenu(this, anchor).apply {
            if (isFav) {
                menu.add(0, 1, 0, R.string.menu_unpin)
                if (favs.indexOf(key) > 0) menu.add(0, 2, 1, R.string.menu_move_up)
            } else menu.add(0, 3, 0, R.string.menu_pin)
            menu.add(0, 4, 2, R.string.menu_info)
            if (app.user == Process.myUserHandle()) menu.add(0, 5, 3, R.string.menu_uninstall)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> store.setFavorites(favs - key)
                    2 -> {
                        val i = favs.indexOf(key)
                        store.setFavorites(favs.toMutableList().apply { removeAt(i); add(i - 1, key) })
                    }
                    3 -> store.setFavorites(favs + key)
                    4 -> Apps.openInfo(this@HomeActivity, app)
                    5 -> startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null)))
                }
                renderFavorites()
                true
            }
            show()
        }
    }

    // ------------------------------------------------------------- adapter

    private inner class AppAdapter : BaseAdapter() {
        var shown: List<Apps.App> = emptyList()

        fun filter(query: String) {
            val q = query.trim()
            shown = if (q.isEmpty()) apps else {
                val starts = apps.filter { it.label.startsWith(q, ignoreCase = true) }
                starts + apps.filter { it !in starts && it.label.contains(q, ignoreCase = true) }
            }
            notifyDataSetChanged()
        }

        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val app = shown[position]
            val tv = (convertView as? TextView) ?: Ui.text(this@HomeActivity, 18f).apply {
                minHeight = Ui.dp(this@HomeActivity, 56f)
                gravity = Gravity.CENTER_VERTICAL
                compoundDrawablePadding = Ui.dp(this@HomeActivity, 16f)
            }
            tv.text = if (app.inWorkProfile) getString(R.string.work_app, app.label) else app.label
            val key = app.key(this@HomeActivity)
            val icon = iconCache.getOrPut(key) { Apps.icon(this@HomeActivity, app) }
            val size = Ui.dp(this@HomeActivity, 36f)
            icon?.setBounds(0, 0, size, size)
            tv.setCompoundDrawables(icon, null, null, null)
            return tv
        }
    }
}
