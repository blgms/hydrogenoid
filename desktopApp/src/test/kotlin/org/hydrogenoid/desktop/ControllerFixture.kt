package org.hydrogenoid.desktop

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.ImportSource
import org.hydrogenoid.core.engine.NativeAudioEngine
import org.hydrogenoid.core.engine.NativeLibrary
import org.hydrogenoid.core.engine.RenderRequest
import org.hydrogenoid.core.io.FileKitRepository
import org.hydrogenoid.core.io.FileStorage
import org.hydrogenoid.core.io.PreviousAppPatterns
import org.hydrogenoid.core.model.PlaybackMode
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Contrôleur réel, avec le moteur natif sans sortie audio et ses fichiers dans un dossier
 * temporaire ; un fil à part joue celui de l'interface.
 */
internal abstract class ControllerFixture {
    protected val resources = File(System.getProperty("h2.resources"))
    protected val repo = File(System.getProperty("h2.repo"))
    protected lateinit var data: File
    protected lateinit var engine: OfflineEngine
    protected lateinit var platform: TestPlatform
    protected lateinit var scope: CoroutineScope
    protected val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val open = mutableListOf<AppController>()

    init {
        NativeLibrary.ensureLoaded { System.load(File(resources, "linux-x64/libh2engine.so").absolutePath) }
    }

    protected fun onMain(block: () -> Unit) = runBlocking(main) { block() }

    protected fun waitFor(what: String, seconds: Int = 10, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition()) {
            assertTrue(System.nanoTime() < end, "attendu en vain : $what")
            Thread.sleep(10)
        }
        onMain { }
    }

    /**
     * Contrôleur lancé ; [ready] : attend aussi que la session soit reprise et les échantillons
     * chargés. [speed] : accélère son horloge (mais pas ses attentes).
     */
    protected fun newController(io: CoroutineDispatcher = Dispatchers.IO, ready: Boolean = true, speed: Int = 1): AppController {
        val kits = FileKitRepository(File(data, "drumkits"), bundledDirs = listOf(File(resources, "common/drumkits")))
        engine = OfflineEngine(NativeAudioEngine(48000))
        platform = TestPlatform(data)
        scope = CoroutineScope(SupervisorJob() + main)
        val c = AppController(
            engine, kits, FileStorage(data), platform, scope, io, File(data, "autosave.h2song").absolutePath,
            recoverPatterns = { PreviousAppPatterns.read(data, kits) },
        )
        open += c
        onMain { c.start { System.nanoTime() / 1_000_000 * speed } }
        if (ready) waitFor("chanson prête") { c.song.instruments.isNotEmpty() && engine.loads.isNotEmpty() && c.state.value.busy == null }
        return c
    }

    protected fun close(c: AppController) {
        onMain { c.dispose() }
        open -= c
    }

    /** Arrêt brutal : plus rien de ce contrôleur ne s'exécute, et rien de plus n'est enregistré. */
    protected fun kill(c: AppController) {
        scope.cancel()
        onMain { }
        open -= c
        engine.release()
    }

    protected fun settings() = FileStorage(data).loadSettings()

    /** Le pattern en cours, tel qu'il sort du moteur. */
    protected fun sound(): ByteArray {
        val out = File(data, "rendu.wav")
        assertEquals(0, engine.render(RenderRequest(out.absolutePath, mode = PlaybackMode.PATTERN, tailSeconds = 1f)))
        return out.readBytes()
    }

    protected fun same(a: ByteArray, b: ByteArray) = a.contentEquals(b)

    protected class BytesSource(override val displayName: String, private val bytes: ByteArray) : ImportSource {
        override fun readBytes() = bytes
    }

    @BeforeTest
    fun createFiles() {
        data = Files.createTempDirectory("h2test").toFile()
    }

    @AfterTest
    fun closeEverything() {
        open.toList().forEach(::close)
        main.close()
        data.deleteRecursively()
    }
}
