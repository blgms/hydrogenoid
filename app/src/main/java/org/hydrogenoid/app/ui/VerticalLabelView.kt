package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Nom d'instrument orienté verticalement (lu de bas en haut), tronqué si trop long. */
class VerticalLabelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var text: String = ""
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(220, 220, 220)
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize((22 * density).toInt(), widthMeasureSpec),
            resolveSize((120 * density).toInt(), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (text.isEmpty()) return
        val available = height - 8f * density
        var label = text
        // Tronque avec ellipsis si le nom dépasse la hauteur disponible.
        while (label.length > 1 && paint.measureText(label) > available) {
            label = label.dropLast(1)
        }
        if (label != text) label = label.dropLast(1) + "…"
        canvas.save()
        canvas.rotate(-90f, width / 2f, height / 2f)
        val y = height / 2f - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(label, width / 2f, y, paint)
        canvas.restore()
    }
}
