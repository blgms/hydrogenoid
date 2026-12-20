package org.hydrogenoid.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.DocumentKind
import org.hydrogenoid.core.app.ImportSource
import org.hydrogenoid.core.app.MidiDeviceInfo
import org.hydrogenoid.core.app.PlatformServices
import org.hydrogenoid.core.engine.AudioEngine
import org.hydrogenoid.core.engine.NativeAudioEngine
import org.hydrogenoid.core.engine.NativeLibrary
import org.hydrogenoid.core.io.FileKitRepository
import org.hydrogenoid.core.io.FileStorage
import org.hydrogenoid.ui.App
import org.hydrogenoid.ui.AppDialog
import org.hydrogenoid.ui.Screen
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.Test

/** Moteur natif sans périphérique audio (rendu d'écrans hors ligne). */
private class SilentEngine(private val inner: NativeAudioEngine) : AudioEngine by inner {
    override val isRunning: Boolean get() = true
    override fun start(): Boolean = true
    override fun description(): String = "test (sans sortie audio)"
}

private object NoPlatform : PlatformServices {
    override val platformName = "Test"
    override val isMobile = false
    override fun openDocument(kind: DocumentKind, onResult: (ImportSource?) -> Unit) = onResult(null)
    override fun openKitFolder(onResult: (ImportSource?) -> Unit) = onResult(null)
    override fun saveDocument(kind: DocumentKind, suggestedName: String, produce: suspend (String) -> Boolean, onDone: (String?) -> Unit) = onDone(null)
    override fun midiInputs(): List<MidiDeviceInfo> = listOf(MidiDeviceInfo("1", "DR-101 MIDI 1", "Swissonic"))
    override fun openMidiInput(id: String, onMessage: (Int, Int, Int, Long) -> Unit) = true
    override fun closeMidiInputs() {}
}

/**
 * Rend l'interface en PNG (téléphone portrait/paysage, PC) pour vérifier la mise
 * en page sans écran. Activé seulement si -Dh2.screenshots=<dossier>.
 */
class ScreenshotTool {
    @Test
    fun renderScreens() {
        val out = System.getProperty("h2.screenshots")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        out.mkdirs()
        val resources = File(System.getProperty("h2.resources"))
        val repo = File(System.getProperty("h2.repo"))
        NativeLibrary.ensureLoaded { System.load(File(resources, "linux-x64/libh2engine.so").absolutePath) }
        val data = Files.createTempDirectory("h2shots").toFile()
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + main)
        val kits = FileKitRepository(File(data, "drumkits"), bundledDirs = listOf(File(resources, "common/drumkits")))
        val controller = AppController(
            SilentEngine(NativeAudioEngine(48000)), kits, FileStorage(data), NoPlatform, scope, Dispatchers.IO,
            File(data, "autosave.h2song").absolutePath,
        )
        runBlocking(main) { controller.start { System.nanoTime() / 1_000_000 } }
        Thread.sleep(1500)
        val demo = File(repo, "core/src/jvmTest/resources/hydrogen-tests/songs/GM_kit_demo1.h2song")
        runBlocking(main) { controller.openSongFile(demo.absolutePath) }
        Thread.sleep(2000)
        runBlocking(main) {
            controller.selectPattern(2)
            controller.selectInstrument(2)
            controller.setCompressor(0, controller.state.value.song.instruments[0].compressor.copy(enabled = true))
        }
        Thread.sleep(300)

        data class Shot(val name: String, val wDp: Int, val hDp: Int, val screen: Screen, val dialog: AppDialog? = null)
        val shots = listOf(
            Shot("phone-portrait-pattern", 393, 873, Screen.PATTERN),
            Shot("phone-portrait-song", 393, 873, Screen.SONG),
            Shot("phone-portrait-pads", 393, 873, Screen.PADS),
            Shot("phone-portrait-mixer", 393, 873, Screen.MIXER),
            Shot("phone-portrait-kit", 393, 873, Screen.KIT),
            Shot("phone-landscape-pattern", 873, 393, Screen.PATTERN),
            Shot("phone-landscape-mixer", 873, 393, Screen.MIXER),
            Shot("phone-portrait-export", 393, 873, Screen.PATTERN, AppDialog.EXPORT_AUDIO),
            Shot("phone-portrait-midi", 393, 873, Screen.PATTERN, AppDialog.MIDI),
            Shot("desktop-pattern", 1280, 820, Screen.PATTERN),
            Shot("desktop-mixer", 1280, 820, Screen.MIXER),
            Shot("desktop-kit", 1280, 820, Screen.KIT),
        )
        val density = 1.5f
        for (s in shots) {
            ImageComposeScene((s.wDp * density).toInt(), (s.hDp * density).toInt(), Density(density)) {
                App(controller, initialScreen = s.screen, initialDialog = s.dialog)
            }.use { scene ->
                scene.render(0)
                Thread.sleep(150)
                val image = scene.render(500_000_000)
                val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("encodage PNG")
                File(out, "${s.name}.png").writeBytes(png.bytes)
            }
        }
        runBlocking(main) { controller.dispose() }
        main.close()
    }
}
