package org.hydrogenoid.app.music

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

data class NoteRef(val pattern: Int, val step: Int, val instrumentIndex: Int, val velocity: Float)

data class SavedPatterns(
    val currentIndex: Int,
    val bpm: Int,
    val kitDirName: String?,
    val signatures: Map<Int, Triple<Int, Int, Int>>,
    val notes: List<NoteRef>,
    val names: Map<Int, String> = emptyMap(),
) {
    val patternCount: Int
        get() = (signatures.keys + notes.map { it.pattern } + names.keys).maxOrNull()?.plus(1) ?: 0
}

/**
 * Sauvegarde locale des patterns dans un fichier texte dédié de l'app.
 * Format volontairement distinct du .h2song (lot 5) : aucun conflit.
 * Pur Kotlin, testable sur JVM.
 */
object PatternStore {

    fun save(
        file: File,
        patterns: List<Pattern>,
        currentIndex: Int,
        bpm: Int,
        kitDirName: String?,
    ) {
        val sb = StringBuilder("v2\n")
        sb.append("bpm=$bpm\n")
        sb.append("current=$currentIndex\n")
        if (kitDirName != null) sb.append("kit=$kitDirName\n")
        patterns.forEachIndexed { index, pattern ->
            sb.append("pattern=$index;${pattern.numerator};${pattern.denominator};${pattern.bars}\n")
            pattern.name?.let { name ->
                sb.append("name=$index;${URLEncoder.encode(name, "UTF-8")}\n")
            }
            pattern.forEachNote { step, instrumentIndex, velocity ->
                sb.append("note=$index;$step;$instrumentIndex;$velocity\n")
            }
        }
        file.writeText(sb.toString())
    }

    fun save(
        file: File,
        patterns: Array<Pattern>,
        currentIndex: Int,
        bpm: Int,
        kitDirName: String?,
    ) = save(file, patterns.asList(), currentIndex, bpm, kitDirName)

    fun read(file: File): SavedPatterns? {
        if (!file.isFile) return null
        var bpm = 120
        var current = 0
        var kit: String? = null
        val signatures = mutableMapOf<Int, Triple<Int, Int, Int>>()
        val notes = mutableListOf<NoteRef>()
        val names = mutableMapOf<Int, String>()
        runCatching {
            file.forEachLine { line ->
                when {
                    line.startsWith("bpm=") ->
                        bpm = line.substringAfter('=').toIntOrNull() ?: bpm
                    line.startsWith("current=") ->
                        current = line.substringAfter('=').toIntOrNull() ?: 0
                    line.startsWith("kit=") -> kit = line.substringAfter('=')
                    line.startsWith("pattern=") -> {
                        val parts = line.substringAfter('=').split(';')
                        if (parts.size == 4) {
                            val index = parts[0].toIntOrNull()
                            val n = parts[1].toIntOrNull()
                            val d = parts[2].toIntOrNull()
                            val b = parts[3].toIntOrNull()
                            if (index != null && n != null && d != null && b != null) {
                                signatures[index] = Triple(n, d, b)
                            }
                        }
                    }
                    line.startsWith("name=") -> {
                        val parts = line.substringAfter('=').split(';', limit = 2)
                        if (parts.size == 2) {
                            val index = parts[0].toIntOrNull()
                            val name = runCatching {
                                URLDecoder.decode(parts[1], "UTF-8")
                            }.getOrNull()?.trim()?.take(Pattern.MAX_NAME_LENGTH)
                            if (index != null && !name.isNullOrEmpty()) {
                                names[index] = name
                            }
                        }
                    }
                    line.startsWith("note=") -> {
                        val parts = line.substringAfter('=').split(';')
                        if (parts.size == 4) {
                            val p = parts[0].toIntOrNull()
                            val s = parts[1].toIntOrNull()
                            val i = parts[2].toIntOrNull()
                            val v = parts[3].toFloatOrNull()
                            if (p != null && s != null && i != null && v != null) {
                                notes.add(NoteRef(p, s, i, v))
                            }
                        }
                    }
                }
            }
        }
        return SavedPatterns(current, bpm, kit, signatures, notes, names)
    }

    /** Applique un état lu aux patterns déjà configurés pour le kit courant. */
    fun apply(saved: SavedPatterns, patterns: List<Pattern>) {
        saved.names.forEach { (index, name) ->
            if (index in patterns.indices) patterns[index].rename(name)
        }
        saved.signatures.forEach { (index, sig) ->
            if (index in patterns.indices) {
                runCatching { patterns[index].setTimeSignature(sig.first, sig.second, sig.third) }
            }
        }
        saved.notes.forEach { note ->
            if (note.pattern in patterns.indices) {
                runCatching {
                    patterns[note.pattern].setVelocity(note.step, note.instrumentIndex, note.velocity)
                }
            }
        }
    }

    fun apply(saved: SavedPatterns, patterns: Array<Pattern>) = apply(saved, patterns.asList())
}
