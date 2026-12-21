package org.hydrogenoid.app.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/** Conteneur dont la hauteur suit toujours la largeur (pads carrés). */
class SquareFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }
}
