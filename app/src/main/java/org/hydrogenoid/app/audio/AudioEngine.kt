package org.hydrogenoid.app.audio

import org.hydrogenoid.app.drumkit.Drumkit
import java.io.File

/**
 * Accès au moteur audio natif (Oboe) via JNI.
 *
 * Le moteur tourne dans un callback temps réel natif ; toutes les fonctions
 * sont thread-safe. Les samples sont chargés depuis des fichiers locaux
 * (les kits importés sont copiés dans le stockage interne de l'application).
 */
class AudioEngine(sampleRate: Int) {

    private var handle: Long = nativeCreate(sampleRate)

    fun start(): Boolean = nativeStart(handle)

    fun stop() = nativeStop(handle)

    fun release() {
        if (handle != 0L) {
            nativeDestroy(handle)
            handle = 0L
        }
    }

    fun setMasterVolume(volume: Float) = nativeSetMasterVolume(handle, volume)

    /**
     * Charge un drumkit dans le moteur. Retourne la liste des samples en erreur
     * (fichier absent ou format non supporté), vide si tout s'est bien passé.
     */
    fun loadDrumkit(kit: Drumkit, kitDir: File): List<String> {
        val errors = mutableListOf<String>()
        for (instrument in kit.instruments) {
            if (instrument.id !in 0 until MAX_INSTRUMENTS) continue
            nativeClearInstrument(handle, instrument.id)
            nativeSetInstrumentParams(
                handle, instrument.id, instrument.volume,
                instrument.panL, instrument.panR, instrument.gain,
                instrument.isMuted, false, instrument.applyVelocity,
            )
            for (layer in instrument.layers) {
                val file = File(kitDir, layer.filename)
                val ok = file.isFile && nativeAddLayer(
                    handle, instrument.id,
                    layer.minVelocity, layer.maxVelocity, layer.gain,
                    file.absolutePath,
                )
                if (!ok) errors.add("${instrument.name} : ${layer.filename}")
            }
        }
        return errors
    }

    fun setInstrumentParams(
        instrumentId: Int,
        volume: Float,
        panL: Float,
        panR: Float,
        gain: Float,
        muted: Boolean,
        soloed: Boolean,
        applyVelocity: Boolean,
    ) = nativeSetInstrumentParams(
        handle, instrumentId, volume, panL, panR, gain, muted, soloed, applyVelocity
    )

    /** Bouton S/M de la piste maître : sommation stéréo vers mono. */
    fun setMonoOutput(mono: Boolean) = nativeSetMonoOutput(handle, mono)

    fun trigger(instrumentId: Int, velocity: Float) =
        nativeTrigger(handle, instrumentId, velocity.coerceIn(0f, 1f))

    // --- Transport du séquenceur ---

    fun setTempo(bpm: Float) = nativeSetTempo(handle, bpm)

    fun clearPattern() = nativeClearPattern(handle)

    fun setPatternLength(totalSteps: Int) = nativeSetPatternLength(handle, totalSteps)

    /** velocity <= 0 supprime la note de l'étape. */
    fun setStepNote(step: Int, instrumentId: Int, velocity: Float) =
        nativeSetStepNote(handle, step, instrumentId, velocity)

    // --- Bascule de pattern en fin de boucle ---
    // Le pattern en attente est uploadé dans un buffer séparé puis appliqué
    // par le callback audio quand la boucle courante se termine.

    fun clearPendingPattern() = nativeClearPendingPattern(handle)

    fun setPendingPatternLength(totalSteps: Int) = nativeSetPendingPatternLength(handle, totalSteps)

    fun setPendingStepNote(step: Int, instrumentId: Int, velocity: Float) =
        nativeSetPendingStepNote(handle, step, instrumentId, velocity)

    /** Le pattern en attente sera appliqué à la prochaine boucle. */
    fun commitPendingPattern() = nativeCommitPendingPattern(handle)

    /** Abandonne la bascule en attente (upload immédiat à la place). */
    fun cancelPendingPattern() = nativeCancelPendingPattern(handle)

    /** Vrai tant que la bascule en fin de boucle n'a pas encore eu lieu. */
    fun hasPendingPattern(): Boolean = nativeHasPendingPattern(handle)

    // --- Mode chanson ---

    fun setSongMode(enabled: Boolean) = nativeSetSongMode(handle, enabled)

    fun clearSong() = nativeClearSong(handle)

    fun setSongSegmentCount(count: Int) = nativeSetSongSegmentCount(handle, count)

    fun setSongSegmentInfo(
        segmentIndex: Int,
        repetitions: Int,
        totalSteps: Int,
        numerator: Int,
        denominator: Int,
    ) = nativeSetSongSegmentInfo(
        handle, segmentIndex, repetitions, totalSteps, numerator, denominator,
    )

    fun setSongStepNote(segmentIndex: Int, step: Int, instrumentId: Int, velocity: Float) =
        nativeSetSongStepNote(handle, segmentIndex, step, instrumentId, velocity)

    fun songSegmentIndex(): Int = nativeGetSongSegmentIndex(handle)

    fun songRepetitionIndex(): Int = nativeGetSongRepetitionIndex(handle)

    // --- Métronome ---
    // Clic synthétisé dans le moteur (aucun sample à charger), accentué sur le
    // premier temps de chaque mesure et actif uniquement pendant la lecture.
    // La durée d'un temps dépend de la signature (numerator/denominator).

    fun setMetronome(enabled: Boolean) = nativeSetMetronome(handle, enabled)

    fun setMetronomeSignature(numerator: Int, denominator: Int) =
        nativeSetMetronomeSignature(handle, numerator, denominator)

    fun startSequencer() = nativeStartSequencer(handle)

    /** Suspend la lecture en conservant la position ; startSequencer() reprend. */
    fun pauseSequencer() = nativePauseSequencer(handle)

    fun stopSequencer() = nativeStopSequencer(handle)

    fun isSequencerPlaying(): Boolean = nativeIsSequencerPlaying(handle)

    /** Étape en cours de lecture (ou de pause), ou -1 si arrêté. */
    fun currentStep(): Int = nativeGetCurrentStep(handle)

    /** Position de lecture en étapes (flottant), ou -1 si arrêté. Pour la quantization. */
    fun transportPositionSteps(): Float = nativeGetTransportPosition(handle)

    private external fun nativeCreate(sampleRate: Int): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeStart(handle: Long): Boolean
    private external fun nativeStop(handle: Long)
    private external fun nativeSetMasterVolume(handle: Long, volume: Float)
    private external fun nativeClearInstrument(handle: Long, instrumentId: Int)
    private external fun nativeAddLayer(
        handle: Long,
        instrumentId: Int,
        minVelocity: Float,
        maxVelocity: Float,
        gain: Float,
        path: String,
    ): Boolean
    private external fun nativeSetInstrumentParams(
        handle: Long,
        instrumentId: Int,
        volume: Float,
        panL: Float,
        panR: Float,
        gain: Float,
        muted: Boolean,
        soloed: Boolean,
        applyVelocity: Boolean,
    )
    private external fun nativeSetMonoOutput(handle: Long, mono: Boolean)
    private external fun nativeTrigger(handle: Long, instrumentId: Int, velocity: Float)
    private external fun nativeSetTempo(handle: Long, bpm: Float)
    private external fun nativeClearPattern(handle: Long)
    private external fun nativeSetPatternLength(handle: Long, totalSteps: Int)
    private external fun nativeSetStepNote(handle: Long, step: Int, instrumentId: Int, velocity: Float)
    private external fun nativeClearPendingPattern(handle: Long)
    private external fun nativeSetPendingPatternLength(handle: Long, totalSteps: Int)
    private external fun nativeSetPendingStepNote(handle: Long, step: Int, instrumentId: Int, velocity: Float)
    private external fun nativeCommitPendingPattern(handle: Long)
    private external fun nativeCancelPendingPattern(handle: Long)
    private external fun nativeHasPendingPattern(handle: Long): Boolean
    private external fun nativeSetSongMode(handle: Long, enabled: Boolean)
    private external fun nativeClearSong(handle: Long)
    private external fun nativeSetSongSegmentCount(handle: Long, count: Int)
    private external fun nativeSetSongSegmentInfo(
        handle: Long,
        segmentIndex: Int,
        repetitions: Int,
        totalSteps: Int,
        numerator: Int,
        denominator: Int,
    )
    private external fun nativeSetSongStepNote(
        handle: Long,
        segmentIndex: Int,
        step: Int,
        instrumentId: Int,
        velocity: Float,
    )
    private external fun nativeGetSongSegmentIndex(handle: Long): Int
    private external fun nativeGetSongRepetitionIndex(handle: Long): Int
    private external fun nativeSetMetronome(handle: Long, enabled: Boolean)
    private external fun nativeSetMetronomeSignature(handle: Long, numerator: Int, denominator: Int)
    private external fun nativeStartSequencer(handle: Long)
    private external fun nativePauseSequencer(handle: Long)
    private external fun nativeStopSequencer(handle: Long)
    private external fun nativeIsSequencerPlaying(handle: Long): Boolean
    private external fun nativeGetCurrentStep(handle: Long): Int
    private external fun nativeGetTransportPosition(handle: Long): Float

    companion object {
        const val MAX_INSTRUMENTS = 32

        init {
            System.loadLibrary("audioengine")
        }
    }
}
