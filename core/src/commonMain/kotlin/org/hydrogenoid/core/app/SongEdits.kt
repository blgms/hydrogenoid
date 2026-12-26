package org.hydrogenoid.core.app

import org.hydrogenoid.core.model.Drumkit
import org.hydrogenoid.core.model.Instrument
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.Song
import org.hydrogenoid.core.model.TICKS_PER_BAR
import org.hydrogenoid.core.model.TempoMarker

/** Résolutions de grille de l'éditeur de pattern (comme Hydrogen : 1/4 … 1/64, triolets). */
enum class GridResolution(val label: String, val ticks: Int) {
    QUARTER("1/4", 48),
    EIGHTH("1/8", 24),
    SIXTEENTH("1/16", 12),
    THIRTY_SECOND("1/32", 6),
    SIXTY_FOURTH("1/64", 3),
    EIGHTH_TRIPLET("1/8T", 16),
    SIXTEENTH_TRIPLET("1/16T", 8),
    THIRTY_SECOND_TRIPLET("1/32T", 4),
    OFF("Libre", 1),
}

/** Éditions de chanson : fonctions pures (testables, utilisées pour l'annuler/rétablir). */
object SongEdits {

    // ---------------------------------------------------------------- notes

    fun noteAt(pattern: Pattern, position: Int, instrumentId: Int, tolerance: Int = 0): Note? =
        pattern.notes.firstOrNull { it.instrumentId == instrumentId && kotlin.math.abs(it.position - position) <= tolerance }

    /** Ajoute une note (ou la retire si elle existe) ; retourne le nouveau pattern. */
    fun toggleNote(pattern: Pattern, position: Int, instrumentId: Int, velocity: Float = 0.8f, tolerance: Int = 0): Pattern {
        if (position < 0 || position >= pattern.length) return pattern
        val existing = noteAt(pattern, position, instrumentId, tolerance)
        return if (existing != null) {
            pattern.copy(notes = pattern.notes - existing)
        } else {
            pattern.copy(notes = (pattern.notes + Note(position, instrumentId, velocity.coerceIn(0f, 1f))).sortedBy { it.position })
        }
    }

    /** Ajoute ou remplace la note (enregistrement en direct, pads). */
    fun putNote(pattern: Pattern, note: Note): Pattern {
        if (note.position < 0 || note.position >= pattern.length) return pattern
        val others = pattern.notes.filterNot { it.instrumentId == note.instrumentId && it.position == note.position }
        return pattern.copy(notes = (others + note).sortedBy { it.position })
    }

    fun updateNote(pattern: Pattern, old: Note, new: Note): Pattern {
        val i = pattern.notes.indexOf(old)
        if (i < 0) return pattern
        val notes = pattern.notes.toMutableList()
        notes[i] = new
        return pattern.copy(notes = notes.sortedBy { it.position })
    }

    fun clearInstrument(pattern: Pattern, instrumentId: Int): Pattern =
        pattern.copy(notes = pattern.notes.filterNot { it.instrumentId == instrumentId })

    /** Recale toutes les notes sur la grille (« Align to grid » d'Hydrogen). */
    fun quantize(pattern: Pattern, step: Int): Pattern {
        if (step <= 1) return pattern
        val moved = pattern.notes.map { n ->
            var p = ((n.position + step / 2) / step) * step
            if (p >= pattern.length) p = 0
            n.copy(position = p, leadLag = 0f)
        }.distinctBy { it.position to it.instrumentId }
        return pattern.copy(notes = moved.sortedBy { it.position })
    }

    /** Change la longueur : les notes au-delà sont supprimées (comme Hydrogen). */
    fun resize(pattern: Pattern, length: Int, denominator: Int): Pattern {
        val l = length.coerceIn(1, TICKS_PER_BAR * 16)
        return pattern.copy(length = l, denominator = denominator, notes = pattern.notes.filter { it.position < l })
    }

    /** Remplit une ligne d'instrument tous les [step] ticks (outil « remplir » d'Hydrogen). */
    fun fill(pattern: Pattern, instrumentId: Int, step: Int, velocity: Float = 0.8f): Pattern {
        if (step <= 0) return pattern
        var p = clearInstrument(pattern, instrumentId)
        var pos = 0
        val added = mutableListOf<Note>()
        while (pos < p.length) {
            added += Note(pos, instrumentId, velocity)
            pos += step
        }
        p = p.copy(notes = (p.notes + added).sortedBy { it.position })
        return p
    }

    // ------------------------------------------------------------- patterns

    fun uniquePatternName(song: Song, base: String): String {
        val names = song.patterns.map { it.name }.toSet()
        if (base !in names) return base
        var i = 2
        while ("$base $i" in names) i++
        return "$base $i"
    }

    fun replacePattern(song: Song, index: Int, pattern: Pattern): Song {
        if (index !in song.patterns.indices) return song
        val old = song.patterns[index]
        val patterns = song.patterns.toMutableList()
        patterns[index] = pattern
        var virtuals = song.virtualPatterns
        if (old.name != pattern.name) {
            virtuals = virtuals.mapKeys { if (it.key == old.name) pattern.name else it.key }
                .mapValues { e -> e.value.map { if (it == old.name) pattern.name else it } }
        }
        return song.copy(patterns = patterns, virtualPatterns = virtuals)
    }

    fun addPattern(song: Song, baseName: String = "Pattern", length: Int = TICKS_PER_BAR, denominator: Int = 4, at: Int = song.patterns.size): Pair<Song, Int> {
        val name = uniquePatternName(song, baseName)
        val index = at.coerceIn(0, song.patterns.size)
        val patterns = song.patterns.toMutableList()
        patterns.add(index, Pattern(name = name, length = length, denominator = denominator))
        // Les indices de la séquence au-delà du point d'insertion se décalent.
        val sequence = song.sequence.map { col -> col.map { if (it >= index) it + 1 else it } }
        return song.copy(patterns = patterns, sequence = sequence) to index
    }

    fun duplicatePattern(song: Song, index: Int): Pair<Song, Int> {
        val src = song.patterns.getOrNull(index) ?: return song to index
        val (withNew, newIndex) = addPattern(song, src.name, src.length, src.denominator, index + 1)
        val copy = src.copy(name = withNew.patterns[newIndex].name)
        return replacePattern(withNew, newIndex, copy) to newIndex
    }

    fun deletePattern(song: Song, index: Int): Song {
        if (index !in song.patterns.indices) return song
        val name = song.patterns[index].name
        val patterns = song.patterns.toMutableList().also { it.removeAt(index) }
        val sequence = song.sequence.map { col -> col.filter { it != index }.map { if (it > index) it - 1 else it } }
        val virtuals = song.virtualPatterns.filterKeys { it != name }.mapValues { e -> e.value.filter { it != name } }
        return song.copy(patterns = patterns, sequence = sequence, virtualPatterns = virtuals)
    }

    fun movePattern(song: Song, from: Int, to: Int): Song {
        if (from !in song.patterns.indices || to !in song.patterns.indices || from == to) return song
        val order = song.patterns.indices.toMutableList()
        val moved = order.removeAt(from)
        order.add(to, moved)
        val newIndexOf = IntArray(song.patterns.size)
        order.forEachIndexed { newIndex, oldIndex -> newIndexOf[oldIndex] = newIndex }
        return song.copy(
            patterns = order.map { song.patterns[it] },
            sequence = song.sequence.map { col -> col.map { newIndexOf[it] } },
        )
    }

    /**
     * Rang dans [after] du pattern de rang [index] dans [before] (déplacé, décalé par un autre,
     * modifié ou renommé), ou null s'il n'y est plus.
     */
    fun followPattern(before: Song, after: Song, index: Int): Int? {
        val old = before.patterns.getOrNull(index) ?: return null
        if (after.patterns.getOrNull(index)?.name == old.name) return index
        val moved = after.patterns.indexOfFirst { it === old }.takeIf { it >= 0 } ?: after.patterns.indexOfFirst { it.name == old.name }
        if (moved >= 0) return moved
        val onlyRenamed = after.patterns.size == before.patterns.size &&
            after.patterns.indices.all { it == index || after.patterns[it].name == before.patterns[it].name }
        return index.takeIf { onlyRenamed }
    }

    // ------------------------------------------------------------- sequence

    /** Active/désactive un pattern dans une colonne du mode chanson. */
    fun toggleCell(song: Song, column: Int, patternIndex: Int): Song {
        if (patternIndex !in song.patterns.indices || column < 0) return song
        val sequence = song.sequence.toMutableList()
        while (sequence.size <= column) sequence += emptyList<Int>()
        val col = sequence[column]
        sequence[column] = if (patternIndex in col) col - patternIndex else (col + patternIndex).sorted()
        return song.copy(sequence = trimTrailingEmpty(sequence))
    }

    fun setCell(song: Song, column: Int, patternIndex: Int, on: Boolean): Song {
        if (patternIndex !in song.patterns.indices || column < 0) return song
        val sequence = song.sequence.toMutableList()
        while (sequence.size <= column) sequence += emptyList<Int>()
        val col = sequence[column]
        sequence[column] = when {
            on && patternIndex !in col -> (col + patternIndex).sorted()
            !on -> col - patternIndex
            else -> col
        }
        return song.copy(sequence = trimTrailingEmpty(sequence))
    }

    fun insertColumn(song: Song, at: Int): Song {
        val sequence = song.sequence.toMutableList()
        val index = at.coerceIn(0, sequence.size)
        sequence.add(index, emptyList())
        val markers = song.tempoMarkers.map { if (it.column >= index) it.copy(column = it.column + 1) else it }
        val tags = song.tags.map { if (it.column >= index) it.copy(column = it.column + 1) else it }
        return song.copy(sequence = sequence, tempoMarkers = markers, tags = tags)
    }

    fun deleteColumn(song: Song, at: Int): Song {
        if (at !in song.sequence.indices) return song
        val sequence = song.sequence.toMutableList().also { it.removeAt(at) }
        val markers = song.tempoMarkers.filter { it.column != at }.map { if (it.column > at) it.copy(column = it.column - 1) else it }
        val tags = song.tags.filter { it.column != at }.map { if (it.column > at) it.copy(column = it.column - 1) else it }
        return song.copy(sequence = trimTrailingEmpty(sequence), tempoMarkers = markers, tags = tags)
    }

    fun duplicateColumn(song: Song, at: Int): Song {
        if (at !in song.sequence.indices) return song
        val sequence = song.sequence.toMutableList()
        sequence.add(at + 1, song.sequence[at])
        val shifted = insertColumn(song, at + 1)
        return shifted.copy(sequence = sequence)
    }

    private fun trimTrailingEmpty(sequence: List<List<Int>>): List<List<Int>> {
        var end = sequence.size
        while (end > 0 && sequence[end - 1].isEmpty()) end--
        return sequence.subList(0, end).toList()
    }

    fun setTempoMarker(song: Song, column: Int, bpm: Float?): Song {
        val others = song.tempoMarkers.filter { it.column != column }
        val markers = if (bpm == null) others else (others + TempoMarker(column, bpm.coerceIn(10f, 400f))).sortedBy { it.column }
        return song.copy(tempoMarkers = markers, isTimelineActivated = song.isTimelineActivated || bpm != null)
    }

    // ---------------------------------------------------------- instruments

    fun updateInstrument(song: Song, index: Int, transform: (Instrument) -> Instrument): Song {
        if (index !in song.instruments.indices) return song
        val list = song.instruments.toMutableList()
        list[index] = transform(list[index])
        return song.copy(instruments = list)
    }

    /** Vrai si passer de [a] à [b] demande de recharger des échantillons, et pas seulement de changer des réglages. */
    fun samplesDiffer(a: Song, b: Song): Boolean =
        a.components != b.components || a.instruments.size != b.instruments.size || a.instruments.indices.any { i ->
            val x = a.instruments[i]
            val y = b.instruments[i]
            x.components != y.components || x.drumkitPath != y.drumkitPath || x.drumkitName != y.drumkitName
        }

    /** Instruments à charger dans le moteur : volume des composants du kit (componentList d'Hydrogen) compris dans leur gain. */
    fun instrumentsForEngine(song: Song): List<Instrument> = song.instruments.map { inst ->
        inst.copy(components = inst.components.map { c ->
            c.copy(gain = c.gain * (song.components.firstOrNull { it.id == c.componentId }?.volume ?: 1f))
        })
    }

    /**
     * Remplace le kit de la chanson. Comme Hydrogen 1.2, les notes gardent
     * l'identifiant de leur instrument : le n-ième instrument du nouveau kit
     * reprend les notes du n-ième de l'ancien (mixage et effets conservés).
     * Nouveau kit plus petit : les instruments en trop restent, avec leurs sons,
     * jusqu'au dernier qui a des notes (« Keep instruments » d'Hydrogen). Chacun
     * garde ainsi son rang, que reprendra un kit plus grand.
     */
    fun replaceKit(song: Song, kit: Drumkit): Song {
        val oldIds = song.instruments.map { it.id }
        val newInstruments = kit.instruments.mapIndexed { i, inst ->
            val previous = song.instruments.getOrNull(i)
            inst.copy(
                id = oldIds.getOrNull(i) ?: inst.id,
                drumkitName = kit.name,
                drumkitPath = kit.directory,
                compressor = previous?.compressor ?: inst.compressor,
                reverb = previous?.reverb ?: inst.reverb,
            )
        }
        // Instruments supplémentaires : identifiants libres au-delà des anciens.
        var nextId = (oldIds.maxOrNull() ?: -1) + 1
        val fixed = newInstruments.mapIndexed { i, inst ->
            if (i < oldIds.size) inst else inst.copy(id = nextId++)
        }
        val written = song.patterns.flatMapTo(HashSet()) { p -> p.notes.map { it.instrumentId } }
        val kept = song.instruments.drop(kit.instruments.size).dropLastWhile { it.id !in written }
        val instruments = fixed + kept
        // Volumes de composants : ceux du kit, et ceux qu'il n'a pas mais dont se servent les instruments gardés.
        val missing = kept.flatMap { it.components }.map { it.componentId }.toSet() - kit.components.map { it.id }.toSet()
        val validIds = instruments.map { it.id }.toSet()
        val patterns = song.patterns.map { p -> p.copy(notes = p.notes.filter { it.instrumentId in validIds }) }
        return song.copy(
            instruments = instruments,
            components = kit.components + song.components.filter { it.id in missing },
            patterns = patterns,
            lastLoadedDrumkitName = kit.name,
            lastLoadedDrumkitPath = kit.directory,
        )
    }

    /** Nouvelle chanson vide avec le kit donné (un pattern 4/4, mode pattern). */
    fun newSong(kit: Drumkit?): Song {
        val base = Song(
            name = "Sans titre",
            patterns = listOf(Pattern(name = "Pattern 1")),
            sequence = listOf(listOf(0)),
        )
        return if (kit == null) base else replaceKit(base, kit).copy(
            instruments = kit.instruments.map { it.copy(drumkitName = kit.name, drumkitPath = kit.directory) },
        )
    }
}
