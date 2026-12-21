package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SongStoreTest {

    @Test
    fun `roundtrip de la timeline`() {
        val file = Files.createTempFile("song", ".txt").toFile()
        val song = Song(mutableListOf(SongSegment(2, 3), SongSegment(0, 1), SongSegment(1, 16)))
        SongStore.save(file, song)

        val restored = SongStore.read(file)!!
        assertEquals(3, restored.segments.size)
        assertEquals(SongSegment(2, 3), restored.segments[0])
        assertEquals(SongSegment(0, 1), restored.segments[1])
        assertEquals(SongSegment(1, 16), restored.segments[2])
    }

    @Test
    fun `fichier absent et fichier vide`() {
        assertNull(SongStore.read(File("/nonexistent/song.txt")))
        val file = Files.createTempFile("song", ".txt").toFile()
        file.writeText("v1\n")
        assertTrue(SongStore.read(file)!!.segments.isEmpty())
    }

    @Test
    fun `les lignes corrompues sont ignorées`() {
        val file = Files.createTempFile("song", ".txt").toFile()
        file.writeText("v1\nsegment=0;2;4\nsegment=xx;1;2\nsegment=1;3;99\ngarbage\n")
        val song = SongStore.read(file)!!
        assertEquals(2, song.segments.size)
        assertEquals(SongSegment(2, 4), song.segments[0])
        assertEquals(SongSegment.MAX_REPETITIONS, song.segments[1].repetitions)
    }
}
