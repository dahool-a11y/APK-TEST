package com.blumenthal.irlcam

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.label(text: String, size: Float = 14f, color: Int = Color.WHITE) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(color)
}

fun Context.button(text: String, action: () -> Unit) = Button(this).apply {
    this.text = text
    isAllCaps = false
    textSize = 14f
    setTextColor(Color.WHITE)
    stateListAnimator = null
    background = rounded(Color.WHITE, 12)
    backgroundTintList = ColorStateList.valueOf(GREY)
    foreground = ripple(12)
    minHeight = dp(44)
    minimumHeight = dp(44)
    minWidth = 0
    minimumWidth = 0
    setPadding(dp(16), 0, dp(16), 0)
    setOnClickListener { action() }
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun row(context: Context, vararg views: View) = LinearLayout(context).apply {
    views.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
}

/** Vorschau immer im Verhältnis 16:9, mittig eingepasst. */
class PreviewView(context: Context) : SurfaceView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var width = MeasureSpec.getSize(widthMeasureSpec)
        var height = MeasureSpec.getSize(heightMeasureSpec)
        if (width * 9 > height * 16) width = height * 16 / 9 else height = width * 9 / 16
        setMeasuredDimension(width, height)
    }
}

val BG = Color.rgb(14, 14, 16)
val SURFACE = Color.rgb(24, 24, 27)
val SURFACE2 = Color.rgb(39, 39, 43)
val ACCENT = Color.rgb(145, 71, 255)
val ACCENT_LIGHT = Color.rgb(185, 148, 255)
val MUTED = Color.rgb(161, 161, 170)
val GREEN = Color.rgb(35, 134, 54)
val GREY = Color.rgb(52, 52, 58)
val RED = Color.rgb(207, 34, 46)

fun Context.rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radiusDp).toFloat()
}

fun oval(color: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
}

/** Heller Druckeffekt, auf Wunsch rund. */
fun Context.ripple(radiusDp: Int, oval: Boolean = false): Drawable {
    val mask = GradientDrawable().apply {
        setColor(Color.WHITE)
        if (oval) shape = GradientDrawable.OVAL else cornerRadius = dp(radiusDp).toFloat()
    }
    return RippleDrawable(ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), null, mask)
}

fun View.tint(color: Int) {
    if (backgroundTintList?.defaultColor != color) backgroundTintList = ColorStateList.valueOf(color)
}

/** Grün = Funktion ist eingeschaltet. */
fun Button.setActive(active: Boolean) {
    tint(if (active) GREEN else GREY)
}

/** Runder Symbolknopf mit kleiner Beschriftung; die Farbe zeigt den Zustand. */
class ToolButton(
    context: Context,
    icon: Int,
    caption: String,
    description: String,
    action: () -> Unit
) : LinearLayout(context) {
    private val image = ImageView(context)
    private var currentIcon = icon

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        contentDescription = description
        isClickable = true
        val pad = context.dp(12)
        image.setImageResource(icon)
        image.scaleType = ImageView.ScaleType.CENTER_INSIDE
        image.setPadding(pad, pad, pad, pad)
        image.background = oval(Color.WHITE)
        image.backgroundTintList = ColorStateList.valueOf(GREY)
        image.foreground = context.ripple(24, oval = true)
        image.isDuplicateParentStateEnabled = true
        addView(image, LayoutParams(context.dp(48), context.dp(48)))
        addView(TextView(context).apply {
            text = caption
            textSize = 10.5f
            gravity = Gravity.CENTER
            setTextColor(MUTED)
            setPadding(0, context.dp(3), 0, 0)
        }, LayoutParams(-2, -2))
        setOnClickListener { action() }
    }

    fun set(color: Int, icon: Int = currentIcon) {
        image.tint(color)
        if (icon != currentIcon) {
            currentIcon = icon
            image.setImageResource(icon)
        }
    }
}

/** Schmaler Pegelbalken für den Kameraton. */
class LevelBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var level: Int? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = GREY
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        val value = level ?: return
        paint.color = if (value > 92) Color.rgb(248, 81, 73) else Color.rgb(63, 185, 80)
        canvas.drawRoundRect(0f, 0f, width * value.coerceIn(0, 100) / 100f, height.toFloat(), radius, radius, paint)
    }
}
