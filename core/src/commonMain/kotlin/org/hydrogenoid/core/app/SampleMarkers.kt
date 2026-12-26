package org.hydrogenoid.core.app

import org.hydrogenoid.core.model.SampleEdit
import kotlin.math.abs

enum class SampleMarker { START, LOOP, END }

/** Repères de l'éditeur d'échantillons, toujours dans l'ordre : début ≤ boucle ≤ fin. */
object SampleMarkers {

    /**
     * Repère pris par un geste commencé à [frame]. Comme dans Hydrogen, la moitié basse de la forme
     * d'onde est à la boucle, la moitié haute au début et à la fin (le plus proche) : au départ, le
     * début et la boucle sont l'un sur l'autre.
     */
    fun pick(edit: SampleEdit, frame: Int, lowerHalf: Boolean): SampleMarker = when {
        lowerHalf -> SampleMarker.LOOP
        abs(frame - edit.startFrame) <= abs(frame - edit.endFrame) -> SampleMarker.START
        else -> SampleMarker.END
    }

    /** Place [marker] à [frame] ; il pousse les autres devant lui. */
    fun move(edit: SampleEdit, marker: SampleMarker, frame: Int): SampleEdit = edit.copy(
        startFrame = if (marker == SampleMarker.START) frame else minOf(edit.startFrame, frame),
        loopFrame = when (marker) {
            SampleMarker.START -> maxOf(edit.loopFrame, frame)
            SampleMarker.LOOP -> frame
            SampleMarker.END -> minOf(edit.loopFrame, frame)
        },
        endFrame = if (marker == SampleMarker.END) frame else maxOf(edit.endFrame, frame),
    )

    /** Repères remis dans l'ordre et dans un échantillon de [frames] trames ; fin à 0 : jusqu'au bout. */
    fun normalized(edit: SampleEdit, frames: Int): SampleEdit {
        val end = if (edit.endFrame <= 0) frames else edit.endFrame.coerceAtMost(frames)
        val start = edit.startFrame.coerceIn(0, end)
        return edit.copy(startFrame = start, loopFrame = edit.loopFrame.coerceIn(start, end), endFrame = end)
    }

    /** Réglages à enregistrer dans la chanson, ou null s'ils ne changent rien au son. */
    fun toSave(edit: SampleEdit, frames: Int): SampleEdit? {
        val clean = normalized(edit, frames).copy(isModified = true)
        return clean.takeIf { it != SampleEdit(isModified = true, endFrame = frames) }
    }
}
