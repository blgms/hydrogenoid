package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PatternStoreTest {

    @Test
    fun `roundtrip sauvegarde puis lecture`() {
        val file = Files.createTempFile("patterns", ".txt").toFile()
        val patterns = Array(2) { Pattern(listOf(0, 1, 2)) }
        patterns[0].setTimeSignature(3, 4, 2)
        patterns[0].rename("  Intro été; 100% +  ")
        patterns[0].setVelocity(0, 0, 0.9f)
        patterns[0].setVelocity(23, 2, 1f)
        patterns[1].setVelocity(5, 1, 0.7f)

        PatternStore.save(file, patterns, currentIndex = 1, bpm = 140, kitDirName = "demo")

        val fresh = Array(2) { Pattern(listOf(0, 1, 2)) }
        val saved = PatternStore.read(file)!!
        PatternStore.apply(saved, fresh)

        assertEquals(1, saved.currentIndex)
        assertEquals(2, saved.patternCount)
        assertEquals(140, saved.bpm)
        assertEquals("demo", saved.kitDirName)
        assertEquals("Intro été; 100% +", fresh[0].name)
        assertEquals(null, fresh[1].name)
        assertEquals(3, fresh[0].numerator)
        assertEquals(2, fresh[0].bars)
        assertEquals(0.9f, fresh[0].getVelocity(0, 0), 0.0001f)
        assertEquals(1f, fresh[0].getVelocity(23, 2), 0.0001f)
        assertEquals(0.7f, fresh[1].getVelocity(5, 1), 0.0001f)
        assertEquals(4, fresh[1].numerator)
    }

    @Test
    fun `liste dynamique et patterns vides conservés`() {
        val file = Files.createTempFile("patterns", ".txt").toFile()
        val patterns = mutableListOf(
            Pattern(listOf(0)),
            Pattern(listOf(0)),
            Pattern(listOf(0)),
        )
        patterns[1].setTimeSignature(6, 8, 1)
        PatternStore.save(file, patterns, currentIndex = 2, bpm = 120, kitDirName = null)

        val saved = PatternStore.read(file)!!
        val restored = MutableList(saved.patternCount) { Pattern(listOf(0)) }
        PatternStore.apply(saved, restored)

        assertEquals(3, saved.patternCount)
        assertEquals(3, restored.size)
        assertEquals(6, restored[1].numerator)
        assertEquals(8, restored[1].denominator)
        assertTrue(restored[1].isEmpty())
    }

    @Test
    fun `ancienne sauvegarde v1 sans nom reste compatible`() {
        val file = Files.createTempFile("patterns-v1", ".txt").toFile()
        file.writeText("v1\nbpm=120\ncurrent=0\npattern=0;4;4;1\nnote=0;0;0;0.8\n")

        val saved = PatternStore.read(file)!!
        val restored = Array(1) { Pattern(listOf(0)) }
        PatternStore.apply(saved, restored)

        assertTrue(saved.names.isEmpty())
        assertNull(restored[0].name)
        assertEquals(0.8f, restored[0].getVelocity(0, 0), 0.0001f)
    }

    @Test
    fun `fichier absent retourne null`() {
        assertNull(PatternStore.read(File("/nonexistent/patterns.txt")))
    }

    @Test
    fun `fichier corrompu ne fait pas planter`() {
        val file = Files.createTempFile("patterns", ".txt").toFile()
        file.writeText("v1\nbpm=abc\npattern=xx;yy\nnote=1;2\ngarbage line\nnote=0;3;1;0.5\n")
        val patterns = Array(1) { Pattern(listOf(0, 1)) }
        val saved = PatternStore.read(file)!!
        PatternStore.apply(saved, patterns)
        assertEquals(120, saved.bpm) // valeur par défaut
        assertEquals(0.5f, patterns[0].getVelocity(3, 1), 0.0001f) // ligne valide lue
    }
}
