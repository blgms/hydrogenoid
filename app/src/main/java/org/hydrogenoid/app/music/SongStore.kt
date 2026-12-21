package org.hydrogenoid.app.music

import java.io.File

object SongStore {

    fun save(file: File, song: Song) {
        val sb = StringBuilder("v1\n")
        song.segments.forEachIndexed { index, segment ->
            sb.append("segment=$index;${segment.patternIndex};${segment.repetitions}\n")
        }
        file.writeText(sb.toString())
    }

    fun read(file: File): Song? {
        if (!file.isFile) return null
        val segments = sortedMapOf<Int, SongSegment>()
        runCatching {
            file.forEachLine { line ->
                if (!line.startsWith("segment=")) return@forEachLine
                val parts = line.substringAfter('=').split(';')
                if (parts.size != 3) return@forEachLine
                val index = parts[0].toIntOrNull() ?: return@forEachLine
                val patternIndex = parts[1].toIntOrNull() ?: return@forEachLine
                val repetitions = parts[2].toIntOrNull() ?: return@forEachLine
                if (index >= 0 && patternIndex >= 0) {
                    segments[index] = SongSegment(
                        patternIndex,
                        repetitions.coerceIn(1, SongSegment.MAX_REPETITIONS),
                    )
                }
            }
        }
        return Song(segments.values.take(Song.MAX_SEGMENTS).toMutableList())
    }
}
