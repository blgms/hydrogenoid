package org.hydrogenoid.core.app

import org.hydrogenoid.core.model.Drumkit
import org.hydrogenoid.core.model.DrumkitComponent
import org.hydrogenoid.core.model.Instrument
import org.hydrogenoid.core.model.InstrumentComponent
import org.hydrogenoid.core.model.Layer
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.SampleEdit
import org.hydrogenoid.core.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Modifications sans interface : patterns suivis, repères d'échantillon, volume des composants. */
class EditsTest {
    private val song = Song(patterns = listOf("A", "B", "C").map { Pattern(it) })

    private fun follow(after: Song) = song.patterns.indices.map { SongEdits.followPattern(song, after, it) }

    @Test
    fun aPatternIsFollowedThroughEveryEdit() {
        assertEquals(listOf<Int?>(0, 1, 2), follow(song))
        assertEquals(listOf<Int?>(2, 0, 1), follow(SongEdits.movePattern(song, 0, 2)))
        assertEquals(listOf(null, 0, 1), follow(SongEdits.deletePattern(song, 0)))
        // Renommé ou modifié sur place : c'est toujours lui.
        assertEquals(listOf<Int?>(0, 1, 2), follow(song.copy(patterns = song.patterns.map { if (it.name == "B") it.copy(name = "Refrain") else it })))
        assertEquals(listOf<Int?>(0, 1, 2), follow(song.copy(patterns = song.patterns.map { it.copy(length = 96) })))
        // Autre chanson : plus aucun des trois.
        assertEquals(listOf<Int?>(null, null, null), follow(Song(patterns = listOf(Pattern("X"), Pattern("Y"), Pattern("Z")))))
        assertNull(SongEdits.followPattern(song, song, 3))
    }

    @Test
    fun markersPushEachOtherAndStayInOrder() {
        val frames = 1000
        val atRest = SampleMarkers.normalized(SampleEdit(), frames)
        assertEquals(Triple(0, 0, 1000), Triple(atRest.startFrame, atRest.loopFrame, atRest.endFrame))
        // Début et boucle l'un sur l'autre : la moitié du dessin dit lequel est pris.
        assertEquals(SampleMarker.START, SampleMarkers.pick(atRest, 5, lowerHalf = false))
        assertEquals(SampleMarker.LOOP, SampleMarkers.pick(atRest, 5, lowerHalf = true))
        assertEquals(SampleMarker.END, SampleMarkers.pick(atRest, 900, lowerHalf = false))
        for (marker in SampleMarker.entries) for (from in listOf(atRest, atRest.copy(startFrame = 300, loopFrame = 500, endFrame = 700))) {
            for (frame in 0..frames step 50) {
                val e = SampleMarkers.move(from, marker, frame)
                assertTrue(0 <= e.startFrame && e.startFrame <= e.loopFrame && e.loopFrame <= e.endFrame && e.endFrame <= frames, "$marker à $frame : $e")
                assertEquals(frame, when (marker) { SampleMarker.START -> e.startFrame; SampleMarker.LOOP -> e.loopFrame; SampleMarker.END -> e.endFrame })
            }
        }
    }

    @Test
    fun onlySettingsThatChangeTheSoundAreSaved() {
        assertNull(SampleMarkers.toSave(SampleEdit(), 1000), "réglage neutre")
        assertNull(SampleMarkers.toSave(SampleEdit(endFrame = 5000), 1000), "fin au-delà de l'échantillon")
        assertEquals(SampleEdit(isModified = true, endFrame = 800), SampleMarkers.toSave(SampleEdit(endFrame = 800), 1000))
        assertEquals(SampleEdit(isModified = true, endFrame = 1000, loops = 2), SampleMarkers.toSave(SampleEdit(loops = 2), 1000))
        // Repères en désordre dans un fichier : remis en ordre.
        val saved = SampleMarkers.toSave(SampleEdit(startFrame = 900, loopFrame = 100, endFrame = 500), 1000)!!
        assertEquals(Triple(500, 500, 500), Triple(saved.startFrame, saved.loopFrame, saved.endFrame))
    }

    @Test
    fun aSmallerKitLosesNoNote() {
        fun kit(name: String, size: Int, components: List<DrumkitComponent>) = Drumkit(
            name = name, directory = "/kits/$name", components = components,
            instruments = List(size) { i ->
                Instrument(id = i, name = "$name $i", components = components.map { InstrumentComponent(componentId = it.id, layers = listOf(Layer("$i.wav"))) })
            },
        )
        val big = kit("Grand", 6, listOf(DrumkitComponent(id = 0), DrumkitComponent(id = 1, volume = 0.4f), DrumkitComponent(id = 2)))
        val small = kit("Petit", 2, listOf(DrumkitComponent(id = 0, volume = 0.9f)))
        val empty = SongEdits.newSong(big)
        // Notes sur les instruments 0 et 3 : le 2 reste pour que le 3 garde son rang, 4 et 5 partent.
        val written = SongEdits.replacePattern(empty, 0, listOf(0, 3).fold(empty.patterns[0]) { p, i -> SongEdits.toggleNote(p, i * 12, i) })
        val after = SongEdits.replaceKit(written, small)
        assertEquals(written.patterns, after.patterns, "notes")
        assertEquals(listOf("Petit 0", "Petit 1", "Grand 2", "Grand 3"), after.instruments.map { it.name })
        assertEquals(listOf(0, 1, 2, 3), after.instruments.map { it.id })
        assertEquals(listOf("Petit", "Petit", "Grand", "Grand"), after.instruments.map { it.drumkitName })
        assertEquals("/kits/Grand", after.instruments.last().drumkitPath, "sons d'avant")
        assertEquals(listOf(0 to 0.9f, 1 to 0.4f, 2 to 1f), after.components.map { it.id to it.volume }, "volumes des composants gardés")
        // Encore une fois : rien ne s'ajoute. Kit de nouveau assez grand : chaque note retrouve son instrument.
        assertEquals(after, SongEdits.replaceKit(after, small))
        val back = SongEdits.replaceKit(after, big)
        assertEquals(List(6) { "Grand $it" }, back.instruments.map { it.name })
        assertEquals(listOf("Grand 0", "Grand 3"), back.patterns[0].notes.map { n -> back.instruments.first { it.id == n.instrumentId }.name })
        // Sans aucune note : l'ancien kit part en entier.
        assertEquals(small.instruments.map { it.name }, SongEdits.replaceKit(empty, small).instruments.map { it.name })
    }

    @Test
    fun theVolumeOfAComponentReachesTheEngine() {
        val inst = Instrument(id = 0, name = "Kick", components = listOf(
            InstrumentComponent(componentId = 0, gain = 0.8f, layers = listOf(Layer("a.wav"))),
            InstrumentComponent(componentId = 7, gain = 0.8f, layers = listOf(Layer("b.wav"))),
        ))
        val s = Song(instruments = listOf(inst), components = listOf(DrumkitComponent(id = 0, volume = 0.5f)))
        assertEquals(listOf(0.4f, 0.8f), SongEdits.instrumentsForEngine(s)[0].components.map { it.gain })
        assertTrue(SongEdits.samplesDiffer(s, s.copy(components = listOf(DrumkitComponent(id = 0, volume = 1f)))))
        assertFalse(SongEdits.samplesDiffer(s, s.copy(instruments = listOf(inst.copy(volume = 0.3f, name = "Grosse caisse")))))
    }
}
