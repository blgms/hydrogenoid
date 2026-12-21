package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Test

class PatternRemapperTest {

    private val kitA = listOf(0 to "Kick", 1 to "Snare", 2 to "Hat")
    private val kitB = listOf(0 to "Kick", 1 to "Snare", 2 to "Hat", 3 to "Clap")

    private fun patternWithNotes(instruments: List<Pair<Int, String>>): Pattern {
        val pattern = Pattern(instruments.map { it.first })
        pattern.setTimeSignature(3, 4, 2) // 24 steps
        pattern.setVelocity(0, 0, 0.9f)
        pattern.setVelocity(5, 1, 0.7f)
        pattern.setVelocity(23, 2, 1f)
        return pattern
    }

    @Test
    fun `même kit réimporté, notes et signature conservées`() {
        val old = arrayOf(patternWithNotes(kitA))
        val remapped = PatternRemapper.remap(old, kitA, kitA)

        val pattern = remapped[0]
        assertEquals(3, pattern.numerator)
        assertEquals(4, pattern.denominator)
        assertEquals(2, pattern.bars)
        assertEquals(0.9f, pattern.getVelocity(0, 0), 0.0001f)
        assertEquals(0.7f, pattern.getVelocity(5, 1), 0.0001f)
        assertEquals(1f, pattern.getVelocity(23, 2), 0.0001f)
    }

    @Test
    fun `kit enrichi, notes conservées par nom et nouvel instrument vide`() {
        val old = arrayOf(patternWithNotes(kitA))
        val remapped = PatternRemapper.remap(old, kitA, kitB)

        val pattern = remapped[0]
        assertEquals(0.9f, pattern.getVelocity(0, 0), 0.0001f)
        assertEquals(0.7f, pattern.getVelocity(5, 1), 0.0001f)
        assertEquals(0f, pattern.getVelocity(0, 3), 0.0001f) // Clap : pas de note
    }

    @Test
    fun `instrument renommé, ses notes perdues et les autres conservées`() {
        val kitRenamed = listOf(0 to "GrosseCaisse", 1 to "Snare", 2 to "Hat")
        val old = arrayOf(patternWithNotes(kitA))
        val remapped = PatternRemapper.remap(old, kitA, kitRenamed)

        val pattern = remapped[0]
        assertEquals(0f, pattern.getVelocity(0, 0), 0.0001f) // Kick renommé
        assertEquals(0.7f, pattern.getVelocity(5, 1), 0.0001f)
        assertEquals(1f, pattern.getVelocity(23, 2), 0.0001f)
    }

    @Test
    fun `plusieurs patterns remappés indépendamment`() {
        val old = arrayOf(patternWithNotes(kitA), Pattern(kitA.map { it.first }))
        old[1].setVelocity(2, 1, 0.5f)
        val remapped = PatternRemapper.remap(old, kitA, kitB)

        assertEquals(0.9f, remapped[0].getVelocity(0, 0), 0.0001f)
        assertEquals(0.5f, remapped[1].getVelocity(2, 1), 0.0001f)
        assertEquals(4, remapped[1].numerator) // pattern 2 restée à 4/4
    }
}
