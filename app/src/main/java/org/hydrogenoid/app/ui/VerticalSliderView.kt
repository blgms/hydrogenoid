package org.hydrogenoid.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * Slider vertical minimal pour le réglage de vélocité. Le slider Material
 * n'existe qu'horizontalement ; cette vue dessine une piste et un curseur,
 * et aligne les valeurs sur une grille (step).
 */
class VerticalSliderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var value: Float = 0.8f
        private set

    var onValueChange: ((Float) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(90, 90, 90)
        strokeWidth = 6f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 152, 0)
    }
    private val density = resources.displayMetrics.density
    private val thumbRadius = 11f * density

    init {
        isClickable = true
    }

    fun setValue(newValue: Float, notify: Boolean = false) {
        val snapped = ValueSnap.snap(newValue, MIN_VALUE, MAX_VALUE, STEP)
        if (snapped != value) {
            value = snapped
            invalidate()
            if (notify) onValueChange?.invoke(value)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = (48 * density).toInt()
        val desiredHeight = (220 * density).toInt()
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec),
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                updateFromY(event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun updateFromY(y: Float) {
        val trackTop = paddingTop + thumbRadius
        val trackBottom = height - paddingBottom - thumbRadius
        if (trackBottom <= trackTop) return
        val fraction = (1f - (y - trackTop) / (trackBottom - trackTop)).coerceIn(0f, 1f)
        setValue(MIN_VALUE + fraction * (MAX_VALUE - MIN_VALUE), notify = true)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val trackTop = paddingTop + thumbRadius
        val trackBottom = height - paddingBottom - thumbRadius
        canvas.drawLine(centerX, trackTop, centerX, trackBottom, trackPaint)

        val fraction = (value - MIN_VALUE) / (MAX_VALUE - MIN_VALUE)
        val thumbY = trackBottom - fraction * (trackBottom - trackTop)
        canvas.drawCircle(centerX, thumbY, thumbRadius, thumbPaint)
    }

    companion object {
        private const val MIN_VALUE = 0.05f
        private const val MAX_VALUE = 1f
        private const val STEP = 0.05f
    }
}
