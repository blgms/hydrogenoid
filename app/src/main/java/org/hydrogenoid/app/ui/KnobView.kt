package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bouton rotatif « potentiomètre » pour le panoramique (-1..1).
 * Glissement vertical pour tourner ; double-clic non géré (v1).
 */
class KnobView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var value: Float = 0f
        private set

    var onValueChange: ((Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(45, 45, 45)
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 120, 120)
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 152, 0)
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
    }

    private var lastY = 0f

    init {
        isClickable = true
    }

    fun setValue(newValue: Float, notify: Boolean = false) {
        val coerced = newValue.coerceIn(-1f, 1f)
        if (coerced != value) {
            value = coerced
            invalidate()
            if (notify) onValueChange?.invoke(value)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (52 * density).toInt()
        setMeasuredDimension(
            resolveSize(desired, widthMeasureSpec),
            resolveSize(desired, heightMeasureSpec),
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastY = event.y
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = lastY - event.y
                lastY = event.y
                // Pleine course sur environ 150 dp de glissement.
                setValue(value + dy / (150f * density) * 2f, notify = true)
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) / 2f - 4f * density
        canvas.drawCircle(cx, cy, radius, circlePaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)

        // Aiguille : -135° (gauche) à +135° (droite), 0 = haut.
        val angle = Math.toRadians((value * 135f - 90).toDouble())
        val startX = cx + (radius * 0.25f * cos(angle)).toFloat()
        val startY = cy + (radius * 0.25f * sin(angle)).toFloat()
        val endX = cx + (radius * 0.85f * cos(angle)).toFloat()
        val endY = cy + (radius * 0.85f * sin(angle)).toFloat()
        canvas.drawLine(startX, startY, endX, endY, pointerPaint)
    }
}
