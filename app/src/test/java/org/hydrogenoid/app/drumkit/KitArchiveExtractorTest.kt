package org.hydrogenoid.app.drumkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class KitArchiveExtractorTest {

    private fun tarBytes(): ByteArray {
        fun header(name: String, size: Long): ByteArray {
            val h = ByteArray(512)
            fun put(offset: Int, text: String, maxLength: Int) {
                val bytes = text.toByteArray()
                System.arraycopy(bytes, 0, h, offset, minOf(bytes.size, maxLength))
            }
            put(0, name, 100)
            put(124, size.toString(8).padStart(11, '0'), 11)
            h[156] = '0'.code.toByte()
            put(257, "ustar", 6)
            return h
        }
        val content = "<drumkit_info/>".toByteArray()
        val padding = (512 - content.size % 512) % 512
        return header("drumkit.xml", content.size.toLong()) + content + ByteArray(padding) +
            ByteArray(1024)
    }

    @Test
    fun `détecte et extrait un h2drumkit gzip`() {
        val buffer = ByteArrayOutputStream()
        GZIPOutputStream(buffer).use { it.write(tarBytes()) }
        val targetDir = Files.createTempDirectory("h2drumkit-test").toFile()

        val extracted = KitArchiveExtractor.extract(
            ByteArrayInputStream(buffer.toByteArray()), targetDir
        )

        assertEquals(1, extracted)
        assertEquals("<drumkit_info/>", File(targetDir, "drumkit.xml").readText())
    }

    @Test
    fun `détecte et extrait un tar simple`() {
        val targetDir = Files.createTempDirectory("tar-test").toFile()

        val extracted = KitArchiveExtractor.extract(
            ByteArrayInputStream(tarBytes()), targetDir
        )

        assertEquals(1, extracted)
        assertTrue(File(targetDir, "drumkit.xml").isFile)
    }

    @Test
    fun `détecte et extrait un zip`() {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("drumkit.xml"))
            zip.write("<drumkit_info/>".toByteArray())
            zip.closeEntry()
        }
        val targetDir = Files.createTempDirectory("zip-test").toFile()

        val extracted = KitArchiveExtractor.extract(
            ByteArrayInputStream(buffer.toByteArray()), targetDir
        )

        assertEquals(1, extracted)
        assertEquals("<drumkit_info/>", File(targetDir, "drumkit.xml").readText())
    }

    @Test
    fun `rejette un format inconnu`() {
        val targetDir = Files.createTempDirectory("unknown-test").toFile()
        val garbage = ByteArrayInputStream(ByteArray(2048) { it.toByte() })

        assertThrows(IllegalArgumentException::class.java) {
            KitArchiveExtractor.extract(garbage, targetDir)
        }
    }
}
