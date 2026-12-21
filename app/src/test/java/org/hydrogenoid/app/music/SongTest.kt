package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongTest {

    @Test
    fun `ajout et déplacement des colonnes`() {
        val song = Song()
        song.addColumn(0)
        song.addColumn(1)
        song.addColumn(2, index = 1)

        assertEquals(listOf(listOf(0), listOf(2), listOf(1)), song.columns.map { it.patternIndices })
        song.moveColumn(0, 2)
        assertEquals(listOf(listOf(2), listOf(1), listOf(0)), song.columns.map { it.patternIndices })
    }

    @Test
    fun `bascule des patterns sans colonne vide`() {
        val song = Song(mutableListOf(SongColumn(listOf(0))))

        assertFalse(song.togglePattern(0, 0))
        assertTrue(song.togglePattern(0, 1))
        assertEquals(listOf(0, 1), song.columns[0].patternIndices)
        assertTrue(song.togglePattern(0, 0))
        assertEquals(listOf(1), song.columns[0].patternIndices)
        assertFalse(song.togglePattern(9, 0))
    }

    @Test
    fun `les références suivent les patterns insérés et supprimés`() {
        val song = Song(mutableListOf(
            SongColumn(listOf(0)),
            SongColumn(listOf(2, 3)),
            SongColumn(listOf(3)),
        ))
        song.onPatternInserted(1)
        assertEquals(listOf(listOf(0), listOf(3, 4), listOf(4)), song.columns.map { it.patternIndices })

        song.onPatternRemoved(0)
        assertEquals(listOf(listOf(2, 3), listOf(3)), song.columns.map { it.patternIndices })
        assertTrue(song.usesPattern(2))
        assertFalse(song.usesPattern(0))
    }

    @Test
    fun `sanitize supprime les références hors limites et les colonnes vides`() {
        val song = Song(mutableListOf(
            SongColumn(listOf(0, 4)),
            SongColumn(listOf(4)),
            SongColumn(listOf(2)),
        ))
        song.sanitize(3)
        assertEquals(listOf(listOf(0), listOf(2)), song.columns.map { it.patternIndices })
    }

    @Test
    fun `colonne composite utilise le plus long pattern et fusionne les notes`() {
        val short = Pattern(listOf(0, 1))
        short.setVelocity(0, 0, 0.4f)
        short.setVelocity(3, 1, 0.8f)
        val long = Pattern(listOf(0, 1))
        long.setTimeSignature(4, 4, 2)
        long.setVelocity(0, 0, 0.9f)
        long.setVelocity(20, 1, 0.7f)
        val patterns = listOf(short, long)
        val column = SongColumn(listOf(0, 1))

        assertEquals(32, column.totalSteps(patterns))
        assertEquals(long, column.longestPattern(patterns))
        val notes = column.mergedNotes(patterns)
        assertEquals(3, notes.size)
        assertEquals(0.9f, notes[0 to 0]!!, 0.0001f)
        assertEquals(0.8f, notes[3 to 1]!!, 0.0001f)
        assertEquals(0.7f, notes[20 to 1]!!, 0.0001f)
    }
}
