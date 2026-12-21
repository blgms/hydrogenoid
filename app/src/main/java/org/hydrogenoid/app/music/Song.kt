package org.hydrogenoid.app.music

data class SongSegment(
    val patternIndex: Int,
    val repetitions: Int = 1,
) {
    init {
        require(patternIndex >= 0) { "Index de pattern invalide" }
        require(repetitions in 1..MAX_REPETITIONS) { "Nombre de répétitions invalide" }
    }

    companion object {
        const val MAX_REPETITIONS = 16
    }
}

class Song(
    val segments: MutableList<SongSegment> = mutableListOf(),
) {
    fun addSegment(patternIndex: Int, index: Int = segments.size) {
        require(patternIndex >= 0) { "Index de pattern invalide" }
        require(segments.size < MAX_SEGMENTS) { "Trop de segments" }
        segments.add(index.coerceIn(0, segments.size), SongSegment(patternIndex))
    }

    fun removeSegment(index: Int) {
        if (index in segments.indices) segments.removeAt(index)
    }

    fun moveSegment(from: Int, to: Int) {
        if (from !in segments.indices || to !in segments.indices || from == to) return
        val segment = segments.removeAt(from)
        segments.add(to, segment)
    }

    fun setRepetitions(index: Int, repetitions: Int) {
        if (index !in segments.indices) return
        segments[index] = segments[index].copy(
            repetitions = repetitions.coerceIn(1, SongSegment.MAX_REPETITIONS),
        )
    }

    fun setPatternIndex(index: Int, patternIndex: Int) {
        if (index !in segments.indices || patternIndex < 0) return
        segments[index] = segments[index].copy(patternIndex = patternIndex)
    }

    fun usesPattern(patternIndex: Int): Boolean = segments.any { it.patternIndex == patternIndex }

    fun onPatternInserted(index: Int) {
        segments.replaceAll { segment ->
            if (segment.patternIndex >= index) {
                segment.copy(patternIndex = segment.patternIndex + 1)
            } else {
                segment
            }
        }
    }

    fun onPatternRemoved(index: Int) {
        segments.removeAll { it.patternIndex == index }
        segments.replaceAll { segment ->
            if (segment.patternIndex > index) {
                segment.copy(patternIndex = segment.patternIndex - 1)
            } else {
                segment
            }
        }
    }

    fun sanitize(patternCount: Int) {
        segments.removeAll { it.patternIndex !in 0 until patternCount }
        while (segments.size > MAX_SEGMENTS) segments.removeAt(segments.lastIndex)
    }

    companion object {
        const val MAX_SEGMENTS = 128
    }
}
