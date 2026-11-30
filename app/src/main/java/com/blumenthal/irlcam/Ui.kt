package com.blumenthal.irlcam

import android.content.Context
import android.graphics.Color
import android.view.SurfaceView
import android.view.View
import android.widget.Button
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
