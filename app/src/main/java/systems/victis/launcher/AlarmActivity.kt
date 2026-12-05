package systems.victis.launcher

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextClock
import java.lang.ref.WeakReference

/** The smart alarm's screen: shows over the lock screen with I'm up and Snooze. */
class AlarmActivity : Activity() {

    companion object {
        private var ref: WeakReference<AlarmActivity>? = null
        fun close() { ref?.get()?.finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        ref = WeakReference(this)
        val pad = Ui.dp(this, 24f)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(0x06, 0x08, 0x0A))
            setPadding(pad, pad, pad, pad)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(pad, pad + bars.top, pad, pad + bars.bottom)
                insets
            }
        }
        column.addView(TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            textSize = 72f; setTextColor(Ui.TEXT); gravity = Gravity.CENTER
        })
        column.addView(Ui.text(this, 26f, bold = true).apply { text = getString(R.string.alarm_title); gravity = Gravity.CENTER },
            Ui.lp(top = Ui.dp(this, 12f)))
        val store = Store(this)
        if (store.wokeEarlyMin > 0) {
            column.addView(Ui.text(this, 16f, Ui.MUTED).apply {
                text = getString(R.string.alarm_early, store.wokeEarlyMin); gravity = Gravity.CENTER
            }, Ui.lp(top = Ui.dp(this, 8f)))
        }
        column.addView(Ui.button(this, getString(R.string.bed_stop), filled = true) {
            BedService.stop(this); finish()
        }, Ui.lp(top = Ui.dp(this, 40f)))
        column.addView(Ui.button(this, getString(R.string.alarm_snooze)) {
            BedService.send(this, Alarms.ACTION_SNOOZE); finish()
        }, Ui.lp(top = Ui.dp(this, 16f)))
        setContentView(column)
    }

    override fun onDestroy() {
        if (ref?.get() === this) ref = null
        super.onDestroy()
    }
}
