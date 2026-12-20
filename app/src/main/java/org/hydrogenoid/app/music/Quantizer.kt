package org.hydrogenoid.app.music

import kotlin.math.roundToInt

/** Quantization des frappes enregistrées sur la grille du pattern. */
object Quantizer {

    /**
     * Ramène une position de lecture (en étapes, flottant) au multiple de
     * [quantumSteps] le plus proche, replié dans les bornes du pattern.
     */
    fun quantizeStep(positionSteps: Float, totalSteps: Int, quantumSteps: Int): Int {
        if (totalSteps <= 0 || positionSteps <= 0f) return 0
        val quantum = quantumSteps.coerceAtLeast(1)
        val quantized = (positionSteps / quantum).roundToInt() * quantum
        return ((quantized % totalSteps) + totalSteps) % totalSteps
    }
}
