package systems.victis.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import systems.victis.launcher.core.MotionNight

/** Colours, sizes and the two small charts. Text is in Inter (res/font, set in the theme). */
object Ui {
    val TEXT = Color.WHITE
    val MUTED = Color.argb(0xB3, 0xFF, 0xFF, 0xFF)
    val ACCENT = Color.rgb(0x2E, 0xC4, 0xB6) // Victis teal
    val ACCENT_SOFT = Color.argb(0x55, 0x2E, 0xC4, 0xB6)
    val CARD = Color.argb(0xB0, 0x10, 0x14, 0x18)
    val TRACK = Color.argb(0x40, 0xFF, 0xFF, 0xFF)
    val WARM = Color.rgb(0xF2, 0xA6, 0x5A)
    /** About a third black, laid over the wallpaper behind the home screen's words. */
    val SCRIM = Color.argb(0x59, 0x00, 0x00, 0x00)

    fun dp(context: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()

    fun text(context: Context, sizeSp: Float, color: Int = TEXT, bold: Boolean = false): TextView =
        TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD) // Inter Bold from the theme's font family
        }

    fun card(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val pad = dp(context, 16f)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            setColor(CARD)
            cornerRadius = dp(context, 20f).toFloat()
        }
    }

    /** A plain text button at least 48 dp tall, easy to hit. */
    fun button(context: Context, label: String, filled: Boolean = false, onClick: () -> Unit): TextView =
        text(context, 16f, if (filled) Color.BLACK else ACCENT, bold = true).apply {
            text = label
            gravity = Gravity.CENTER
            minHeight = dp(context, 48f)
            val padH = dp(context, 18f)
            setPadding(padH, 0, padH, 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 24f).toFloat()
                if (filled) setColor(ACCENT) else setStroke(dp(context, 1.5f), ACCENT)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun lp(w: Int = LinearLayout.LayoutParams.MATCH_PARENT, h: Int = LinearLayout.LayoutParams.WRAP_CONTENT, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = top }

    fun hoursMinutes(context: Context, minutes: Long): String =
        context.getString(R.string.h_m, minutes / 60, minutes % 60)
}

/** A thin progress bar. */
class ProgressLine(context: Context) : View(context) {
    var fraction = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        paint.color = Ui.TRACK
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, r, r, paint)
        paint.color = Ui.ACCENT
        rect.set(0f, 0f, width * fraction, height.toFloat())
        if (fraction > 0) canvas.drawRoundRect(rect, r, r, paint)
    }
}

/** Day bars, oldest on the left, with a goal line if [goal] > 0. */
class BarsView(context: Context) : View(context) {
    var values: List<Float> = emptyList()
        set(v) { field = v; invalidate() }
    var labels: List<String> = emptyList()
        set(v) { field = v; invalidate() }
    var goal = 0f
        set(v) { field = v; invalidate() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.MUTED
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, context.resources.displayMetrics)
        typeface = context.resources.getFont(R.font.inter)
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val labelH = label.textSize * 1.6f
        val chartH = height - labelH
        val max = maxOf(values.maxOrNull() ?: 0f, goal, 1f)
        val slot = width / values.size.toFloat()
        val w = slot * 0.55f
        val r = Ui.dp(context, 4f).toFloat()
        values.forEachIndexed { i, v ->
            val cx = slot * i + slot / 2
            val h = chartH * (v / max)
            bar.color = if (goal > 0 && v >= goal) Ui.ACCENT else Ui.ACCENT_SOFT
            rect.set(cx - w / 2, chartH - h, cx + w / 2, chartH)
            if (h > 0) canvas.drawRoundRect(rect, r, r, bar)
            labels.getOrNull(i)?.let { canvas.drawText(it, cx, height - label.textSize * 0.3f, label) }
        }
        if (goal > 0) {
            bar.color = Ui.MUTED
            val y = chartH - chartH * (goal / max)
            canvas.drawRect(0f, y - 1, width.toFloat(), y + 1, bar)
        }
    }
}

/** A bed mode night as a strip: dark for still, teal for light, warm for restless. */
class NightView(context: Context) : View(context) {
    var minutes: String = ""
        set(v) { field = v; invalidate() }
    private val paint = Paint()

    override fun onDraw(canvas: Canvas) {
        if (minutes.isEmpty()) return
        val step = width / minutes.length.toFloat()
        minutes.forEachIndexed { i, c ->
            paint.color = when (c) {
                MotionNight.RESTLESS -> Ui.WARM
                MotionNight.LIGHT -> Ui.ACCENT_SOFT
                else -> Ui.TRACK
            }
            val h = when (c) { MotionNight.RESTLESS -> height.toFloat(); MotionNight.LIGHT -> height * 0.6f; else -> height * 0.25f }
            canvas.drawRect(i * step, height - h, (i + 1) * step + 0.5f, height.toFloat(), paint)
        }
    }
}
