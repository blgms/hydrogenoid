package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SongStoreTest {

    @Test
    fun `roundtrip de la grille`() {
        val file = Files.createTempFile("song", ".txt").toFile()
        val song = Song(mutableListOf(
            SongColumn(listOf(0, 2)),
            SongColumn(listOf(1)),
            SongColumn(listOf(2, 3)),
        ))
        SongStore.save(file, song)

        val restored = SongStore.read(file)!!
        assertEquals(song.columns, restored.columns)
        assertEquals("v2", file.readLines().first())
    }

    @Test
    fun `ancienne timeline migrée en colonnes avec répétitions développées`() {
        val file = Files.createTempFile("song-v1", ".txt").toFile()
        file.writeText("v1\nsegment=0;2;3\nsegment=1;0;1\n")

        val restored = SongStore.read(file)!!
        assertEquals(
            listOf(listOf(2), listOf(2), listOf(2), listOf(0)),
            restored.columns.map { it.patternIndices },
        )
    }

    @Test
    fun `fichier absent et fichier vide`() {
        assertNull(SongStore.read(File("/nonexistent/song.txt")))
        val file = Files.createTempFile("song", ".txt").toFile()
        file.writeText("v2\n")
        assertTrue(SongStore.read(file)!!.columns.isEmpty())
    }

    @Test
    fun `les lignes corrompues sont ignorées`() {
        val file = Files.createTempFile("song", ".txt").toFile()
        file.writeText("v2\ncolumn=0;2,0,1\ncolumn=xx;1\ncolumn=1;3;99\ncolumn=2;\ngarbage\n")
        val song = SongStore.read(file)!!
        assertEquals(1, song.columns.size)
        assertEquals(listOf(0, 1, 2), song.columns[0].patternIndices)
    }
}
