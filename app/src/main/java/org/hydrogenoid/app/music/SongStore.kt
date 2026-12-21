package org.hydrogenoid.app.music

import java.io.File

object SongStore {

    fun save(file: File, song: Song) {
        val sb = StringBuilder("v2\n")
        song.columns.forEachIndexed { index, column ->
            sb.append("column=$index;${column.patternIndices.joinToString(",")}\n")
        }
        file.writeText(sb.toString())
    }

    fun read(file: File): Song? {
        if (!file.isFile) return null
        val isCurrentFormat = file.bufferedReader().use { it.readLine()?.trim() } == "v2"
        val columns = sortedMapOf<Int, SongColumn>()
        val legacySegments = sortedMapOf<Int, Pair<Int, Int>>()
        runCatching {
            file.forEachLine { line ->
                if (isCurrentFormat && line.startsWith("column=")) {
                    val parts = line.substringAfter('=').split(';', limit = 2)
                    if (parts.size != 2) return@forEachLine
                    val index = parts[0].toIntOrNull() ?: return@forEachLine
                    val parsed = parts[1].split(',').map { it.toIntOrNull() }
                    if (index < 0 || parsed.any { it == null || it < 0 }) return@forEachLine
                    val patternIndices = parsed.filterNotNull().distinct().sorted()
                    if (patternIndices.isNotEmpty()) {
                        columns[index] = SongColumn(patternIndices)
                    }
                } else if (!isCurrentFormat && line.startsWith("segment=")) {
                    val parts = line.substringAfter('=').split(';')
                    if (parts.size != 3) return@forEachLine
                    val index = parts[0].toIntOrNull() ?: return@forEachLine
                    val patternIndex = parts[1].toIntOrNull() ?: return@forEachLine
                    val repetitions = parts[2].toIntOrNull() ?: return@forEachLine
                    if (index >= 0 && patternIndex >= 0) {
                        legacySegments[index] = patternIndex to repetitions.coerceIn(1, 16)
                    }
                }
            }
        }
        if (isCurrentFormat) {
            return Song(columns.values.take(Song.MAX_COLUMNS).toMutableList())
        }
        val migrated = mutableListOf<SongColumn>()
        for ((patternIndex, repetitions) in legacySegments.values) {
            repeat(repetitions) {
                if (migrated.size < Song.MAX_COLUMNS) {
                    migrated.add(SongColumn(listOf(patternIndex)))
                }
            }
            if (migrated.size >= Song.MAX_COLUMNS) break
        }
        return Song(migrated)
    }
}
