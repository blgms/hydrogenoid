package org.hydrogenoid.app.drumkit

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Point d'entrée unique pour l'import de kits archivés. Le format est détecté
 * sur le contenu du fichier (pas sur son extension) :
 *
 * - « PK » : archive .zip ;
 * - 1F 8B : gzip — c'est le format des .h2drumkit exportés par Hydrogen
 *   (tar « pax restricted » compressé en gzip) ;
 * - « ustar » à l'offset 257 : tar simple.
 *
 * Retourne le nombre de fichiers extraits.
 */
object KitArchiveExtractor {

    fun extract(input: InputStream, targetDir: File): Int {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input)
        buffered.mark(512)
        val probe = ByteArray(512)
        val count = ArchiveUtils.readUpTo(buffered, probe, probe.size)
        buffered.reset()

        return when {
            count >= 4 && probe[0] == 0x50.toByte() && probe[1] == 0x4B.toByte() ->
                ZipKitExtractor.extract(buffered, targetDir)

            count >= 2 && probe[0] == 0x1F.toByte() && probe[1] == 0x8B.toByte() -> {
                val extracted = TarArchiveExtractor.extract(GZIPInputStream(buffered), targetDir)
                if (extracted == 0) {
                    throw IllegalArgumentException(
                        "Archive gzip sans fichier extractible (tar .h2drumkit attendu)"
                    )
                }
                extracted
            }

            count >= 262 && String(probe, 257, 5, Charsets.US_ASCII) == "ustar" ->
                TarArchiveExtractor.extract(buffered, targetDir)

            else ->
                throw IllegalArgumentException(
                    "Format non reconnu (archive .zip ou .h2drumkit attendue)"
                )
        }
    }
}
