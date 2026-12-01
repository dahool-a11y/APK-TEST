package com.blumenthal.irlcam

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.ImageButton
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

val GREEN = Color.rgb(35, 134, 54)
val GREY = Color.rgb(63, 63, 70)
val RED = Color.rgb(207, 34, 46)

fun View.tint(color: Int) {
    if (backgroundTintList?.defaultColor != color) backgroundTintList = ColorStateList.valueOf(color)
}

/** Grün = Funktion ist eingeschaltet. */
fun Button.setActive(active: Boolean) {
    tint(if (active) GREEN else GREY)
    setTextColor(Color.WHITE)
}

/** Knopf mit Symbol, sieht sonst aus wie die Textknöpfe. */
fun Context.iconButton(icon: Int, description: String, action: () -> Unit) =
    ImageButton(this, null, android.R.attr.buttonStyle).apply {
        setImageResource(icon)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER
        setPadding(0, 0, 0, 0)
        minimumWidth = 0
        setOnClickListener { action() }
    }

/** Schmaler Pegelbalken für den Kameraton. */
class LevelBar(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var level: Int? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val radius = height / 2f
        paint.color = Color.rgb(63, 63, 70)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        val value = level ?: return
        paint.color = if (value > 92) Color.rgb(248, 81, 73) else Color.rgb(63, 185, 80)
        canvas.drawRoundRect(0f, 0f, width * value.coerceIn(0, 100) / 100f, height.toFloat(), radius, radius, paint)
    }
}
