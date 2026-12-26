package org.hydrogenoid.desktop

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** packaging/linux/installer.sh, lancé pour de vrai sur un faux paquet et un faux dossier personnel. */
class InstallerTest {
    private lateinit var dir: File
    private lateinit var home: File
    private val installed get() = File(home, ".local/opt/Hydrogenoid")

    @BeforeTest
    fun createDir() {
        dir = Files.createTempDirectory("h2installer").toFile()
        home = File(dir, "mon dossier 100%").apply { mkdirs() }
    }

    @AfterTest
    fun deleteDir() {
        dir.deleteRecursively()
    }

    private fun packageOf(version: String) = File(dir, "paquet $version/Hydrogenoid").apply {
        File(this, "bin").mkdirs()
        File(this, "bin/Hydrogenoid").apply { writeText(version) }.setExecutable(true)
        File(this, "hydrogenoid.svg").writeText("<svg/>")
        File(System.getProperty("h2.repo"), "packaging/linux/installer.sh").copyTo(File(this, "installer.sh"))
    }

    private fun install(from: File): Int {
        val process = ProcessBuilder("sh", File(from, "installer.sh").path)
            .redirectErrorStream(true).redirectOutput(File(dir, "sortie.txt")).apply { environment()["HOME"] = home.path }.start()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "l'installateur ne se termine pas")
        return process.exitValue()
    }

    private fun installedVersion() = File(installed, "bin/Hydrogenoid").readText()

    @Test
    fun anUpdateReplacesTheVersionAndTheMenuEntryFindsIt() {
        assertEquals(0, install(packageOf("1")))
        File(installed, "vieux").writeText("fichier de l'ancienne version")
        assertEquals(0, install(packageOf("2")))
        assertEquals("2", installedVersion())
        assertEquals(setOf("bin", "hydrogenoid.svg", "installer.sh"), installed.list()!!.toSet())
        assertEquals(listOf("Hydrogenoid"), installed.parentFile.list()!!.toList(), "reste de l'installation")
        // Sans guillemets, le menu cherchait un programme nommé « …/mon ».
        val exec = File(home, ".local/share/applications/hydrogenoid.desktop").readLines().single { it.startsWith("Exec=") }
        assertEquals("Exec=\"${installed.path.replace("%", "%%")}/bin/Hydrogenoid\"", exec)
    }

    @Test
    fun aFailedCopyKeepsTheInstalledVersion() {
        assertEquals(0, install(packageOf("1")))
        val broken = packageOf("2")
        val unreadable = File(broken, "bin/illisible").apply { writeText("x"); setReadable(false) }
        if (unreadable.canRead()) return   // administrateur : rien n'est illisible
        assertNotEquals(0, install(broken))
        assertEquals("1", installedVersion())
    }
}
