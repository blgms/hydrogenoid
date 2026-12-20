package org.hydrogenoid.app.drumkit

/**
 * Conversion entre le panoramique « position » (-1 = gauche, 0 = centre,
 * +1 = droite) utilisé par l'interface et les gains gauche/droite (pan_L/pan_R)
 * du format Hydrogen, où le centre vaut (1, 1).
 */
object PanMapping {

    fun toGains(pan: Float): Pair<Float, Float> {
        val p = pan.coerceIn(-1f, 1f)
        return if (p < 0f) {
            1f to (1f + p)
        } else {
            (1f - p) to 1f
        }
    }

    fun toPan(panL: Float, panR: Float): Float =
        (panR - panL).coerceIn(-1f, 1f)
}
