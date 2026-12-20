package org.hydrogenoid.app.drumkit

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Extraction d'un kit compressé en .zip vers un dossier cible.
 *
 * Les entrées dont le chemin sortirait du dossier cible (.., chemins absolus)
 * sont ignorées. Les noms de fichiers sont conservés tels quels pour rester
 * conformes aux références du drumkit.xml. Retourne le nombre de fichiers
 * extraits.
 */
object ZipKitExtractor {

    fun extract(input: InputStream, targetDir: File): Int {
        var extracted = 0
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            targetDir.mkdirs()
            var entry = zip.nextEntry
            while (entry != null) {
                val segments = ArchiveUtils.safeSegments(entry.name)
                if (!segments.isNullOrEmpty()) {
                    val outputFile = File(targetDir, segments.joinToString(File.separator))
                    if (entry.isDirectory) {
                        outputFile.mkdirs()
                    } else {
                        outputFile.parentFile?.mkdirs()
                        outputFile.outputStream().use { output -> zip.copyTo(output) }
                        extracted++
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return extracted
    }
}
