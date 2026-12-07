package systems.victis.credit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast

/**
 * "Created by Victis Systems": a small, quiet line for the very bottom of an app's home screen.
 * A tap hands https://victis.systems to the phone's browser. Exactly that address: no tracking,
 * no referral tag, no query string. Opening a browser needs no permission, so the app asks for none.
 * The same file is copied unchanged into every Victis app.
 */
object VictisCredit {
    const val URL = "https://victis.systems"
    const val TEXT = "Created by Victis Systems"
    const val DESCRIPTION = "Created by Victis Systems, opens victis.systems in your browser"

    /** Opens victis.systems in the browser, or says so when the phone has none. */
    fun open(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(URL)).addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No browser found", Toast.LENGTH_SHORT).show()
        }
    }

    /** A new line in [color] (the app's muted text colour), [sizeSp] high, centred, ready to add at the bottom. */
    fun line(context: Context, color: Int, sizeSp: Float = 14f): TextView = TextView(context).apply {
        textSize = sizeSp
        setTextColor(color)
        gravity = Gravity.CENTER
        attach(this)
    }

    /** Makes an existing TextView (from a layout) the credit line: words, link look, 48dp touch target, tap. */
    fun attach(view: TextView) {
        view.text = TEXT
        view.contentDescription = DESCRIPTION
        view.paintFlags = view.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        val min = (48 * view.resources.displayMetrics.density).toInt()
        view.minHeight = min
        view.minimumHeight = min
        val pad = (12 * view.resources.displayMetrics.density).toInt()
        view.setPadding(pad, view.paddingTop, pad, view.paddingBottom)
        val ripple = TypedValue()
        if (view.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true) && ripple.resourceId != 0) {
            view.setBackgroundResource(ripple.resourceId)
        }
        view.isClickable = true
        view.isFocusable = true
        view.setOnClickListener { open(view.context) }
    }
}
