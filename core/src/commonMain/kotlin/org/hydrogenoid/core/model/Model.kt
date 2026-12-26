package org.hydrogenoid.core.model

/**
 * Modèle de données de Hydrogenoid, calqué sur celui d'Hydrogen 1.2.
 *
 * Toutes les classes sont immuables : chaque édition produit une nouvelle
 * valeur, ce qui simplifie l'annuler/rétablir et l'affichage Compose.
 * Résolution temporelle d'Hydrogen : 48 ticks par noire (192 pour une mesure 4/4).
 */
const val TICKS_PER_QUARTER = 48
const val TICKS_PER_BAR = 192
const val MAX_INSTRUMENTS = 128

enum class SampleSelection { VELOCITY, ROUND_ROBIN, RANDOM }

/** Infos d'édition d'échantillon d'Hydrogen, conservées pour l'aller-retour .h2song. */
data class SampleEdit(
    val isModified: Boolean = false,
    val mode: String = "forward",
    val startFrame: Int = 0,
    val loopFrame: Int = 0,
    val loops: Int = 0,
    val endFrame: Int = 0,
    val useRubber: Int = 0,
    val rubberDivider: Float = 1f,
    val rubberCSettings: Int = 4,
    val rubberPitch: Float = 1f,
    val volumeEnvelope: List<Pair<Int, Int>> = emptyList(),
    val panEnvelope: List<Pair<Int, Int>> = emptyList(),
)

data class Layer(
    /** Nom du fichier tel qu'écrit dans le XML : relatif au dossier du kit, ou absolu. */
    val filename: String,
    val minVelocity: Float = 0f,
    val maxVelocity: Float = 1f,
    val gain: Float = 1f,
    val pitch: Float = 0f,
    val sampleEdit: SampleEdit? = null,
)

data class InstrumentComponent(
    val componentId: Int = 0,
    val gain: Float = 1f,
    val layers: List<Layer> = emptyList(),
)

data class DrumkitComponent(
    val id: Int = 0,
    val name: String = "Main",
    val volume: Float = 1f,
)

/** Compresseur d'insert de la tranche de mixage (extension Hydrogenoid). */
data class CompressorSettings(
    val enabled: Boolean = false,
    val thresholdDb: Float = -18f,
    val ratio: Float = 4f,
    val attackMs: Float = 10f,
    val releaseMs: Float = 120f,
    val kneeDb: Float = 6f,
    val makeupDb: Float = 0f,
)

/** Réverb d'insert de la tranche de mixage (extension Hydrogenoid). */
data class ReverbSettings(
    val enabled: Boolean = false,
    val roomSize: Float = 0.5f,
    val damping: Float = 0.5f,
    val wet: Float = 0.25f,
    val dry: Float = 1f,
    val width: Float = 1f,
    val preDelayMs: Float = 0f,
)

data class Instrument(
    val id: Int,
    val name: String,
    val volume: Float = 1f,
    /** Panoramique -1 (gauche) … +1 (droite), format Hydrogen 1.2. */
    val pan: Float = 0f,
    val gain: Float = 1f,
    val isMuted: Boolean = false,
    val isSoloed: Boolean = false,
    val applyVelocity: Boolean = true,
    val filterActive: Boolean = false,
    val filterCutoff: Float = 1f,
    val filterResonance: Float = 0f,
    val pitchOffset: Float = 0f,
    val randomPitchFactor: Float = 0f,
    /** Enveloppe ADSR en trames d'échantillon (unités Hydrogen). */
    val attack: Int = 0,
    val decay: Int = 0,
    val sustain: Float = 1f,
    val release: Int = 1000,
    val muteGroup: Int = -1,
    val midiOutChannel: Int = -1,
    val midiOutNote: Int = 36,
    val isStopNote: Boolean = false,
    val sampleSelection: SampleSelection = SampleSelection.VELOCITY,
    val hihatGroup: Int = -1,
    val lowerCc: Int = 0,
    val higherCc: Int = 127,
    val fxLevels: List<Float> = listOf(0f, 0f, 0f, 0f),
    val components: List<InstrumentComponent> = emptyList(),
    /** Kit d'origine (chansons) : nom et chemin. */
    val drumkitName: String = "",
    val drumkitPath: String = "",
    /** Type d'instrument d'Hydrogen 2.0 (« Kick », « Snare »…), facultatif. */
    val type: String = "",
    val compressor: CompressorSettings = CompressorSettings(),
    val reverb: ReverbSettings = ReverbSettings(),
) {
    val layerCount: Int get() = components.sumOf { it.layers.size }
}

data class Drumkit(
    val name: String,
    val author: String = "",
    val info: String = "",
    val license: String = "",
    val image: String = "",
    val imageLicense: String = "",
    val components: List<DrumkitComponent> = listOf(DrumkitComponent()),
    val instruments: List<Instrument> = emptyList(),
    /** Dossier du kit sur le disque (où se trouvent les échantillons). */
    val directory: String = "",
)

data class Note(
    /** Position en ticks dans le pattern. */
    val position: Int,
    val instrumentId: Int,
    val velocity: Float = 0.8f,
    val pan: Float = 0f,
    /** -1 (en avance) … +1 (en retard), soit ±5 ticks. */
    val leadLag: Float = 0f,
    /** Hauteur fine en demi-tons (en plus de key/octave). */
    val pitch: Float = 0f,
    /** 0 = C … 11 = B. */
    val key: Int = 0,
    /** -3 … +3. */
    val octave: Int = 0,
    /** Longueur en ticks, -1 = l'échantillon entier. */
    val length: Int = -1,
    val noteOff: Boolean = false,
    val probability: Float = 1f,
) {
    /** Hauteur totale (demi-tons) hors réglage de l'instrument. */
    val totalPitch: Float get() = octave * 12 + key + pitch
}

data class Pattern(
    val name: String,
    val info: String = "",
    val category: String = "",
    /** Longueur en ticks (192 = une mesure 4/4). */
    val length: Int = TICKS_PER_BAR,
    /** Dénominateur de la signature (4 pour x/4, 8 pour x/8…). */
    val denominator: Int = 4,
    val notes: List<Note> = emptyList(),
) {
    /** Signature affichée, par ex. 4/4, 3/4, 7/8 (calculée comme Hydrogen). */
    val numerator: Int get() = (length * denominator / TICKS_PER_BAR).coerceAtLeast(1)
}

data class TempoMarker(val column: Int, val bpm: Float)

data class TimelineTag(val column: Int, val tag: String)

enum class PlaybackMode { PATTERN, SONG }

/** Mode pattern d'Hydrogen : un seul pattern joué, ou plusieurs empilés. */
enum class PatternModeKind { SELECTED, STACKED }

data class Song(
    val name: String = "Sans titre",
    val author: String = "",
    val notes: String = "",
    val license: String = "",
    val bpm: Float = 120f,
    /** Volume général (fader maître d'Hydrogen). */
    val volume: Float = 0.5f,
    val metronomeVolume: Float = 0.5f,
    val isMuted: Boolean = false,
    val loopEnabled: Boolean = false,
    val patternModeKind: PatternModeKind = PatternModeKind.SELECTED,
    val mode: PlaybackMode = PlaybackMode.PATTERN,
    val humanizeTime: Float = 0f,
    val humanizeVelocity: Float = 0f,
    val swingFactor: Float = 0f,
    val panLawType: String = "RATIO_STRAIGHT_POLYGONAL",
    val panLawKNorm: Float = 1.33333f,
    val isTimelineActivated: Boolean = false,
    val isPatternEditorLocked: Boolean = false,
    val actionMode: Int = 0,
    val playbackTrackFilename: String = "",
    val playbackTrackEnabled: Boolean = false,
    val playbackTrackVolume: Float = 0f,
    val lastLoadedDrumkitPath: String = "",
    val lastLoadedDrumkitName: String = "",
    val components: List<DrumkitComponent> = listOf(DrumkitComponent()),
    val instruments: List<Instrument> = emptyList(),
    val patterns: List<Pattern> = emptyList(),
    /** Patterns virtuels d'Hydrogen : nom → patterns inclus. */
    val virtualPatterns: Map<String, List<String>> = emptyMap(),
    /** Séquence du mode chanson : pour chaque colonne, les indices des patterns joués. */
    val sequence: List<List<Int>> = emptyList(),
    val tempoMarkers: List<TempoMarker> = emptyList(),
    val tags: List<TimelineTag> = emptyList(),
    /** Points de l'automation de vélocité (x = colonne, y = facteur). */
    val velocityAutomation: List<Pair<Float, Float>> = emptyList(),
    /** Limiteur maître doux (extension Hydrogenoid, désactivable). */
    val masterLimiter: Boolean = true,
    /** Sortie mono : gauche et droite additionnées (extension Hydrogenoid). */
    val masterMono: Boolean = false,
    /** Sections conservées telles quelles pour la réécriture (effets LADSPA). */
    val ladspaXml: String = "",
) {
    fun instrumentIndex(id: Int): Int = instruments.indexOfFirst { it.id == id }

    fun patternIndex(name: String): Int = patterns.indexOfFirst { it.name == name }

    /**
     * Patterns joués par [indices] (une colonne de la séquence, ou la sélection du mode pattern) :
     * ceux-là et leurs patterns virtuels, qui peuvent en avoir à leur tour ; chacun une seule fois.
     */
    fun playedPatterns(indices: List<Int>): List<Int> {
        if (virtualPatterns.isEmpty()) return indices
        val played = LinkedHashSet<Int>()
        val waiting = ArrayDeque(indices)
        while (waiting.isNotEmpty()) {
            val index = waiting.removeFirst()
            val pattern = patterns.getOrNull(index) ?: continue
            if (played.add(index)) waiting.addAll(0, virtualPatterns[pattern.name].orEmpty().map(::patternIndex))
        }
        return played.toList()
    }

    /** Longueur d'une colonne : le plus long pattern joué, virtuels compris (une mesure si vide). */
    fun columnLength(column: Int): Int =
        playedPatterns(sequence.getOrNull(column).orEmpty()).mapNotNull { patterns.getOrNull(it)?.length }.maxOrNull() ?: TICKS_PER_BAR

    val lengthInTicks: Long get() = sequence.indices.sumOf { columnLength(it).toLong() }
}
