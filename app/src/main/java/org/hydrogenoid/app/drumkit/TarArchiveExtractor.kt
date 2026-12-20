package org.hydrogenoid.app.drumkit

import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Extracteur tar minimal (ustar, pax, GNU longname) utilisé pour les fichiers
 * .h2drumkit d'Hydrogen, qui sont des tar « pax restricted » compressés en gzip.
 *
 * Les liens symboliques et autres entrées spéciales sont ignorés, et les chemins
 * dangereux (absolus, traversée ..) sont rejetés. Retourne le nombre de fichiers
 * extraits.
 */
object TarArchiveExtractor {

    private const val BLOCK_SIZE = 512
    private const val MAX_HEADER_CONTENT = 1_000_000L

    fun extract(input: InputStream, targetDir: File): Int {
        targetDir.mkdirs()
        var extracted = 0
        var pendingLongName: String? = null
        var pendingPaxPath: String? = null

        while (true) {
            val header = readBlock(input) ?: break
            if (header.all { it == 0.toByte() }) break // marqueur de fin d'archive

            val size = parseOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val rawName = parseString(header, 0, 100)
            val prefix = parseString(header, 345, 155)
            val headerName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName

            if (typeFlag == 'L' || typeFlag == 'x' || typeFlag == 'g') {
                if (size > MAX_HEADER_CONTENT) {
                    throw IllegalArgumentException("En-tête tar invalide (taille $size)")
                }
                val content = readContent(input, size)
                skipPadding(input, size)
                when (typeFlag) {
                    'L' -> pendingLongName =
                        content.toString(Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                    'x' -> pendingPaxPath = parsePaxPath(content)
                    else -> {} // en-tête pax global ignoré
                }
                continue
            }

            val name = pendingPaxPath ?: pendingLongName ?: headerName
            pendingPaxPath = null
            pendingLongName = null

            val segments = ArchiveUtils.safeSegments(name)
            when {
                segments.isNullOrEmpty() -> skipContent(input, size)
                typeFlag == '5' -> {
                    File(targetDir, segments.joinToString(File.separator)).mkdirs()
                    skipContent(input, size)
                }
                typeFlag == '0' || typeFlag == '\u0000' || typeFlag == '7' -> {
                    val outFile = File(targetDir, segments.joinToString(File.separator))
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { output -> copyExactly(input, output, size) }
                    extracted++
                    skipPadding(input, size)
                }
                else -> skipContent(input, size) // liens et entrées spéciales ignorés
            }
        }
        return extracted
    }

    private fun readBlock(input: InputStream): ByteArray? {
        val block = ByteArray(BLOCK_SIZE)
        val count = ArchiveUtils.readUpTo(input, block, BLOCK_SIZE)
        if (count == 0) return null
        if (count < BLOCK_SIZE) throw EOFException("En-tête tar tronqué")
        return block
    }

    private fun readContent(input: InputStream, size: Long): ByteArray {
        val content = ByteArray(size.toInt())
        val count = ArchiveUtils.readUpTo(input, content, content.size)
        if (count < content.size) throw EOFException("Contenu tar tronqué")
        return content
    }

    private fun copyExactly(input: InputStream, output: OutputStream, size: Long) {
        val buffer = ByteArray(8192)
        var remaining = size
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) throw EOFException("Fichier tar tronqué")
            output.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun skipContent(input: InputStream, size: Long) {
        skipFully(input, size + padding(size))
    }

    private fun skipPadding(input: InputStream, size: Long) {
        skipFully(input, padding(size))
    }

    private fun padding(size: Long): Long = (BLOCK_SIZE - size % BLOCK_SIZE) % BLOCK_SIZE

    private fun skipFully(input: InputStream, count: Long) {
        val buffer = ByteArray(8192)
        var remaining = count
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) throw EOFException("Archive tar tronquée")
            remaining -= read
        }
    }

    private fun parseOctal(header: ByteArray, offset: Int, length: Int): Long {
        val text = String(header, offset, length, Charsets.US_ASCII).trim('\u0000', ' ')
        if (text.isEmpty()) return 0L
        return text.toLongOrNull(8)
            ?: throw IllegalArgumentException("Champ octal tar invalide : '$text'")
    }

    private fun parseString(header: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && header[end] != 0.toByte()) end++
        return String(header, offset, end - offset, Charsets.UTF_8)
    }

    /** Extrait le « path » des enregistrements pax (« <len> path=<valeur>\n »).
     *  Les longueurs des enregistrements sont comptées en octets (pas en
     *  caractères) : le parsing se fait donc directement sur les octets. */
    private fun parsePaxPath(content: ByteArray): String? {
        var pos = 0
        var result: String? = null
        while (pos < content.size) {
            var space = pos
            while (space < content.size && content[space] != ' '.code.toByte()) space++
            if (space >= content.size) break
            val length = String(content, pos, space - pos, Charsets.US_ASCII).toIntOrNull() ?: break
            if (length <= 0 || pos + length > content.size) break
            val recordEnd = pos + length
            var equals = space + 1
            while (equals < recordEnd && content[equals] != '='.code.toByte()) equals++
            if (equals < recordEnd &&
                String(content, space + 1, equals - space - 1, Charsets.US_ASCII) == "path"
            ) {
                var valueEnd = recordEnd
                if (valueEnd > equals + 1 && content[valueEnd - 1] == '\n'.code.toByte()) {
                    valueEnd--
                }
                result = String(content, equals + 1, valueEnd - equals - 1, Charsets.UTF_8)
            }
            pos = recordEnd
        }
        return result
    }
}
