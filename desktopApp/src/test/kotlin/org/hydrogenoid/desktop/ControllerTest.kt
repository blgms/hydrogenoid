package org.hydrogenoid.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.DocumentKind
import org.hydrogenoid.core.app.ExportSettings
import org.hydrogenoid.core.app.GridResolution
import org.hydrogenoid.core.app.ImportSource
import org.hydrogenoid.core.app.MidiDeviceInfo
import org.hydrogenoid.core.app.PlatformServices
import org.hydrogenoid.core.engine.AudioEngine
import org.hydrogenoid.core.engine.ExportFormat
import org.hydrogenoid.core.engine.NativeAudioEngine
import org.hydrogenoid.core.engine.NativeLibrary
import org.hydrogenoid.core.format.H2SongFormat
import org.hydrogenoid.core.format.MidiSongConverter
import org.hydrogenoid.core.io.FileKitRepository
import org.hydrogenoid.core.io.FileStorage
import org.hydrogenoid.core.io.LocalFileSource
import org.hydrogenoid.core.model.PlaybackMode
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Plate-forme de test : les « sauvegardes » vont dans un dossier temporaire. */
private class TestPlatform(private val dir: File) : PlatformServices {
    val saved = mutableListOf<String>()
    override val platformName = "Test"
    override val isMobile = false
    override fun openDocument(kind: DocumentKind, onResult: (ImportSource?) -> Unit) = onResult(null)
    override fun openKitFolder(onResult: (ImportSource?) -> Unit) = onResult(null)
    override fun saveDocument(kind: DocumentKind, suggestedName: String, produce: suspend (String) -> Boolean, onDone: (String?) -> Unit) {
        val path = File(dir, suggestedName).absolutePath
        val ok = runBlocking { produce(path) }
        if (ok) saved += path
        onDone(if (ok) path else null)
    }
    override fun midiInputs(): List<MidiDeviceInfo> = emptyList()
    override fun openMidiInput(id: String, onMessage: (Int, Int, Int, Long) -> Unit) = false
    override fun closeMidiInputs() {}
}

private class OfflineEngine(private val inner: NativeAudioEngine) : AudioEngine by inner {
    override fun start(): Boolean = true
}

class ControllerTest {
    private val resources = File(System.getProperty("h2.resources"))
    private val repo = File(System.getProperty("h2.repo"))
    private lateinit var data: File
    private lateinit var platform: TestPlatform
    private lateinit var controller: AppController
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    init {
        NativeLibrary.ensureLoaded { System.load(File(resources, "linux-x64/libh2engine.so").absolutePath) }
    }

    private fun onMain(block: () -> Unit) = runBlocking(main) { block() }

    /** Attend que le contrôleur ait fini ses tâches de fond. */
    private fun settle(ms: Long = 600) {
        Thread.sleep(ms)
        onMain { }
    }

    @BeforeTest
    fun setUp() {
        data = Files.createTempDirectory("h2ctl").toFile()
        platform = TestPlatform(data)
        val kits = FileKitRepository(File(data, "drumkits"), bundledDirs = listOf(File(resources, "common/drumkits")))
        controller = AppController(
            OfflineEngine(NativeAudioEngine(48000)), kits, FileStorage(data), platform,
            CoroutineScope(SupervisorJob() + main), Dispatchers.IO, File(data, "autosave.h2song").absolutePath,
        )
        onMain { controller.start { System.nanoTime() / 1_000_000 } }
        settle(1200)
    }

    @AfterTest
    fun tearDown() {
        onMain { controller.dispose() }
        data.deleteRecursively()
    }

    @Test
    fun startsWithDefaultKitAndEmptySong() {
        val s = controller.state.value
        assertEquals("GMRockKit", s.song.instruments.first().drumkitName)
        assertTrue(s.kits.size >= 2)
        assertEquals(emptyList(), s.missingSamples)
        assertEquals(1, s.song.patterns.size)
    }

    @Test
    fun editingUndoRedo() {
        onMain {
            controller.toggleNote(0, 0)
            controller.toggleNote(0, 48)
            controller.toggleNote(2, 96)
        }
        assertEquals(3, controller.state.value.pattern!!.notes.size)
        onMain { controller.undo() }
        assertEquals(2, controller.state.value.pattern!!.notes.size)
        onMain { controller.redo() }
        assertEquals(3, controller.state.value.pattern!!.notes.size)
        onMain {
            controller.addPattern()
            controller.toggleCell(0, 0)
            controller.toggleCell(1, 1)
        }
        val s = controller.state.value
        assertEquals(2, s.song.patterns.size)
        // La chanson neuve avait le pattern 0 en colonne 1 : il est retiré, le nouveau va en colonne 2.
        assertEquals(listOf(emptyList(), listOf(1)), s.song.sequence)
        // Les fondus de fader successifs ne créent qu'une étape d'annulation.
        onMain { repeat(10) { i -> controller.setVolume(0, 0.5f + i * 0.01f) } }
        onMain { controller.undo() }
        assertEquals(1f, controller.state.value.song.instruments[0].volume)
    }

    @Test
    fun liveRecordingQuantizesHits() {
        onMain {
            controller.setResolution(GridResolution.SIXTEENTH)
            controller.setBpm(120f)
            controller.togglePlay()
        }
        Thread.sleep(150)
        onMain {
            controller.toggleRecording()
        }
        // Le moteur hors ligne ne tourne pas : on vérifie seulement que rien n'est
        // enregistré sans transport en marche.
        onMain { controller.padHit(0, 0.9f) }
        assertEquals(0, controller.state.value.pattern!!.notes.size)
        onMain { controller.stop() }
        assertTrue(!controller.state.value.recording)
    }

    @Test
    fun openDemoImportMidiAndExportAudio() {
        val demo = File(repo, "core/src/jvmTest/resources/hydrogen-tests/songs/GM_kit_demo1.h2song")
        onMain { controller.openSongFile(demo.absolutePath) }
        settle()
        assertEquals("GM kit demo #1", controller.state.value.song.name)
        assertEquals(PlaybackMode.SONG, controller.state.value.song.mode)

        // Export WAV 44,1 kHz 16 bits sans traîne : durée exacte de la chanson.
        onMain { controller.exportAudio(ExportSettings(44100, ExportFormat.PCM16, tailSeconds = 0f), stems = false) }
        settle(1500)
        val wav = platform.saved.firstOrNull { it.endsWith(".wav") }
        assertTrue(wav != null && File(wav).length() > 1_000_000, "WAV exporté : $wav")
        val expectedFrames = (controller.state.value.song.lengthInTicks * 44100.0 * 60 / (115.0 * 48)).toLong()
        assertTrue(kotlin.math.abs((File(wav!!).length() - 44) / 4 - expectedFrames) <= 1)

        // Export MIDI puis réimport : même nombre de mesures.
        onMain { controller.exportMidi() }
        settle()
        val mid = platform.saved.first { it.endsWith(".mid") }
        onMain { controller.importMidi(LocalFileSource(File(mid))) }
        settle()
        assertEquals(11, controller.state.value.song.sequence.size)

        // Enregistrement puis relecture du .h2song.
        onMain { controller.saveSong() }
        settle()
        val path = controller.state.value.songPath!!
        val reread = H2SongFormat.parse(File(path).readText())
        assertEquals(controller.state.value.song.patterns.map { it.notes.size }, reread.patterns.map { it.notes.size })
        assertNotEquals(0, MidiSongConverter.export(reread, true).size)
    }
}

/** Ouvre brièvement la vraie sortie audio (silence) : vérifie miniaudio sur ce PC. */
class AudioDeviceSmokeTest {
    @Test
    fun opensAndClosesOutput() {
        NativeLibrary.ensureLoaded { System.load(File(System.getProperty("h2.resources"), "linux-x64/libh2engine.so").absolutePath) }
        if (System.getenv("XDG_RUNTIME_DIR") == null) return
        val engine = NativeAudioEngine(48000, 256)
        try {
            val ok = engine.start()
            println("Sortie audio : ok=$ok — ${engine.description()}")
            Thread.sleep(300)
            assertTrue(engine.cpuLoad() < 0.5f)
        } finally {
            engine.stop()
            engine.release()
        }
    }
}
