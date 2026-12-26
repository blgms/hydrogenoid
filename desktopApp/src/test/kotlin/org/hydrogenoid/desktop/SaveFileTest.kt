package org.hydrogenoid.desktop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.hydrogenoid.core.app.DocumentKind
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fichiers écrits à l'endroit choisi sur le PC : le bon nom, et jamais l'ancien perdu pour rien. */
class SaveFileTest {
    private lateinit var dir: File

    @BeforeTest
    fun createDir() {
        dir = Files.createTempDirectory("h2save").toFile()
    }

    @AfterTest
    fun deleteDir() {
        dir.deleteRecursively()
    }

    @Test
    fun theExtensionIsAddedWhenTheNameHasNone() {
        val expected = mapOf(
            (DocumentKind.WAV to "Démo") to "Démo.wav",
            (DocumentKind.WAV to "Démo v1.2") to "Démo v1.2.wav",
            (DocumentKind.WAV to "Démo.WAV") to "Démo.WAV",
            (DocumentKind.WAV to "Démo.") to "Démo.wav",
            (DocumentKind.WAV to "Démo.mid") to "Démo.mid.wav",
            (DocumentKind.MIDI to "Démo.midi") to "Démo.midi",
            (DocumentKind.KIT to "TR-808 v2.1") to "TR-808 v2.1.h2drumkit",
            (DocumentKind.KIT to "TR-808.tar.gz") to "TR-808.tar.gz",
            (DocumentKind.LOG to "journal.log") to "journal.log",
        )
        assertEquals(expected.values.toList(), expected.keys.map { (kind, typed) -> fileNameToSave(kind, typed) })
    }

    @Test
    fun aFailedOrCancelledExportLeavesThePreviousFile() = runBlocking {
        val target = File(dir, "Mix.wav").apply { writeText("ancien") }
        fun untouched(what: String) {
            assertEquals("ancien", target.readText(), what)
            assertEquals(listOf("Mix.wav"), dir.list()!!.toList(), "$what : reste dans le dossier")
        }
        assertFalse(writeBeside(target) { path -> File(path).writeText("à moitié"); false })
        untouched("annulé")
        assertFailsWith<IOException> { writeBeside(target) { path -> File(path).writeText("à moitié"); throw IOException("disque plein") } }
        untouched("raté")
        val started = CompletableDeferred<Unit>()
        val job = launch { writeBeside(target) { path -> File(path).writeText("à moitié"); started.complete(Unit); awaitCancellation() } }
        started.await()
        assertEquals("ancien", target.readText(), "l'ancien fichier reste entier pendant l'export")
        job.cancelAndJoin()
        untouched("appli fermée")
        assertTrue(writeBeside(target) { path -> File(path).writeText("nouveau"); true })
        assertEquals("nouveau", target.readText())
        assertEquals(listOf("Mix.wav"), dir.list()!!.toList())
    }

    @Test
    fun aLinkKeepsPointingToTheFileItNames() = runBlocking {
        val real = File(dir, "réel.wav").apply { writeText("ancien") }
        val link = Files.createSymbolicLink(File(dir, "lien.wav").toPath(), real.toPath())
        assertTrue(writeBeside(link.toFile()) { path -> File(path).writeText("nouveau"); true })
        assertTrue(Files.isSymbolicLink(link))
        assertEquals("nouveau", real.readText())
    }
}
