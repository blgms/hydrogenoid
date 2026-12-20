package org.hydrogenoid.app.ui

import kotlin.math.roundToInt

/**
 * Aligne une valeur sur la grille d'un Slider Material (valueFrom + n * stepSize).
 * Les sliders refusent les valeurs hors grille ou hors bornes, et les kits
 * Hydrogen contiennent des volumes/panoramiques arbitraires (1.02155, 0.48…).
 */
object ValueSnap {

    fun snap(value: Float, from: Float, to: Float, step: Float): Float {
        if (!value.isFinite()) return from
        val coerced = value.coerceIn(from, to)
        if (step <= 0f) return coerced
        val steps = ((coerced - from) / step).roundToInt()
        return (from + steps * step).coerceIn(from, to)
    }
}
