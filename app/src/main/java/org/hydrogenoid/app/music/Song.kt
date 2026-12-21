package org.hydrogenoid.app.music

data class SongColumn(
    val patternIndices: List<Int>,
) {
    init {
        require(patternIndices.isNotEmpty()) { "Colonne vide" }
        require(patternIndices.all { it >= 0 }) { "Index de pattern invalide" }
        require(patternIndices.distinct().size == patternIndices.size) { "Pattern dupliqué" }
    }

    fun resolvedPatterns(patterns: List<Pattern>): List<Pattern> =
        patternIndices.mapNotNull { patterns.getOrNull(it) }

    fun longestPattern(patterns: List<Pattern>): Pattern? =
        resolvedPatterns(patterns).maxByOrNull { it.totalSteps }

    fun totalSteps(patterns: List<Pattern>): Int =
        longestPattern(patterns)?.totalSteps ?: 0

    fun mergedNotes(patterns: List<Pattern>): Map<Pair<Int, Int>, Float> {
        val merged = mutableMapOf<Pair<Int, Int>, Float>()
        resolvedPatterns(patterns).forEach { pattern ->
            pattern.forEachNote { step, instrumentIndex, velocity ->
                val key = step to pattern.instrumentIds[instrumentIndex]
                merged[key] = maxOf(merged[key] ?: 0f, velocity)
            }
        }
        return merged
    }
}

class Song(
    val columns: MutableList<SongColumn> = mutableListOf(),
) {
    fun addColumn(patternIndex: Int, index: Int = columns.size) {
        require(patternIndex >= 0) { "Index de pattern invalide" }
        require(columns.size < MAX_COLUMNS) { "Trop de colonnes" }
        columns.add(index.coerceIn(0, columns.size), SongColumn(listOf(patternIndex)))
    }

    fun removeColumn(index: Int) {
        if (index in columns.indices) columns.removeAt(index)
    }

    fun moveColumn(from: Int, to: Int) {
        if (from !in columns.indices || to !in columns.indices || from == to) return
        val column = columns.removeAt(from)
        columns.add(to, column)
    }

    fun togglePattern(columnIndex: Int, patternIndex: Int): Boolean {
        if (columnIndex !in columns.indices || patternIndex < 0) return false
        val column = columns[columnIndex]
        if (patternIndex in column.patternIndices) {
            if (column.patternIndices.size == 1) return false
            columns[columnIndex] = SongColumn(column.patternIndices.filterNot { it == patternIndex })
        } else {
            columns[columnIndex] = SongColumn((column.patternIndices + patternIndex).sorted())
        }
        return true
    }

    fun usesPattern(patternIndex: Int): Boolean =
        columns.any { patternIndex in it.patternIndices }

    fun onPatternInserted(index: Int) {
        val updated = columns.map { column ->
            SongColumn(column.patternIndices.map { patternIndex ->
                if (patternIndex >= index) patternIndex + 1 else patternIndex
            })
        }
        columns.clear()
        columns.addAll(updated)
    }

    fun onPatternRemoved(index: Int) {
        val updated = columns.mapNotNull { column ->
            val remapped = column.patternIndices.mapNotNull { patternIndex ->
                when {
                    patternIndex == index -> null
                    patternIndex > index -> patternIndex - 1
                    else -> patternIndex
                }
            }.distinct().sorted()
            if (remapped.isEmpty()) null else SongColumn(remapped)
        }
        columns.clear()
        columns.addAll(updated)
    }

    fun sanitize(patternCount: Int) {
        val updated = columns.mapNotNull { column ->
            val valid = column.patternIndices.filter { it in 0 until patternCount }.distinct().sorted()
            if (valid.isEmpty()) null else SongColumn(valid)
        }
        columns.clear()
        columns.addAll(updated.take(MAX_COLUMNS))
    }

    companion object {
        const val MAX_COLUMNS = 128
    }
}
