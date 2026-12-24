package org.hydrogenoid.core.io

import org.hydrogenoid.core.app.SafeNames
import org.hydrogenoid.core.format.H2SongFormat
import org.hydrogenoid.core.format.MidiSongConverter
import org.hydrogenoid.core.model.Instrument
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.Song
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Noms et archives venus de l'extérieur (kits téléchargés, chansons partagées). */
class SafetyTest {
    private lateinit var root: File

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("h2safety").toFile()
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun dangerousNamesBecomeHarmless() {
        assertEquals("kit", SafeNames.fileName("..", "kit"))
        assertEquals("kit", SafeNames.fileName(" . ", "kit"))
        assertEquals("kit", SafeNames.fileName("", "kit"))
        assertEquals("cache", SafeNames.fileName(".cache", "kit"))
        assertEquals("_.._etc", SafeNames.fileName("/../etc", "kit"))
        assertEquals("_CON", SafeNames.fileName("CON", "kit"))
        assertEquals("_nul.wav", SafeNames.fileName("nul.wav", "kit"))
        assertEquals(120, SafeNames.fileName("x".repeat(500), "kit").length)
        assertEquals("GMRockKit", SafeNames.fileName("GMRockKit", "kit"))
        assertEquals("Boss DR-110", SafeNames.fileName(" Boss DR-110 ", "kit"))
        // Jamais un séparateur ni un nom désignant un dossier existant.
        for (n in listOf("..", ".", "a/b", "a\\b", "../..", "C:\\x", " .. ")) {
            val s = SafeNames.fileName(n, "kit")
            assertTrue('/' !in s && '\\' !in s && s != "." && s != "..", "« $n » → « $s »")
        }
    }

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun aKitNamedDotDotCannotWipeTheAppData() {
        // Données de l'appli à côté du dossier des kits : elles doivent survivre.
        val kits = File(root, "drumkits").apply { mkdirs() }
        val songs = File(root, "songs").apply { mkdirs() }
        File(songs, "ma-chanson.h2song").writeText("précieux")
        File(kits, "Mon kit").apply { mkdirs() }.resolve("drumkit.xml").writeText("<drumkit_info/>")
        val xml = File("src/jvmTest/resources/hydrogen-tests/kits/kit-1.2.3/drumkit.xml").readText()
            .replaceFirst("<name>Legacy-1.2.3</name>", "<name>..</name>")
        val archive = File(root, "piege.zip").apply { writeBytes(zip(mapOf("piege/drumkit.xml" to xml.toByteArray()))) }
        val info = FileKitRepository(kits).install(LocalFileSource(archive))
        assertEquals("précieux", File(songs, "ma-chanson.h2song").readText())
        assertTrue(File(kits, "Mon kit/drumkit.xml").isFile, "les autres kits sont intacts")
        assertEquals(File(kits, "kit").canonicalPath, File(info.directory).canonicalPath)
    }

    @Test
    fun oversizedArchivesAreRefused() {
        val many = zip((1..30).associate { "kit/f$it.wav" to ByteArray(10) })
        assertFailsWith<IllegalArgumentException> {
            KitArchives.extract(ByteArrayInputStream(many), File(root, "a"), KitArchives.Budget(maxBytes = 1_000_000, maxFiles = 20))
        }
        // Une « bombe » : très compressible, plus grosse que la limite une fois décompressée.
        val bomb = zip(mapOf("kit/silence.wav" to ByteArray(2_000_000)))
        assertTrue(bomb.size < 20_000)
        assertFailsWith<IllegalArgumentException> {
            KitArchives.extract(ByteArrayInputStream(bomb), File(root, "b"), KitArchives.Budget(maxBytes = 1_000_000, maxFiles = 100))
        }
        // Dans les limites : extraite normalement.
        assertEquals(30, KitArchives.extract(ByteArrayInputStream(many), File(root, "c")))
    }

    @Test
    fun aLeftoverImportFolderIsNeitherListedNorKept() {
        // Import interrompu (appli fermée par le système) : une copie partielle reste à côté des kits.
        val kits = File(root, "drumkits").apply { mkdirs() }
        val xml = File("src/jvmTest/resources/hydrogen-tests/kits/kit-1.2.3/drumkit.xml").readText()
        fun folder(name: String) = File(kits, name).apply { mkdirs() }.also { File(it, "drumkit.xml").writeText(xml) }
        val old = folder(".import-${System.currentTimeMillis() - 3 * 24 * 3600 * 1000L}")
        val running = folder(".import-${System.currentTimeMillis()}")
        val installed = folder("Legacy-1.2.3")
        assertEquals(listOf(installed.absolutePath), FileKitRepository(kits).list().map { it.directory })
        assertTrue(!old.exists(), "reste d'un ancien import")
        assertTrue(running.exists(), "import en cours dans une autre fenêtre")
    }

    @Test
    fun aLinkedKitIsRemovedWithoutTouchingTheRealFolder() {
        // Kits gardés ailleurs (ceux d'Hydrogen, un autre disque) et montrés ici par un lien symbolique.
        val kits = File(root, "drumkits").apply { mkdirs() }
        val xml = File("src/jvmTest/resources/hydrogen-tests/kits/kit-1.2.3/drumkit.xml").readText()
        val real = File(root, "ailleurs/Legacy-1.2.3").apply { mkdirs() }
        File(real, "drumkit.xml").writeText(xml)
        File(real, "sons").mkdirs()
        File(real, "sons/kick.wav").writeText("précieux")
        fun link(at: File, to: File) = Files.createSymbolicLink(at.toPath(), to.toPath())
        fun check(what: String) = assertEquals("précieux", File(real, "sons/kick.wav").takeIf { it.isFile }?.readText(), what)

        val linked = File(kits, "Legacy-1.2.3").also { link(it, real) }
        val repository = FileKitRepository(kits)
        assertTrue(repository.delete(repository.list().single()), "le lien se supprime")
        check("kit supprimé")
        assertTrue(!Files.isSymbolicLink(linked.toPath()) && repository.list().isEmpty(), "le lien est parti")

        // Réinstallé par-dessus un lien : le nouveau kit prend la place du lien.
        link(linked, real)
        val archive = File(root, "kit.zip").apply { writeBytes(zip(mapOf("kit/drumkit.xml" to xml.toByteArray()))) }
        repository.install(LocalFileSource(archive))
        check("kit réinstallé")
        assertTrue(!Files.isSymbolicLink(linked.toPath()) && File(linked, "drumkit.xml").isFile, "le nouveau kit est un vrai dossier")

        // Lien rangé dans un vrai kit, et lien vers un dossier disparu.
        link(File(linked, "sons"), File(real, "sons"))
        link(File(linked, "vieux"), File(root, "disparu"))
        assertTrue(repository.delete(repository.list().single()), "kit contenant des liens")
        check("kit contenant un lien")
        assertTrue(!linked.exists(), "dossier du kit")
    }

    @Test
    fun anAbsurdlyLongMidiFileIsRefused() {
        // Fichier abîmé : une seule note, à 268 millions de noires du début.
        val midi = "4d546864 00000006 0000 0001 0001  4d54726b 0000000f  ffffff7f 992464 60892400 00ff2f00"
        val bytes = midi.filter { it != ' ' }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val song = Song(instruments = listOf(Instrument(id = 0, name = "Kick", midiOutNote = 36)))
        assertFailsWith<IllegalArgumentException> { MidiSongConverter.import(bytes, song) }
    }

    @Test
    fun patternNamesWithSpacesAroundKeepTheirPlaceInTheSong() {
        // Hydrogen accepte « Couplet  » : la séquence désigne le pattern par ce nom exact.
        val song = Song(
            patterns = listOf(Pattern("Couplet"), Pattern("Couplet "), Pattern(" Refrain")),
            sequence = listOf(listOf(0), listOf(1), listOf(1, 2)),
            virtualPatterns = mapOf(" Refrain" to listOf("Couplet ")),
        )
        val back = H2SongFormat.parse(H2SongFormat.write(song))
        assertEquals(song.sequence, back.sequence)
        assertEquals(song.virtualPatterns, back.virtualPatterns)
        // Fichier remis en forme par un autre logiciel : les espaces ajoutés autour du nom ne comptent pas.
        val indented = H2SongFormat.write(song).replace("<patternID>", "<patternID>\n   ")
        assertEquals(listOf(listOf(0), listOf(0), listOf(0, 2)), H2SongFormat.parse(indented).sequence)
    }

    @Test
    fun aKitIsFoundDespiteSpacesAroundItsName() {
        val kits = File(root, "drumkits/kit").apply { mkdirs() }
        File("src/jvmTest/resources/hydrogen-tests/kits/kit-1.2.3/drumkit.xml").copyTo(File(kits, "drumkit.xml"))
        val repository = FileKitRepository(kits.parentFile)
        val name = repository.list().single().name
        assertEquals(kits.absolutePath, repository.findByName("$name ")?.directory)
    }

    @Test
    fun aSongWithForbiddenCharactersStaysReadableByHydrogen() {
        // Collés depuis un autre logiciel ; Qt refuse tout le fichier s'il en reste un.
        val name = "Bat\u0000te\u0008rie\u001B \uFFFE🥁"
        val xml = H2SongFormat.write(Song(name = name, notes = "ligne 1\nligne 2\tfin", patterns = listOf(Pattern("A\u0001"))))
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val back = H2SongFormat.parse(xml)
        assertEquals("Batterie 🥁", back.name)
        assertEquals("ligne 1\nligne 2\tfin", back.notes)
    }

    @Test
    fun anAbsurdPatternLengthIsLimited() {
        val xml = H2SongFormat.write(Song(patterns = listOf(Pattern("A", length = 2_000_000_000, notes = listOf(Note(0, 0))))))
        assertTrue(H2SongFormat.parse(xml).patterns.single().length <= 192 * 64)
    }
}
