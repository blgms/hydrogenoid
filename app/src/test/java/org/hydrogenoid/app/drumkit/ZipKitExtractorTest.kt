package org.hydrogenoid.app.drumkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipKitExtractorTest {

    private fun buildZip(entries: Map<String, String>): ByteArrayInputStream {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return ByteArrayInputStream(buffer.toByteArray())
    }

    @Test
    fun `extrait les fichiers en conservant l'arborescence`() {
        val targetDir = Files.createTempDirectory("kit-test").toFile()
        val zip = buildZip(mapOf(
            "drumkit.xml" to "<drumkit_info/>",
            "samples/kick.wav" to "AUDIO",
        ))

        ZipKitExtractor.extract(zip, targetDir)

        assertEquals("<drumkit_info/>", File(targetDir, "drumkit.xml").readText())
        assertEquals("AUDIO", File(targetDir, "samples/kick.wav").readText())
    }

    @Test
    fun `ignore les entrées avec traversée de répertoire`() {
        val targetDir = Files.createTempDirectory("kit-test").toFile()
        val zip = buildZip(mapOf(
            "drumkit.xml" to "<drumkit_info/>",
            "../evil.txt" to "malicious",
            "samples/../../evil2.txt" to "malicious",
        ))

        ZipKitExtractor.extract(zip, targetDir)

        assertTrue(File(targetDir, "drumkit.xml").isFile)
        assertFalse(File(targetDir.parentFile, "evil.txt").exists())
        assertFalse(File(targetDir, "evil2.txt").exists())
        assertFalse(File(targetDir.parentFile, "evil2.txt").exists())
    }

    @Test
    fun `gère les entrées de répertoire explicites`() {
        val targetDir = Files.createTempDirectory("kit-test").toFile()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("samples/"))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("samples/snare.wav"))
            zip.write("AUDIO".toByteArray())
            zip.closeEntry()
        }

        ZipKitExtractor.extract(ByteArrayInputStream(buffer.toByteArray()), targetDir)

        assertTrue(File(targetDir, "samples").isDirectory)
        assertEquals("AUDIO", File(targetDir, "samples/snare.wav").readText())
    }
}
