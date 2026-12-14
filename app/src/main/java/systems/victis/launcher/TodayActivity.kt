package systems.victis.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import systems.victis.launcher.core.Days
import systems.victis.launcher.core.Glance
import systems.victis.launcher.core.MotionNight
import systems.victis.deleteguard.DeleteGuard
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId

/** Tap the Today card: steps, rest and bed mode in more detail, and the settings. */
class TodayActivity : Activity() {

    companion object {
        private const val REQ_SAVE = 10
        private const val REQ_LOAD = 11
        private const val REQ_HEART = 13
        private const val WORKOUTS_SHOWN = 5
        /** A bed-mode night that started within this long goes at the top of Today. */
        private const val FRESH_NIGHT_MS = 20 * 60 * 60 * 1000L
    }

    private lateinit var store: Store
    private lateinit var column: LinearLayout
    private val number = NumberFormat.getIntegerInstance()
    /** Updated as readings come in, without rebuilding the screen. */
    private var heartLive: TextView? = null
    private var heartWasRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        Guard.setUp(this)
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
    }

    override fun onResume() {
        super.onResume()
        StepReader.readOnce(this) { build() }
        build()
        HeartService.listener = {
            if (HeartService.running != heartWasRunning) build() else heartLive?.text = heartText()
        }
    }

    override fun onPause() {
        HeartService.listener = null
        super.onPause()
    }

    private fun gap() = Ui.dp(this, 16f)

    private fun heading(text: String) = column.addView(Ui.text(this, 14f, Ui.ACCENT, bold = true).apply { this.text = text }, Ui.lp(top = gap() * 2))

    private fun line(text: String, size: Float = 16f, color: Int = Ui.TEXT) =
        column.addView(Ui.text(this, size, color).apply { this.text = text }, Ui.lp(top = Ui.dp(this, 6f)))

    /** One bed-mode night: its length, the minute-by-minute strip, and how settled it was. */
    private fun nightLines(night: Pair<Long, String>) {
        val s = MotionNight.restore(night.first, night.second).summary()
        line(getString(R.string.night_of, Fmt.dayLong(night.first), Ui.hoursMinutes(this, s.totalMinutes.toLong())))
        column.addView(NightView(this).apply { minutes = night.second; contentDescription = getString(R.string.chart_night) }, Ui.lp(h = Ui.dp(this, 48f), top = Ui.dp(this, 8f)))
        line(getString(R.string.night_split, Ui.hoursMinutes(this, s.stillMinutes.toLong()), Ui.hoursMinutes(this, s.lightMinutes.toLong()), Ui.hoursMinutes(this, s.restlessMinutes.toLong())), 14f, Ui.MUTED)
        if (s.settledAfter >= 0) line(getString(R.string.night_settled, s.settledAfter, s.restlessSpells), 14f, Ui.MUTED)
    }

    private fun build() {
        column.removeAllViews()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val ledger = store.ledger()
        val todayKey = Days.key(now, zone)
        val steps = ledger.steps(todayKey)

        // A bed-mode night that just ended is what someone wants to see on waking, so it goes first.
        // Older nights stay in the Bed mode section further down.
        val night = store.nights().lastOrNull()
        val freshNight = night != null && now - night.first < FRESH_NIGHT_MS

        column.addView(Ui.text(this, 28f, bold = true).apply { text = getString(R.string.today) })
        if (freshNight) {
            heading(getString(R.string.bed_mode))
            nightLines(night!!)
            val woke = store.wokeAtMs
            if (store.wokeEarlyMin > 0 && woke >= night.first && woke - night.first < FRESH_NIGHT_MS)
                line(getString(R.string.alarm_woke_early, store.wokeEarlyMin, Fmt.time(this, woke)), 14f, Ui.ACCENT)
        }

        // ---- Steps
        heading(getString(R.string.steps))
        if (!StepReader.hasSensor(this)) line(getString(R.string.no_step_sensor_more), color = Ui.MUTED)
        else if (!StepReader.hasPermission(this)) {
            line(getString(R.string.steps_off_more), color = Ui.MUTED)
            column.addView(Ui.button(this, getString(R.string.setup_steps_button), filled = true) {
                requestPermissions(arrayOf(android.Manifest.permission.ACTIVITY_RECOGNITION), 1)
            }, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = gap()))
        } else {
            line(getString(R.string.steps_count, number.format(steps)), 26f)
            val km = steps * store.strideCm / 100_000.0
            line(getString(R.string.distance, km, km * 0.621371), color = Ui.MUTED)
            if (store.countAllDay) line(getString(R.string.active_minutes, ledger.activeMinutes[todayKey] ?: 0), color = Ui.MUTED)
            val left = Glance.stepsLeft(steps, store.stepGoal)
            line(if (left > 0) getString(R.string.steps_to_go_goal, number.format(left), number.format(store.stepGoal)) else getString(R.string.goal_reached_today), color = Ui.MUTED)
            val run = Glance.daysInARow(ledger.days, store.stepGoal, Days.date(now, zone))
            if (run >= 2) line(getString(R.string.days_in_a_row, run), color = Ui.ACCENT)
            val days = Days.lastDays(now, zone, 7)
            column.addView(BarsView(this).apply {
                values = days.map { ledger.steps(it).toFloat() }
                labels = days.map { Fmt.dayShort(it) }
                goal = store.stepGoal.toFloat()
                contentDescription = getString(R.string.chart_steps, days.joinToString(", ") { number.format(ledger.steps(it)) })
            }, Ui.lp(h = Ui.dp(this, 140f), top = gap()))
            val week = days.sumOf { ledger.steps(it) }
            line(getString(R.string.week_avg, number.format(week / 7)), color = Ui.MUTED)
        }

        // Floors come from the barometer, counted with all-day counting.
        if (Floors.hasBarometer(this)) {
            if (store.countAllDay) {
                val floors = store.floors()
                line(resources.getQuantityString(R.plurals.floors_today, floors[todayKey] ?: 0, floors[todayKey] ?: 0), 20f)
                val days = Days.lastDays(now, zone, 7)
                column.addView(BarsView(this).apply {
                    values = days.map { (floors[it] ?: 0).toFloat() }
                    labels = days.map { Fmt.dayShort(it) }
                    contentDescription = getString(R.string.chart_floors, days.joinToString(", ") { number.format(floors[it] ?: 0) })
                }, Ui.lp(h = Ui.dp(this, 90f), top = gap()))
            } else line(getString(R.string.floors_off), 14f, Ui.MUTED)
        }

        // ---- Rest
        heading(getString(R.string.rest))
        val rest = Rest.latest(this, now)
        if (rest == null) line(getString(R.string.rest_none), color = Ui.MUTED)
        else {
            line(getString(R.string.rest_line, Fmt.time(this, rest.startMs), Fmt.time(this, rest.endMs), Ui.hoursMinutes(this, rest.minutes)), 20f)
            if (rest.briefWakes > 0) line(resources.getQuantityString(R.plurals.brief_wakes, rest.briefWakes, rest.briefWakes), color = Ui.MUTED)
            line(getString(if (rest.edited) R.string.rest_you_set else R.string.rest_estimated), 14f, Ui.MUTED)
            column.addView(Ui.button(this, getString(R.string.rest_fix)) { fixRest(rest.startMs, rest.endMs) },
                Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 10f)))
        }
        val restDays = Days.lastDays(now, zone, 7)
        val rests = store.rests()
        val restMinutes = restDays.map { d -> rests.filter { Days.key(it.endMs, zone) == d }.sumOf { (it.endMs - it.startMs) / 60_000 } }
        column.addView(BarsView(this).apply {
            values = restMinutes.map { it / 60f }
            labels = restDays.map { Fmt.dayShort(it) }
            contentDescription = getString(R.string.chart_rest, restMinutes.joinToString(", ") { Ui.hoursMinutes(this@TodayActivity, it) })
        }, Ui.lp(h = Ui.dp(this, 110f), top = gap()))
        if (!Rest.hasUsageAccess(this)) {
            line(getString(R.string.usage_explain), 14f, Ui.MUTED)
            column.addView(Ui.button(this, getString(R.string.usage_button)) {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 10f)))
        }

        // ---- Bed mode
        heading(getString(R.string.bed_mode))
        line(getString(R.string.bed_explain), 14f, Ui.MUTED)
        if (night != null && !freshNight) nightLines(night)
        val bedOn = BedService.running || store.bedStartMs > 0
        if (bedOn && store.smartAlarm && store.alarmAtMs > 0)
            line(getString(R.string.alarm_set_for, Fmt.time(this, store.alarmAtMs)), 16f, Ui.ACCENT)
        if (bedOn && store.bedAuto) line(getString(R.string.bed_started_auto), 14f, Ui.MUTED)
        switchSetting(getString(R.string.smart_alarm_setting), getString(R.string.smart_alarm_explain), store.smartAlarm) { on ->
            store.smartAlarm = on
            if (on) askNotifications()
            if (BedService.running) BedService.send(this, BedService.ACTION_RESCHEDULE)
            build()
        }
        if (store.smartAlarm) {
            column.addView(Ui.button(this, getString(R.string.wake_at, clock(store.wakeHour, store.wakeMinute))) {
                TimePickerDialog(this, { _, h, m ->
                    store.wakeHour = h; store.wakeMinute = m
                    if (BedService.running) { store.alarmAtMs = 0; BedService.send(this, BedService.ACTION_RESCHEDULE) }
                    build()
                }, store.wakeHour, store.wakeMinute, DateFormat.is24HourFormat(this)).apply { setTitle(R.string.wake_title) }.show()
            }, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 8f)))
            numberSetting(getString(R.string.alarm_window_setting), store.alarmWindowMin) {
                store.alarmWindowMin = it
                if (BedService.running) BedService.send(this, BedService.ACTION_RESCHEDULE)
                store.alarmWindowMin
            }
        }
        switchSetting(getString(R.string.auto_bed_setting), getString(R.string.auto_bed_explain), store.autoBed) { on ->
            store.autoBed = on
            if (on) { askNotifications(); AutoBedCheck.arm(this) } else AutoBedCheck.disarm(this)
            build()
        }
        if (store.autoBed) {
            column.addView(Ui.button(this, getString(R.string.auto_hours, hourText(store.autoFromHour), hourText(store.autoToHour))) {
                // Whole hours only, so the choice is a list of hours: a clock would let minutes be picked and then drop them.
                pickHour(getString(R.string.auto_from_title), store.autoFromHour) { fh ->
                    pickHour(getString(R.string.auto_to_title), store.autoToHour) { th ->
                        store.autoFromHour = fh; store.autoToHour = th
                        AutoBedCheck.arm(this)
                        build()
                    }
                }
            }, Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 8f)))
        }

        // ---- Heart rate
        heartSection()

        // ---- Settings
        heading(getString(R.string.settings))
        numberSetting(getString(R.string.goal_setting), store.stepGoal) { store.stepGoal = it; store.stepGoal }
        numberSetting(getString(R.string.stride_setting), store.strideCm) { store.strideCm = it; store.strideCm }
        switchSetting(getString(R.string.all_day_setting), getString(R.string.all_day_explain), store.countAllDay) { on ->
            store.countAllDay = on
            if (on) { askNotifications(); StepService.start(this) } else { StepService.stop(this); store.moveReminders = false }
            build()
        }
        if (store.countAllDay) {
            switchSetting(getString(R.string.move_setting), getString(R.string.move_explain, hourText(store.remindFromHour), hourText(store.remindToHour)), store.moveReminders) { on ->
                store.moveReminders = on
                if (on) askNotifications()
            }
        }

        // ---- Your data
        heading(getString(R.string.your_data))
        line(getString(R.string.privacy_line), 14f, Ui.MUTED)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Ui.button(this, getString(R.string.backup_save)) { saveBackup() })
        row.addView(Ui.button(this, getString(R.string.backup_load)) { loadBackup() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap() })
        column.addView(row, Ui.lp(top = gap()))
        line(getString(R.string.sensors_hint), 14f, Ui.MUTED)
        line(getString(R.string.report_bug_line), 14f, Ui.MUTED)
        column.addView(Ui.button(this, getString(R.string.report_bug)) { systems.victis.reportbug.BugReport.open(this) }, Ui.lp(top = gap()))
        // Victis link: other Victis apps on this phone (Victis Analyze) may read the sensor readings. On until turned off.
        switchSetting(getString(R.string.link_share), getString(R.string.link_explain), LinkShare.on(this)) { on -> LinkShare.setOn(this, on) }
        line(getString(R.string.delete_protection_line), 14f, Ui.MUTED)
        val guardRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        guardRow.addView(Ui.button(this, getString(R.string.delete_protection)) { DeleteGuard.openSettings(this) })
        // A number box still focused would save its old value over what Bring back puts back when the screen is rebuilt.
        guardRow.addView(Ui.button(this, getString(R.string.recently_deleted)) { currentFocus?.clearFocus(); DeleteGuard.openTrash(this) { if (!isFinishing) build() } },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap() })
        column.addView(guardRow, Ui.lp(top = gap()))
        // "Created by Victis Systems", small and quiet at the very bottom of Today (the home screen and its All apps
        // stay as they are); a tap opens victis.systems.
        column.addView(systems.victis.credit.VictisCredit.line(this, Ui.MUTED), Ui.lp(top = gap()))
    }

    private fun clock(h: Int, m: Int): String = Fmt.time(this, java.time.LocalDate.now().atTime(h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())

    private fun heartText(): String = when {
        HeartService.state == HeartService.Companion.State.NOT_A_STRAP -> getString(R.string.heart_not_strap)
        HeartService.latest > 0 -> getString(R.string.heart_bpm, HeartService.latest)
        HeartService.state == HeartService.Companion.State.CONNECTED -> getString(R.string.heart_waiting)
        else -> getString(R.string.heart_connecting, store.heartName.ifEmpty { getString(R.string.heart_strap) })
    }

    private fun heartSection() {
        heading(getString(R.string.heart))
        heartLive = null
        heartWasRunning = HeartService.running
        if (!HeartService.hasBluetoothLe(this)) { line(getString(R.string.heart_no_ble), 14f, Ui.MUTED); return }
        if (HeartService.running) {
            heartLive = Ui.text(this, 26f).apply { text = heartText() }
            column.addView(heartLive, Ui.lp(top = Ui.dp(this, 6f)))
            column.addView(Ui.button(this, getString(R.string.heart_stop), filled = true) { HeartService.stop(this); build() },
                Ui.lp(LinearLayout.LayoutParams.WRAP_CONTENT, top = Ui.dp(this, 10f)))
        } else {
            line(getString(R.string.heart_explain), 14f, Ui.MUTED)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            if (store.heartDevice.isNotEmpty()) {
                line(getString(R.string.heart_your_strap, store.heartName.ifEmpty { store.heartDevice }))
                row.addView(Ui.button(this, getString(R.string.heart_start), filled = true) { startWorkout() })
                row.addView(Ui.button(this, getString(R.string.heart_change)) { connectStrap() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap() })
            } else row.addView(Ui.button(this, getString(R.string.heart_connect)) { connectStrap() })
            column.addView(row, Ui.lp(top = Ui.dp(this, 10f)))
        }
        val workouts = store.workouts().takeLast(WORKOUTS_SHOWN).reversed()
        for (w in workouts) line(getString(R.string.heart_workout, Fmt.dayShort(Days.key(w.startMs, ZoneId.systemDefault())), Fmt.time(this, w.startMs), w.minutes, w.average, w.max), 14f, Ui.MUTED)
    }

    /** Nearby devices is asked for only here, when someone chooses to connect a strap. */
    private fun connectStrap() {
        if (!HeartService.hasPermission(this)) { requestPermissions(HeartService.permissions(), REQ_HEART); return }
        HeartPicker(this) { device ->
            store.heartDevice = device.address
            store.heartName = try { device.name ?: "" } catch (_: SecurityException) { "" }
            build()
        }.show()
    }

    private fun startWorkout() {
        if (!HeartService.hasPermission(this)) { requestPermissions(HeartService.permissions(), REQ_HEART); return }
        askNotifications()
        HeartService.start(this, store.heartDevice)
        build()
    }

    private fun hourText(h: Int): String = Fmt.time(this, java.time.LocalDate.now().atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())

    /** A list of the 24 hours, in the phone's own 12- or 24-hour style. */
    private fun pickHour(title: String, current: Int, picked: (Int) -> Unit) {
        val hours = Array<CharSequence>(24) { hourText(it) }
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(hours, current) { dialog, hour -> dialog.dismiss(); picked(hour) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * A number with its name beside it. [save] keeps the number and answers with what was really kept: a number
     * outside what the setting allows is moved to the nearest one that is, and the box and a short message show it.
     */
    private fun numberSetting(label: String, value: Int, save: (Int) -> Int) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val name = Ui.text(this, 16f).apply { text = label }
        row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val keep = { box: EditText ->
            val typed = box.text.toString().toIntOrNull()
            if (typed != null) {
                val kept = save(typed)
                if (kept != typed) {
                    box.setText(kept.toString())
                    if (box.isAttachedToWindow) Toast.makeText(this, getString(R.string.number_nearest, label, number.format(kept)), Toast.LENGTH_LONG).show()
                }
            }
        }
        val edit = EditText(this).apply {
            id = View.generateViewId()
            setText(value.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Ui.TEXT)
            textSize = 16f
            minWidth = Ui.dp(this@TodayActivity, 96f)
            minHeight = Ui.dp(this@TodayActivity, 48f)
            setOnFocusChangeListener { v, has -> if (!has) keep(v as EditText) }
            setOnEditorActionListener { v, _, _ -> keep(v as EditText); v.clearFocus(); false }
        }
        // Screen readers read the name out with the box; a bare number box says nothing about what it is.
        name.labelFor = edit.id
        row.addView(edit)
        column.addView(row, Ui.lp(top = Ui.dp(this, 8f)))
    }

    private fun switchSetting(label: String, explain: String, on: Boolean, change: (Boolean) -> Unit) {
        column.addView(Switch(this).apply {
            text = label
            textSize = 16f
            setTextColor(Ui.TEXT)
            isChecked = on
            minHeight = Ui.dp(this@TodayActivity, 48f)
            setOnCheckedChangeListener { _, checked -> change(checked) }
        }, Ui.lp(top = Ui.dp(this, 8f)))
        line(explain, 14f, Ui.MUTED)
    }

    private fun askNotifications() {
        NoteAsk.ask(this)
    }

    /** Lets the person set the start and end of the last rest. */
    private fun fixRest(startMs: Long, endMs: Long) {
        val zone = ZoneId.systemDefault()
        val is24 = DateFormat.is24HourFormat(this)
        val start = Instant.ofEpochMilli(startMs).atZone(zone)
        val end = Instant.ofEpochMilli(endMs).atZone(zone)
        TimePickerDialog(this, { _, sh, sm ->
            TimePickerDialog(this, { _, eh, em ->
                var newEnd = end.withHour(eh).withMinute(em)
                var newStart = end.withHour(sh).withMinute(sm)
                // A start later than the end means the rest began the day before.
                if (!newStart.isBefore(newEnd)) newStart = newStart.minusDays(1)
                if (newEnd.toInstant().toEpochMilli() > System.currentTimeMillis()) newEnd = newEnd.minusDays(1).also { newStart = newStart.minusDays(1) }
                store.saveRest(newStart.toInstant().toEpochMilli(), newEnd.toInstant().toEpochMilli(), edited = true)
                build()
            }, end.hour, end.minute, is24).apply { setTitle(R.string.rest_woke) }.show()
        }, start.hour, start.minute, is24).apply { setTitle(R.string.rest_lay_down) }.show()
    }

    private fun saveBackup() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "victis-launcher-backup-${Days.key(System.currentTimeMillis(), ZoneId.systemDefault())}.txt")
        }, REQ_SAVE)
    }

    private fun loadBackup() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
        }, REQ_LOAD)
    }

    @Deprecated("Framework callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_LOAD) { loadBackupFrom(uri); return }
        val ok = try {
            when (requestCode) {
                REQ_SAVE -> contentResolver.openOutputStream(uri, "wt")?.use { Backup.write(store, it) } != null
                REQ_LOAD -> contentResolver.openInputStream(uri)?.use { Backup.read(store, it) } == true
                else -> return
            }
        } catch (_: Exception) { false }
        Toast.makeText(this, if (ok) R.string.backup_saved else R.string.backup_failed, Toast.LENGTH_LONG).show()
        build()
    }

    /**
     * Loading a backup replaces everything here. The file is checked first; then the delete PIN (when one is set),
     * then a copy of everything in Recently deleted, then the load. If the copy can't be kept, nothing is loaded.
     */
    private fun loadBackupFrom(uri: Uri) {
        val bytes = try { contentResolver.openInputStream(uri)?.use { Backup.readLimited(it) } } catch (_: Exception) { null }
        if (bytes == null || Backup.parse(bytes) == null) {
            Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show(); build(); return
        }
        // A number box still focused would save its old value over the loaded one when the screen is rebuilt: let it
        // save now, before the load (it gets focus back when the PIN sheet closes).
        currentFocus?.clearFocus()
        val load = {
            currentFocus?.clearFocus()
            column.removeAllViews()
            val ok = try { Backup.read(store, bytes.inputStream()) } catch (_: Exception) { false }
            Toast.makeText(this, if (ok) R.string.backup_loaded else R.string.backup_failed, Toast.LENGTH_LONG).show()
            build()
        }
        if (store.prefs.all.isEmpty()) { load(); return }
        DeleteGuard.allow(this, getString(R.string.guard_what_load)) { allowed ->
            if (!allowed) return@allow
            try { DeleteGuard.keep(this, "everything", Guard.label(getString(R.string.guard_before_load)), Guard.copy(store)) }
            catch (e: java.io.IOException) { Toast.makeText(this, e.message, Toast.LENGTH_LONG).show(); return@allow }
            load()
        }
    }

    @Deprecated("Framework callback")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        build()
        NoteAsk.result(this, requestCode)
        if (requestCode == REQ_HEART && HeartService.hasPermission(this)) connectStrap()
    }
}
