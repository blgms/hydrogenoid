package org.hydrogenoid.app.drumkit

import java.io.InputStream

internal object ArchiveUtils {

    /**
     * Segments sûrs d'un chemin d'archive, ou null si le chemin est dangereux
     * (absolu ou avec traversée de répertoire). Une liste vide signifie qu'il
     * n'y a rien à extraire (entrée « ./ » par exemple).
     */
    fun safeSegments(name: String): List<String>? {
        if (name.startsWith("/") || name.startsWith("\\")) return null
        val segments = name.replace('\\', '/').split('/')
            .filter { it.isNotBlank() && it != "." }
        if (segments.any { it == ".." }) return null
        return segments
    }

    /** Lit jusqu'à length octets ; retourne le nombre d'octets réellement lus. */
    fun readUpTo(input: InputStream, buffer: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val read = input.read(buffer, total, length - total)
            if (read < 0) break
            total += read
        }
        return total
    }
}
