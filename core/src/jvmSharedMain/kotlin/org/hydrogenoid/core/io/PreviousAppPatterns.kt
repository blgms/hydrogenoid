package org.hydrogenoid.core.io

import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.KitRepository
import org.hydrogenoid.core.app.RecoveredPatterns
import org.hydrogenoid.core.app.SongEdits
import org.hydrogenoid.core.log.Log
import org.hydrogenoid.core.model.Drumkit
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.TICKS_PER_BAR
import java.io.File
import java.net.URLDecoder

/**
 * Patterns de l'appli Android d'avant la refonte (module `app/` de blgms/hydrogenoid). Elle les
 * gardait dans `patterns.txt`, à la racine de ses données, qu'une mise à jour par-dessus laisse en
 * place. Le fichier est seulement lu :
 *
 *     v1                    (v2 : avec les noms)
 *     bpm=120
 *     current=0             pattern affiché
 *     kit=drumkits/demo     dossier du kit
 *     pattern=0;4;4;1       pattern, signature (4/4), mesures
 *     name=0;Couplet+1      pattern, nom choisi (encodé comme dans une adresse web)
 *     note=0;12;2;0.8       pattern, double croche, rang de l'instrument dans le kit, vélocité
 */
object PreviousAppPatterns {
    private const val STEP = TICKS_PER_BAR / 16   // une double croche
    private const val MAX_PATTERNS = 1500         // au-delà, le numéro est abîmé

    private class SavedNote(val step: Int, val instrument: Int, val velocity: Float)

    /** Patterns gardés dans [filesDir], ou null s'il n'y a aucune note à reprendre. */
    fun read(filesDir: File, kits: KitRepository): RecoveredPatterns? = runCatching {
        val file = File(filesDir, "patterns.txt").takeIf { it.isFile } ?: return null
        val lines = file.readLines()
        val kit = savedKit(filesDir, lines, kits)
            ?: kits.findByName(AppController.DEFAULT_KIT)?.let { kits.load(it.directory) }
            ?: return null
        toSong(lines, kit)
    }.onFailure { Log.w("fichier", "Patterns de la version précédente illisibles", it) }.getOrNull()

    /** Le chemin du kit part de [filesDir] ou, dans les fichiers les plus anciens, du dossier des kits. */
    private fun savedKit(filesDir: File, lines: List<String>, kits: KitRepository): Drumkit? {
        val path = value(lines, "kit")?.takeIf { it.isNotBlank() } ?: return null
        val saved = listOf(File(filesDir, path), File(filesDir, "drumkits/$path")).filter { it.isDirectory }
        return FileKitRepository.kitDirs(saved, depth = 2).firstNotNullOfOrNull { dir ->
            runCatching { kits.load(dir.absolutePath) }.onFailure { Log.w("kit", "Kit illisible : $dir", it) }.getOrNull()
        }
    }

    private fun value(lines: List<String>, key: String) = lines.lastOrNull { it.startsWith("$key=") }?.substringAfter('=')

    internal fun toSong(lines: List<String>, kit: Drumkit): RecoveredPatterns? {
        /** Lignes « [key]=pattern;… » de [size] champs : numéro du pattern et valeur lue. Une ligne abîmée est ignorée. */
        fun <T : Any> rows(key: String, size: Int, read: (List<String>) -> T?): List<Pair<Int, T>> =
            lines.filter { it.startsWith("$key=") }.mapNotNull { line ->
                val fields = line.substringAfter('=').split(';', limit = size)
                val pattern = fields[0].toIntOrNull()?.takeIf { it in 0 until MAX_PATTERNS && fields.size == size }
                pattern?.let { read(fields.drop(1)) }?.let { pattern to it }
            }
        val sizes = rows("pattern", 4) { f -> f.mapNotNull { it.toLongOrNull() }.takeIf { it.size == 3 } }.toMap()
        val names = rows("name", 2) { (text) -> runCatching { URLDecoder.decode(text, "UTF-8").trim().ifEmpty { null } }.getOrNull() }.toMap()
        val notes = rows("note", 4) { (step, instrument, velocity) ->
            SavedNote(
                step.toIntOrNull() ?: return@rows null,
                instrument.toIntOrNull() ?: return@rows null,
                velocity.toFloatOrNull() ?: return@rows null,
            )
        }.groupBy({ it.first }, { it.second })
        val count = (sizes.keys + names.keys + notes.keys).maxOrNull()?.plus(1) ?: return null

        val empty = SongEdits.newSong(kit)
        val bpm = value(lines, "bpm")?.toIntOrNull()?.toFloat() ?: empty.bpm
        var song = empty.copy(name = "Mes patterns", bpm = bpm.coerceIn(20f, 400f), patterns = emptyList())
        for (i in 0 until count) {
            val (length, denominator) = sizes[i]?.let(::size) ?: (TICKS_PER_BAR to 4)
            // Une case écrite deux fois : la dernière compte, et une vélocité nulle l'efface.
            val cells = notes[i].orEmpty()
                .filter { it.step in 0 until length / STEP && it.instrument in kit.instruments.indices }
                .associate { (it.step to it.instrument) to it.velocity.coerceIn(0f, 1f) }
                .filterValues { it > 0f }
            val pattern = Pattern(
                name = SongEdits.uniquePatternName(song, names[i] ?: "Pattern ${i + 1}"),
                length = length, denominator = denominator,
                notes = cells.map { (cell, velocity) -> Note(cell.first * STEP, kit.instruments[cell.second].id, velocity) }.sortedBy { it.position },
            )
            song = song.copy(patterns = song.patterns + pattern)
        }
        val kept = song.patterns.sumOf { it.notes.size }
        if (kept == 0) return null
        Log.i("fichier", "Version précédente : $count patterns, $kept notes reprises sur ${notes.values.sumOf { it.size }}, kit « ${kit.name} »")
        return RecoveredPatterns(song, (value(lines, "current")?.toIntOrNull() ?: 0).coerceIn(0, count - 1))
    }

    /** Longueur en ticks et dénominateur, d'après la signature et le nombre de mesures ; null si c'est impossible. */
    private fun size(fields: List<Long>): Pair<Int, Int>? {
        val (numerator, denominator, bars) = fields
        if (numerator !in 1..256 || denominator !in listOf(1L, 2L, 4L, 8L, 16L) || bars !in 1..256) return null
        val length = numerator * bars * TICKS_PER_BAR / denominator
        return if (length <= TICKS_PER_BAR * 16) length.toInt() to denominator.toInt() else null
    }
}
