package org.hydrogenoid.core.io

import org.hydrogenoid.core.format.DrumkitFormat
import org.hydrogenoid.core.model.Drumkit
import org.hydrogenoid.core.model.Instrument
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Patterns et kits laissés par l'appli Android d'avant la refonte (blgms/hydrogenoid, module `app/`). */
class PreviousAppPatternsTest {
    private lateinit var files: File
    private lateinit var kits: FileKitRepository

    @BeforeTest
    fun setUp() {
        files = Files.createTempDirectory("h2previous").toFile()
        kits = FileKitRepository(File(files, "drumkits"), bundledDirs = listOf(File(files, "bundled-kits")))
    }

    @AfterTest
    fun tearDown() {
        files.deleteRecursively()
    }

    /** Kit dont les identifiants ne sont pas les rangs (10, 11, 12…). */
    private fun addKit(path: String, name: String, instruments: Int = 16): File = File(files, path).apply {
        mkdirs()
        val kit = Drumkit(name, instruments = (0 until instruments).map { Instrument(id = 10 + it, name = "I$it") })
        resolve("drumkit.xml").writeText(DrumkitFormat.write(kit))
    }

    private fun save(text: String) = File(files, "patterns.txt").writeText(text)

    private fun recovered() = PreviousAppPatterns.read(files, kits)

    @Test
    fun aFileWrittenByThePreviousAppIsReadAsItShowedIt() {
        // Écrit par le code de blgms (PR n° 4), qui numérote ses patterns de 0 à 3.
        File("src/jvmTest/resources/previous-app/patterns.txt").copyTo(File(files, "patterns.txt"))
        addKit("drumkits/TR808/TR808EmulationKit", "TR808EmulationKit")
        val r = assertNotNull(recovered())
        assertEquals("TR808EmulationKit", r.song.lastLoadedDrumkitName)
        assertEquals(95f, r.song.bpm)
        assertEquals(1, r.selectedPattern)
        assertEquals(listOf("Couplet n° 1", "Pattern 2", "Pattern 3", "Couplet n° 1 2"), r.song.patterns.map { it.name })
        // 4/4, 7/8 sur deux mesures, 3/4 et 5/16, en ticks (192 par ronde).
        assertEquals(listOf(192 to 4, 336 to 8, 144 to 4, 60 to 16), r.song.patterns.map { it.length to it.denominator })
        assertEquals(listOf(12, 3, 0, 1), r.song.patterns.map { it.notes.size })
        assertEquals(
            listOf(Triple(0, 10, 0.8f), Triple(168, 10, 0.8f), Triple(324, 25, 0.5f)),
            r.song.patterns[1].notes.map { Triple(it.position, it.instrumentId, it.velocity) },
        )
    }

    @Test
    fun theKitOfThePatternsIsFound() {
        addKit("bundled-kits/GMRockKit", "GMRockKit")
        addKit("drumkits/Direct", "Direct")
        addKit("drumkits/Archive/Dedans", "Dedans")
        fun kitOf(line: String): String {
            save("v1\nbpm=120\ncurrent=0\n$line\npattern=0;4;4;1\nnote=0;0;0;0.8\n")
            return assertNotNull(recovered(), line).song.lastLoadedDrumkitName
        }
        assertEquals("Direct", kitOf("kit=drumkits/Direct"))
        assertEquals("Dedans", kitOf("kit=drumkits/Archive/Dedans"))
        // Premières versions : le seul nom du dossier.
        assertEquals("Direct", kitOf("kit=Direct"))
        assertEquals("Dedans", kitOf("kit=Archive"))
        // Kit disparu ou illisible : celui des nouvelles chansons.
        assertEquals("GMRockKit", kitOf("kit=drumkits/Disparu"))
        assertEquals("GMRockKit", kitOf("kit="))
        File(files, "drumkits/Direct/drumkit.xml").writeText("<drumkit_info>")
        assertEquals("GMRockKit", kitOf("kit=drumkits/Direct"))
    }

    @Test
    fun onlyReadableNotesAreTaken() {
        addKit("drumkits/K", "K", instruments = 4)
        assertNull(recovered(), "pas de fichier")
        save("v1\nbpm=120\ncurrent=0\nkit=drumkits/K\npattern=0;4;4;1\npattern=1;4;4;1\n")
        assertNull(recovered(), "aucune note : l'appli d'origine écrit ce fichier dès son premier lancement")
        // Hors du pattern, hors du kit, numéro démesuré, effacée, puis fin de fichier coupée.
        save("v1\nbpm=x\ncurrent=7\nkit=drumkits/K\npattern=0;4;4;1\nnote=0;16;0;0.8\nnote=0;0;4;0.8\nnote=999999999;0;0;1\nnote=0;1;1;0.8\nnote=0;1;1;0\nnote=0;2;3;2.5\nnote=0;3;1")
        val r = assertNotNull(recovered())
        assertEquals(listOf(Triple(24, 13, 1f)), r.song.patterns.single().notes.map { Triple(it.position, it.instrumentId, it.velocity) })
        assertEquals(120f to 0, r.song.bpm to r.selectedPattern)
    }

    @Test
    fun kitsUnpackedWithTheirOwnFolderAreListedAndDeleted() {
        addKit("drumkits/Archive/Dedans", "Dedans")
        addKit("drumkits/Zip/Un/Deux", "Profond")
        addKit("drumkits/Ancien/Double", "Double", instruments = 1)
        addKit("drumkits/Double", "Double", instruments = 2)
        val neighbour = File(files, "drumkits/Archive/notice.txt").apply { writeText("à garder") }
        assertEquals(listOf("Double", "Dedans", "Profond"), kits.list().map { it.name })
        assertEquals(2, kits.findByName("Double")!!.instrumentCount, "un kit réinstallé passe avant l'ancien, rangé plus bas")
        assertTrue(kits.delete(kits.findByName("Profond")!!))
        assertFalse(File(files, "drumkits/Zip").exists(), "dossiers devenus vides")
        assertTrue(kits.delete(kits.findByName("Dedans")!!))
        assertTrue(neighbour.isFile)
        assertFalse(kits.delete(kits.list().first().copy(directory = File(files, "drumkits").path)), "le dossier des kits lui-même")
        assertEquals(listOf("Double"), kits.list().map { it.name })
    }
}
