package org.hydrogenoid.app.music

import org.junit.Assert.assertEquals
import org.junit.Test

class QuantizerTest {

    @Test
    fun `quantization au pas le plus proche`() {
        assertEquals(3, Quantizer.quantizeStep(3.4f, 16, 1))
        assertEquals(4, Quantizer.quantizeStep(3.6f, 16, 1))
        assertEquals(0, Quantizer.quantizeStep(0.2f, 16, 1))
    }

    @Test
    fun `quantization sur des valeurs plus larges`() {
        // Noire = 4 pas.
        assertEquals(4, Quantizer.quantizeStep(5.9f, 16, 4))
        assertEquals(8, Quantizer.quantizeStep(7.5f, 16, 4))
        assertEquals(4, Quantizer.quantizeStep(2.1f, 16, 4))
        // Croche = 2 pas.
        assertEquals(6, Quantizer.quantizeStep(5.4f, 16, 2))
    }

    @Test
    fun `repli dans les bornes du pattern`() {
        // Fin de pattern : la position la plus proche boucle au début.
        assertEquals(0, Quantizer.quantizeStep(15.7f, 16, 1))
        assertEquals(0, Quantizer.quantizeStep(14.2f, 16, 4))
        assertEquals(15, Quantizer.quantizeStep(15.2f, 16, 1))
    }

    @Test
    fun `positions invalides ramènent au début`() {
        assertEquals(0, Quantizer.quantizeStep(-1f, 16, 1))
        assertEquals(0, Quantizer.quantizeStep(3f, 0, 1))
    }
}
