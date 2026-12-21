package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PatternTest {

    private fun newPattern(instruments: Int = 2) =
        Pattern(List(instruments) { it })

    @Test
    fun `renommage nettoyé borné et réinitialisable`() {
        val pattern = newPattern()
        assertEquals(null, pattern.name)

        pattern.rename("  Intro  ")
        assertEquals("Intro", pattern.name)

        pattern.rename("x".repeat(Pattern.MAX_NAME_LENGTH + 10))
        assertEquals(Pattern.MAX_NAME_LENGTH, pattern.name?.length)

        pattern.rename("   ")
        assertEquals(null, pattern.name)
    }

    @Test
    fun `nombre d'étapes par mesure selon la signature`() {
        val pattern = newPattern()
        assertEquals(16, pattern.stepsPerBar) // 4/4 par défaut
        assertEquals(16, pattern.totalSteps)

        pattern.setTimeSignature(3, 4, 1)
        assertEquals(12, pattern.stepsPerBar)

        pattern.setTimeSignature(6, 8, 1)
        assertEquals(12, pattern.stepsPerBar)

        pattern.setTimeSignature(7, 16, 1)
        assertEquals(7, pattern.stepsPerBar)

        pattern.setTimeSignature(5, 8, 1)
        assertEquals(10, pattern.stepsPerBar)
    }

    @Test
    fun `longueur totale en mesures`() {
        val pattern = newPattern()
        pattern.setTimeSignature(4, 4, 4)
        assertEquals(64, pattern.totalSteps)

        pattern.setTimeSignature(3, 4, 2)
        assertEquals(24, pattern.totalSteps)
    }

    @Test
    fun `changement de signature conserve les notes dans les nouvelles bornes`() {
        val pattern = newPattern()
        pattern.setVelocity(0, 0, 0.9f)
        pattern.setVelocity(15, 1, 0.5f)

        pattern.setTimeSignature(4, 4, 2) // agrandissement : notes conservées
        assertEquals(0.9f, pattern.getVelocity(0, 0), 0.0001f)
        assertEquals(0.5f, pattern.getVelocity(15, 1), 0.0001f)
        assertEquals(32, pattern.totalSteps)

        pattern.setTimeSignature(2, 4, 1) // réduction à 8 étapes : la note 15 disparaît
        assertEquals(8, pattern.totalSteps)
        assertEquals(0.9f, pattern.getVelocity(0, 0), 0.0001f)
        assertEquals(0f, pattern.getVelocity(15, 1), 0.0001f)
    }

    @Test
    fun `vélocité bornée et effacement`() {
        val pattern = newPattern()
        pattern.setVelocity(3, 1, 2f)
        assertEquals(1f, pattern.getVelocity(3, 1), 0.0001f)
        pattern.setVelocity(3, 1, 0f)
        assertEquals(0f, pattern.getVelocity(3, 1), 0.0001f)
    }

    @Test
    fun `accès hors bornes retourne zéro`() {
        val pattern = newPattern()
        assertEquals(0f, pattern.getVelocity(99, 0), 0.0001f)
        assertEquals(0f, pattern.getVelocity(0, 99), 0.0001f)
    }

    @Test
    fun `forEachNote ne visite que les notes actives`() {
        val pattern = newPattern(instruments = 3)
        pattern.setVelocity(2, 0, 0.7f)
        pattern.setVelocity(5, 2, 1f)
        val notes = mutableListOf<Triple<Int, Int, Float>>()
        pattern.forEachNote { step, index, velocity ->
            notes.add(Triple(step, index, velocity))
        }
        assertEquals(2, notes.size)
        assertTrue(notes.contains(Triple(2, 0, 0.7f)))
        assertTrue(notes.contains(Triple(5, 2, 1f)))
    }

    @Test
    fun `clear efface toutes les notes`() {
        val pattern = newPattern()
        pattern.setVelocity(1, 0, 0.5f)
        pattern.clear()
        assertEquals(0f, pattern.getVelocity(1, 0), 0.0001f)
    }

    @Test
    fun `isEmpty détecte les notes actives`() {
        val pattern = newPattern()
        assertTrue(pattern.isEmpty())
        pattern.setVelocity(1, 0, 0.5f)
        assertTrue(!pattern.isEmpty())
        pattern.clear()
        assertTrue(pattern.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `signature invalide rejetée`() {
        newPattern().setTimeSignature(4, 3, 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `trop d'instruments refusé`() {
        Pattern(List(Pattern.MAX_INSTRUMENTS + 1) { it })
    }

    @Test
    fun `pattern le plus long autorisé tient dans la limite native`() {
        val pattern = newPattern()
        pattern.setTimeSignature(Pattern.MAX_NUMERATOR, 4, Pattern.MAX_BARS)
        assertEquals(192, pattern.totalSteps)
        assertTrue(pattern.totalSteps <= Pattern.MAX_STEPS)
    }

    @Test
    fun `changement de kit conserve les notes par position`() {
        // Scénario réel : on importe un AUTRE kit (ids différents).
        val pattern = Pattern(listOf(0, 1, 2))
        pattern.setVelocity(0, 0, 0.9f)
        pattern.setVelocity(5, 1, 0.7f)
        pattern.setVelocity(7, 2, 1f)

        pattern.setInstrumentIds(listOf(4, 5, 6))

        assertEquals(listOf(4, 5, 6), pattern.instrumentIds)
        assertEquals(0.9f, pattern.getVelocity(0, 0), 0.0001f)
        assertEquals(0.7f, pattern.getVelocity(5, 1), 0.0001f)
        assertEquals(1f, pattern.getVelocity(7, 2), 0.0001f)
    }

    @Test
    fun `kit plus petit tronque les colonnes au-delà`() {
        val pattern = Pattern(listOf(0, 1, 2))
        pattern.setVelocity(3, 0, 0.9f)
        pattern.setVelocity(3, 2, 0.7f)

        pattern.setInstrumentIds(listOf(0))

        assertEquals(0.9f, pattern.getVelocity(3, 0), 0.0001f)
        assertEquals(0f, pattern.getVelocity(3, 2), 0.0001f)
        assertEquals(1, pattern.instrumentIds.size)
    }

    @Test
    fun `kit plus grand ajoute des colonnes vides`() {
        val pattern = Pattern(listOf(0))
        pattern.setVelocity(2, 0, 0.8f)

        pattern.setInstrumentIds(listOf(0, 1, 2, 3))

        assertEquals(0.8f, pattern.getVelocity(2, 0), 0.0001f)
        assertEquals(0f, pattern.getVelocity(2, 3), 0.0001f)
        assertEquals(4, pattern.instrumentIds.size)
    }

    @Test
    fun `changement de kit ne touche pas à la signature`() {
        val pattern = Pattern(listOf(0, 1))
        pattern.setTimeSignature(3, 4, 2)

        pattern.setInstrumentIds(listOf(7, 8))

        assertEquals(3, pattern.numerator)
        assertEquals(2, pattern.bars)
        assertEquals(24, pattern.totalSteps)
    }
}
