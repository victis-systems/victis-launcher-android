package systems.victis.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.AlarmClock
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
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
import android.widget.Toast
import systems.victis.launcher.core.AppSearch
import systems.victis.launcher.core.Glance
import systems.victis.launcher.core.HomeApps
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
    private lateinit var alarmText: TextView
    private lateinit var stepsText: TextView
    private lateinit var streakText: TextView
    private lateinit var emptyText: TextView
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
        systems.victis.reportbug.BugReport.configure(this, "victis-launcher-android", "Victis Launcher")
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
        // A thin dark layer over the wallpaper, so the white words can be read on a light picture too.
        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(Ui.SCRIM); addView(homeColumn) }
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            homeColumn.setPadding(pad, pad + bars.top, pad, pad + bars.bottom)
            drawer.setPadding(pad, pad + bars.top, pad, bars.bottom)
            insets
        }

        homeColumn.addView(TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            // 64 sp, but never so big that the time is cut off at the side when the phone's font size is turned up.
            val wanted = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 64f, resources.displayMetrics)
            val fits = (resources.displayMetrics.widthPixels - 2 * pad) / 3f
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(wanted, fits))
            setTextColor(Ui.TEXT)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        })
        homeColumn.addView(TextClock(this).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, d MMMM"
            textSize = 18f; setTextColor(Ui.MUTED)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        })
        // The phone's next alarm, from whichever clock app set it. Hidden when there isn't one.
        alarmText = Ui.text(this, 16f, Ui.MUTED).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = Ui.dp(this@HomeActivity, 48f)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            visibility = View.GONE
            setOnClickListener { openAlarm() }
        }
        homeColumn.addView(alarmText, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT))

        setupBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeColumn.addView(setupBox, Ui.lp(top = Ui.dp(this, 16f)))

        // The Victis Today card.
        val card = Ui.card(this)
        stepsText = Ui.text(this, 30f, bold = true)
        goalText = Ui.text(this, 15f, Ui.MUTED)
        progress = ProgressLine(this)
        restText = Ui.text(this, 16f)
        bedButton = Ui.button(this, getString(R.string.bed_start)) { toggleBed() }
        streakText = Ui.text(this, 14f, Ui.ACCENT).apply { visibility = View.GONE }
        card.addView(Ui.text(this, 14f, Ui.ACCENT, bold = true).apply { text = getString(R.string.today) })
        card.addView(stepsText)
        card.addView(goalText)
        card.addView(progress, Ui.lp(h = Ui.dp(this, 8f), top = Ui.dp(this, 8f)))
        card.addView(streakText, Ui.lp(top = Ui.dp(this, 8f)))
        card.addView(restText, Ui.lp(top = Ui.dp(this, 14f)))
        card.addView(bedButton, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 12f)))
        // Says in words that a tap on the card opens the rest: the week, bed mode, the settings.
        card.addView(Ui.text(this, 15f, Ui.ACCENT).apply {
            text = getString(R.string.card_more)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = Ui.dp(this@HomeActivity, 48f)
        }, Ui.lp(top = Ui.dp(this, 4f)))
        card.setOnClickListener { startActivity(Intent(this, TodayActivity::class.java)) }
        homeColumn.addView(card, Ui.lp(top = Ui.dp(this, 16f)))

        favoritesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeColumn.addView(favoritesBox, Ui.lp(top = Ui.dp(this, 20f)))

        homeColumn.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        homeColumn.addView(Ui.text(this, 16f, Ui.MUTED).apply {
            text = getString(R.string.all_apps)
            gravity = Gravity.CENTER
            minHeight = Ui.dp(this@HomeActivity, 48f)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            setOnClickListener { openDrawer() }
        }, Ui.lp(top = Ui.dp(this, 12f)))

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
        // The search box with a Close button beside it, so All apps can be left without knowing the back gesture.
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        searchRow.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(Ui.button(this, getString(R.string.close)) { closeDrawer() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = Ui.dp(this@HomeActivity, 8f) })
        emptyText = Ui.text(this, 16f, Ui.MUTED).apply { visibility = View.GONE }
        drawer.addView(searchRow, Ui.lp())
        drawer.addView(emptyText, Ui.lp(top = Ui.dp(this, 16f)))
        drawer.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // --------------------------------------------------------------- render

    fun render() {
        if (!::stepsText.isInitialized) return
        renderSetup()
        val hasSensor = StepReader.hasSensor(this)
        val allowed = StepReader.hasPermission(this)
        renderAlarm()
        val day = java.time.LocalDate.now(ZoneId.systemDefault())
        val ledger = store.ledger()
        val today = ledger.steps(day.toString())
        val goal = store.stepGoal
        streakText.visibility = View.GONE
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
                val floors = store.floors()[day.toString()] ?: 0
                // "of 7,000 · 3,500 to go · 2 floors", or "goal reached" once it is.
                val parts = mutableListOf(getString(R.string.steps_goal, number.format(goal)))
                parts += if (Glance.reached(today, goal)) getString(R.string.goal_reached)
                else getString(R.string.steps_to_go, number.format(Glance.stepsLeft(today, goal)))
                if (floors > 0) parts += resources.getQuantityString(R.plurals.floors, floors, floors)
                goalText.text = parts.joinToString(" · ")
                progress.visibility = View.VISIBLE
                progress.fraction = today / goal.toFloat()
                // Shown only when there is a run to show; a missed day just leaves the line out.
                val run = Glance.daysInARow(ledger.days, goal, day)
                if (run >= 2) {
                    streakText.text = getString(R.string.days_in_a_row, run)
                    streakText.visibility = View.VISIBLE
                }
            }
        }
        val rest = Rest.latest(this)
        restText.text = if (rest == null) getString(R.string.rest_none)
        else getString(R.string.rest_line, Fmt.time(this, rest.startMs), Fmt.time(this, rest.endMs), Ui.hoursMinutes(this, rest.minutes))
        bedButton.text = getString(if (BedService.running || store.bedStartMs > 0) R.string.bed_stop else R.string.bed_start)
        renderFavorites()
    }

    /** The next alarm set on the phone, under the date. Reading it needs no permission. */
    private fun renderAlarm() {
        val next = try { getSystemService(AlarmManager::class.java)?.nextAlarmClock } catch (_: RuntimeException) { null }
        if (next == null || next.triggerTime <= System.currentTimeMillis()) { alarmText.visibility = View.GONE; return }
        alarmText.text = getString(R.string.next_alarm, Fmt.dayAndTime(this, next.triggerTime))
        alarmText.visibility = View.VISIBLE
    }

    /** Opens the alarm in the clock app that set it; if that app gave no way in, the phone's list of alarms. */
    private fun openAlarm() {
        try {
            val show = getSystemService(AlarmManager::class.java)?.nextAlarmClock?.showIntent
            if (show != null) {
                if (Build.VERSION.SDK_INT >= 34) {
                    @Suppress("DEPRECATION")
                    val allowed = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    show.send(this, 0, null, null, null, null, allowed.toBundle())
                } else show.send()
                return
            }
        } catch (_: Exception) {
            // The alarm was turned off a moment ago, or its app can't be opened: try the list of alarms instead.
        }
        try { startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) } catch (_: Exception) {}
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
        NoteAsk.result(this, requestCode)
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
            NoteAsk.ask(this)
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
        // Ready to type straight away.
        search.requestFocus()
        search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun closeDrawer() {
        if (drawer.visibility != View.VISIBLE) return
        drawer.visibility = View.GONE
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun launch(app: Apps.App) {
        Apps.open(this, app)
        closeDrawer()
    }

    /** A short word on screen after something was done, so a tap never looks like it did nothing. */
    private fun say(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun appMenu(anchor: View, app: Apps.App) {
        val key = app.key(this)
        val favs = store.favorites()
        val isFav = key in favs
        PopupMenu(this, anchor).apply {
            if (isFav) {
                menu.add(0, 1, 0, R.string.menu_unpin)
                if (HomeApps.canMoveUp(favs, key)) menu.add(0, 2, 1, R.string.menu_move_up)
                if (HomeApps.canMoveDown(favs, key)) menu.add(0, 6, 2, R.string.menu_move_down)
                if (HomeApps.canMoveToTop(favs, key)) menu.add(0, 7, 3, R.string.menu_move_top)
            } else menu.add(0, 3, 0, R.string.menu_pin)
            menu.add(0, 4, 4, R.string.menu_info)
            if (app.user == Process.myUserHandle()) menu.add(0, 5, 5, R.string.menu_uninstall)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> { store.setFavorites(HomeApps.remove(favs, key)); say(getString(R.string.unpinned_done, app.label)) }
                    2 -> store.setFavorites(HomeApps.moveUp(favs, key))
                    6 -> store.setFavorites(HomeApps.moveDown(favs, key))
                    7 -> store.setFavorites(HomeApps.moveToTop(favs, key))
                    3 -> { store.setFavorites(HomeApps.add(favs, key)); say(getString(R.string.pinned_done, app.label)) }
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
            shown = AppSearch.rank(apps, q) { it.label }
            // Nothing found: say so in words, in place of a blank screen.
            val nothing = shown.isEmpty() && q.isNotEmpty()
            if (nothing) emptyText.text = getString(R.string.search_none, q)
            emptyText.visibility = if (nothing) View.VISIBLE else View.GONE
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
