package org.hydrogenoid.app.drumkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files

class TarArchiveExtractorTest {

    private fun header(name: String, size: Long, type: Char = '0'): ByteArray {
        val h = ByteArray(512)
        fun put(offset: Int, text: String, maxLength: Int) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            System.arraycopy(bytes, 0, h, offset, minOf(bytes.size, maxLength))
        }
        put(0, name, 100)
        put(100, "0000644", 8)
        put(124, size.toString(8).padStart(11, '0'), 11)
        h[156] = type.code.toByte()
        put(257, "ustar", 6)
        return h
    }

    private fun entry(name: String, content: ByteArray, type: Char = '0'): ByteArray {
        val padding = (512 - content.size % 512) % 512
        return header(name, content.size.toLong(), type) + content + ByteArray(padding)
    }

    private fun archive(vararg entries: ByteArray): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        entries.forEach { out.write(it) }
        out.write(ByteArray(1024)) // deux blocs nuls : fin d'archive
        return ByteArrayInputStream(out.toByteArray())
    }

    /** Génère un enregistrement pax dont la longueur est comptée en octets UTF-8. */
    private fun paxRecord(key: String, value: String): ByteArray {
        val valueBytes = value.toByteArray(Charsets.UTF_8)
        var length = valueBytes.size + key.length + 8
        while (true) {
            val record = "$length $key=".toByteArray() + valueBytes + "\n".toByteArray()
            if (record.size == length) return record
            length = record.size
        }
    }

    @Test
    fun `extrait un tar simple avec sous-dossier`() {
        val targetDir = Files.createTempDirectory("tar-test").toFile()
        val input = archive(
            entry("drumkit.xml", "<drumkit_info/>".toByteArray()),
            entry("samples/kick.wav", "AUDIO".toByteArray()),
        )

        val extracted = TarArchiveExtractor.extract(input, targetDir)

        assertEquals(2, extracted)
        assertEquals("<drumkit_info/>", java.io.File(targetDir, "drumkit.xml").readText())
        assertEquals("AUDIO", java.io.File(targetDir, "samples/kick.wav").readText())
    }

    @Test
    fun `applique le chemin des en-têtes pax étendus`() {
        val targetDir = Files.createTempDirectory("tar-test").toFile()
        val longName = "samples/un nom de sample vraiment très long avec accents éèê.wav"
        val paxContent = paxRecord("path", longName) + paxRecord("mtime", "1797796151.903613739")
        val input = archive(
            entry("PaxHeader", paxContent, 'x'),
            entry("placeholder", "AUDIO".toByteArray()),
        )

        val extracted = TarArchiveExtractor.extract(input, targetDir)

        assertEquals(1, extracted)
        assertEquals("AUDIO", java.io.File(targetDir, longName).readText())
    }

    @Test
    fun `applique les GNU longname`() {
        val targetDir = Files.createTempDirectory("tar-test").toFile()
        val longName = "samples/" + "très long ".repeat(20) + "snare.wav"
        val input = archive(
            entry("LongName", longName.toByteArray(), 'L'),
            entry("short", "AUDIO".toByteArray()),
        )

        val extracted = TarArchiveExtractor.extract(input, targetDir)

        assertEquals(1, extracted)
        assertEquals("AUDIO", java.io.File(targetDir, longName).readText())
    }

    @Test
    fun `ignore les traversées de répertoire et les liens`() {
        val targetDir = Files.createTempDirectory("tar-test").toFile()
        val input = archive(
            entry("../evil.txt", "malicious".toByteArray()),
            entry("samples/../../evil2.txt", "malicious".toByteArray()),
            entry("lien", "target".toByteArray(), '2'),
            entry("ok.wav", "AUDIO".toByteArray()),
        )

        val extracted = TarArchiveExtractor.extract(input, targetDir)

        assertEquals(1, extracted)
        assertFalse(java.io.File(targetDir.parentFile, "evil.txt").exists())
        assertFalse(java.io.File(targetDir.parentFile, "evil2.txt").exists())
        assertFalse(java.io.File(targetDir, "lien").exists())
        assertTrue(java.io.File(targetDir, "ok.wav").isFile)
    }
}
