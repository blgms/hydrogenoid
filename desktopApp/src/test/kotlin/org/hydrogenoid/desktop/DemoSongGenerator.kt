package org.hydrogenoid.desktop

import org.hydrogenoid.core.format.DrumkitFormat
import org.hydrogenoid.core.format.H2SongFormat
import org.hydrogenoid.core.model.CompressorSettings
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.PlaybackMode
import org.hydrogenoid.core.model.ReverbSettings
import org.hydrogenoid.core.model.Song
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Génère la chanson de démonstration fournie avec l'application (kit GMRockKit).
 * Activé seulement avec -Dh2.demo=<fichier .h2song>.
 */
class DemoSongGenerator {
    @Test
    fun generate() {
        val out = System.getProperty("h2.demo")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val repo = File(System.getProperty("h2.repo"))
        val kit = DrumkitFormat.parse(File(repo, "resources/drumkits/GMRockKit/drumkit.xml").readText(), "")
        fun id(name: String) = kit.instruments.first { it.name == name }.id
        val kick = id("Kick"); val snare = id("Snare"); val hat = id("Hat Closed"); val open = id("Hat Open")
        val ride = id("Ride"); val crash = id("Crash"); val tom1 = id("Tom 1"); val tom2 = id("Tom 2")
        val floor = id("Floor Tom"); val pedal = id("Hat Pedal")

        fun n(pos: Int, inst: Int, vel: Float) = Note(pos, inst, vel)
        fun hats8(inst: Int = hat) = (0 until 192 step 24).map { n(it, inst, if (it % 48 == 0) 0.85f else 0.6f) }

        val verse = Pattern(
            "Couplet", category = "Rock",
            notes = hats8() + listOf(n(0, kick, 0.95f), n(72, kick, 0.75f), n(96, kick, 0.9f), n(48, snare, 0.9f), n(144, snare, 0.92f)),
        )
        val verse2 = Pattern(
            "Couplet 2", category = "Rock",
            notes = hats8().filter { it.position != 168 } + listOf(
                n(0, kick, 0.95f), n(72, kick, 0.75f), n(96, kick, 0.9f), n(120, kick, 0.7f),
                n(48, snare, 0.9f), n(132, snare, 0.28f), n(144, snare, 0.92f), n(168, open, 0.7f),
            ),
        )
        val chorus = Pattern(
            "Refrain", category = "Rock",
            notes = (0 until 192 step 48).map { n(it, ride, 0.85f) } + (24 until 192 step 48).map { n(it, ride, 0.6f) } +
                listOf(n(0, kick, 1f), n(24, kick, 0.7f), n(96, kick, 0.95f), n(120, kick, 0.75f), n(48, snare, 1f), n(144, snare, 1f)) +
                (48 until 192 step 96).map { n(it, pedal, 0.5f) },
        )
        val crashPattern = Pattern("Crash", category = "Accent", notes = listOf(n(0, crash, 1f)))
        val fill = Pattern(
            "Break", category = "Fill",
            notes = hats8().filter { it.position < 96 } + listOf(
                n(0, kick, 0.95f), n(48, snare, 0.9f),
                n(96, snare, 0.8f), n(108, snare, 0.65f), n(120, tom1, 0.85f), n(132, tom1, 0.75f),
                n(144, tom2, 0.85f), n(156, tom2, 0.8f), n(168, floor, 0.95f), n(180, floor, 0.9f), n(168, kick, 0.8f),
            ),
        )
        val ending = Pattern("Fin", category = "Accent", notes = listOf(n(0, kick, 1f), n(0, crash, 1f), n(0, floor, 0.9f)))
        val patterns = listOf(verse, verse2, chorus, crashPattern, fill, ending).map { p -> p.copy(notes = p.notes.sortedBy { it.position }) }
        val sequence = listOf(
            listOf(0, 3), listOf(0), listOf(0), listOf(4),
            listOf(2, 3), listOf(2), listOf(2), listOf(4),
            listOf(1, 3), listOf(1), listOf(2, 3), listOf(2), listOf(5),
        )
        val instruments = kit.instruments.map { inst ->
            when (inst.id) {
                kick -> inst.copy(compressor = CompressorSettings(true, thresholdDb = -20f, ratio = 4f, attackMs = 5f, releaseMs = 80f, makeupDb = 3f))
                snare -> inst.copy(reverb = ReverbSettings(true, roomSize = 0.6f, damping = 0.4f, wet = 0.3f, dry = 1f, preDelayMs = 12f))
                else -> inst
            }.copy(drumkitName = kit.name, drumkitPath = "")
        }
        val song = Song(
            name = "Démo Hydrogenoid", author = "Hydrogenoid", license = "CC BY-SA 4.0",
            notes = "Démo rock pour le kit GMRockKit : couplet, refrain avec crash empilé, breaks et fin.",
            bpm = 112f, volume = 0.6f, humanizeTime = 0.08f, humanizeVelocity = 0.12f,
            mode = PlaybackMode.SONG, components = kit.components, instruments = instruments,
            patterns = patterns, sequence = sequence, lastLoadedDrumkitName = kit.name,
        )
        out.parentFile?.mkdirs()
        out.writeText(H2SongFormat.write(song))
        assertEquals(song.copy(ladspaXml = ""), H2SongFormat.parse(out.readText()).copy(ladspaXml = ""))
    }
}
