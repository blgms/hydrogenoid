package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongTest {

    @Test
    fun `ajout déplacement et répétitions des segments`() {
        val song = Song()
        song.addSegment(0)
        song.addSegment(1)
        song.addSegment(2, index = 1)

        assertEquals(listOf(0, 2, 1), song.segments.map { it.patternIndex })
        song.moveSegment(0, 2)
        assertEquals(listOf(2, 1, 0), song.segments.map { it.patternIndex })
        song.setRepetitions(1, 4)
        assertEquals(4, song.segments[1].repetitions)
        song.setRepetitions(1, 99)
        assertEquals(SongSegment.MAX_REPETITIONS, song.segments[1].repetitions)
    }

    @Test
    fun `les références suivent les patterns insérés et supprimés`() {
        val song = Song(mutableListOf(SongSegment(0), SongSegment(2), SongSegment(3)))
        song.onPatternInserted(1)
        assertEquals(listOf(0, 3, 4), song.segments.map { it.patternIndex })
        song.onPatternRemoved(0)
        assertEquals(listOf(2, 3), song.segments.map { it.patternIndex })
        assertTrue(song.usesPattern(2))
        assertFalse(song.usesPattern(0))
    }

    @Test
    fun `sanitize supprime les références hors limites`() {
        val song = Song(mutableListOf(SongSegment(0), SongSegment(4), SongSegment(2)))
        song.sanitize(3)
        assertEquals(listOf(0, 2), song.segments.map { it.patternIndex })
    }
}
