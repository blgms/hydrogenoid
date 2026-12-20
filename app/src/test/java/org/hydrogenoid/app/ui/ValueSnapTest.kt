package org.hydrogenoid.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ValueSnapTest {

    @Test
    fun `les valeurs déjà sur la grille sont inchangées`() {
        assertEquals(1f, ValueSnap.snap(1f, 0f, 1.5f, 0.05f), 0.0001f)
        assertEquals(0.2f, ValueSnap.snap(0.2f, -1f, 1f, 0.05f), 0.0001f)
        assertEquals(-1f, ValueSnap.snap(-1f, -1f, 1f, 0.05f), 0.0001f)
    }

    @Test
    fun `les valeurs de kits Hydrogen sont alignées sur la grille`() {
        // Valeurs réelles relevées dans GMRockKit.
        assertEquals(1f, ValueSnap.snap(1.02155f, 0f, 1.5f, 0.05f), 0.0001f)
        assertEquals(0.7f, ValueSnap.snap(0.685345f, 0f, 1.5f, 0.05f), 0.0001f)
        assertEquals(1.05f, ValueSnap.snap(1.04741f, 0f, 1.5f, 0.05f), 0.0001f)
        // pan = panR - panL = 0.48 - 0.56 = -0.08
        assertEquals(-0.1f, ValueSnap.snap(-0.08f, -1f, 1f, 0.05f), 0.0001f)
    }

    @Test
    fun `les valeurs hors bornes sont bornées`() {
        assertEquals(1.5f, ValueSnap.snap(2f, 0f, 1.5f, 0.05f), 0.0001f)
        assertEquals(-1f, ValueSnap.snap(-2f, -1f, 1f, 0.05f), 0.0001f)
    }

    @Test
    fun `les valeurs non finies retombent sur la borne basse`() {
        assertEquals(0f, ValueSnap.snap(Float.NaN, 0f, 1.5f, 0.05f), 0.0001f)
        assertEquals(-1f, ValueSnap.snap(Float.POSITIVE_INFINITY, -1f, 1f, 0.05f), 0.0001f)
        assertEquals(0f, ValueSnap.snap(Float.NEGATIVE_INFINITY, 0f, 1.5f, 0.05f), 0.0001f)
    }

    @Test
    fun `un stepSize nul laisse la valeur bornée telle quelle`() {
        assertEquals(0.37f, ValueSnap.snap(0.37f, -1f, 1f, 0f), 0.0001f)
    }
}
