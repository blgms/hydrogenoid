package org.hydrogenoid.app.drumkit

data class DrumkitLayer(
    val filename: String,
    val minVelocity: Float,
    val maxVelocity: Float,
    val gain: Float,
)

data class DrumkitInstrument(
    val id: Int,
    val name: String,
    val volume: Float,
    val panL: Float,
    val panR: Float,
    val gain: Float,
    val isMuted: Boolean,
    val applyVelocity: Boolean,
    val layers: List<DrumkitLayer>,
)

data class Drumkit(
    val name: String,
    val author: String,
    val license: String,
    val instruments: List<DrumkitInstrument>,
)
