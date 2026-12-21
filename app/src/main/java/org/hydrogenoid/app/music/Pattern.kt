package org.hydrogenoid.app.music

/**
 * Pattern rythmique : une grille d'étapes (doubles-croches) par instrument.
 *
 * La signature rythmique détermine le nombre d'étapes par mesure :
 * stepsPerBar = numerator * (16 / denominator). Exemple : 4/4 → 16 étapes,
 * 3/4 → 12, 6/8 → 12, 7/16 → 7. La longueur du pattern s'exprime en mesures.
 *
 * Les vélocités sont stockées par étape puis par index d'instrument
 * (0 = note absente). La grille est reconstruite à la taille nécessaire
 * lorsqu'on change de signature ou de nombre de mesures, en conservant les
 * notes qui restent dans les nouvelles bornes.
 */
class Pattern(instrumentIds: List<Int>) {

    var name: String? = null
        private set

    var numerator: Int = 4
        private set
    var denominator: Int = 4
        private set
    var bars: Int = 1
        private set

    /** Ids natifs des instruments, par position dans la grille. */
    var instrumentIds: List<Int> = instrumentIds
        private set

    private var grid: Array<FloatArray> = Array(totalSteps) { FloatArray(instrumentIds.size) }

    val stepsPerBar: Int
        get() = numerator * (STEPS_PER_WHOLE_NOTE / denominator)

    val totalSteps: Int
        get() = stepsPerBar * bars

    init {
        require(instrumentIds.size <= MAX_INSTRUMENTS) { "Trop d'instruments" }
        require(totalSteps <= MAX_STEPS) { "Pattern trop long" }
    }

    fun rename(value: String) {
        val trimmed = value.trim().take(MAX_NAME_LENGTH)
        name = trimmed.takeIf { it.isNotEmpty() }
    }

    fun setTimeSignature(numerator: Int, denominator: Int, bars: Int) {
        require(numerator in 1..MAX_NUMERATOR) { "Numérateur invalide : $numerator" }
        require(denominator in ALLOWED_DENOMINATORS) { "Dénominateur invalide : $denominator" }
        require(bars in 1..MAX_BARS) { "Nombre de mesures invalide : $bars" }
        val newTotalSteps = numerator * (STEPS_PER_WHOLE_NOTE / denominator) * bars
        require(newTotalSteps <= MAX_STEPS) { "Pattern trop long : $newTotalSteps étapes" }

        val newGrid = Array(newTotalSteps) { FloatArray(instrumentIds.size) }
        for (step in 0 until minOf(totalSteps, newTotalSteps)) {
            grid[step].copyInto(newGrid[step])
        }
        this.numerator = numerator
        this.denominator = denominator
        this.bars = bars
        grid = newGrid
    }

    fun getVelocity(step: Int, instrumentIndex: Int): Float {
        if (step !in 0 until totalSteps || instrumentIndex !in instrumentIds.indices) return 0f
        return grid[step][instrumentIndex]
    }

    /** velocity <= 0 efface la note. */
    fun setVelocity(step: Int, instrumentIndex: Int, velocity: Float) {
        require(step in 0 until totalSteps) { "Étape invalide : $step" }
        require(instrumentIndex in instrumentIds.indices) { "Instrument invalide : $instrumentIndex" }
        grid[step][instrumentIndex] = velocity.coerceIn(0f, 1f)
    }

    fun clear() {
        for (step in grid.indices) {
            grid[step].fill(0f)
        }
    }

    fun isEmpty(): Boolean {
        for (step in grid.indices) {
            for (velocity in grid[step]) {
                if (velocity > 0f) return false
            }
        }
        return true
    }

    /**
     * Change le kit sous-jacent en conservant les notes : comme dans Hydrogen,
     * une note est attachée à la POSITION de l'instrument, pas à son identité.
     * Changer de kit change les sons, pas le rythme. Les colonnes au-delà du
     * nouveau nombre d'instruments sont tronquées.
     */
    fun setInstrumentIds(newIds: List<Int>) {
        require(newIds.size <= MAX_INSTRUMENTS) { "Trop d'instruments" }
        if (newIds == instrumentIds) return
        val oldSize = instrumentIds.size
        val newSize = newIds.size
        if (newSize != oldSize) {
            grid = Array(totalSteps) { step ->
                FloatArray(newSize).also { row ->
                    grid[step].copyInto(row, endIndex = minOf(oldSize, newSize))
                }
            }
        }
        instrumentIds = newIds
    }

    /** Itère sur les notes actives : (étape, index instrument, vélocité). */
    fun forEachNote(action: (step: Int, instrumentIndex: Int, velocity: Float) -> Unit) {
        for (step in 0 until totalSteps) {
            for (index in instrumentIds.indices) {
                val velocity = grid[step][index]
                if (velocity > 0f) action(step, index, velocity)
            }
        }
    }

    companion object {
        const val STEPS_PER_WHOLE_NOTE = 16
        const val MAX_NUMERATOR = 12
        val ALLOWED_DENOMINATORS = listOf(4, 8, 16)
        const val MAX_BARS = 4
        const val MAX_STEPS = 256
        const val MAX_INSTRUMENTS = 32
        const val MAX_NAME_LENGTH = 32
        const val DEFAULT_VELOCITY = 0.8f
    }
}
