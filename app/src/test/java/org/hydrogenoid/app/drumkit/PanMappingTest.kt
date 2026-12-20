package org.hydrogenoid.app.drumkit

import org.junit.Assert.assertEquals
import org.junit.Test

class PanMappingTest {

    @Test
    fun `gains aux positions extrêmes et au centre`() {
        assertEquals(1f to 0f, PanMapping.toGains(-1f))
        assertEquals(1f to 1f, PanMapping.toGains(0f))
        assertEquals(0f to 1f, PanMapping.toGains(1f))
    }

    @Test
    fun `gains à mi-course`() {
        val (panL, panR) = PanMapping.toGains(0.5f)
        assertEquals(0.5f, panL, 0.0001f)
        assertEquals(1f, panR, 0.0001f)

        val (leftL, leftR) = PanMapping.toGains(-0.5f)
        assertEquals(1f, leftL, 0.0001f)
        assertEquals(0.5f, leftR, 0.0001f)
    }

    @Test
    fun `positions hors bornes bornées`() {
        assertEquals(1f to 0f, PanMapping.toGains(-2f))
        assertEquals(0f to 1f, PanMapping.toGains(2f))
    }

    @Test
    fun `conversion inverse depuis les gains Hydrogen`() {
        assertEquals(0f, PanMapping.toPan(1f, 1f), 0.0001f)
        assertEquals(1f, PanMapping.toPan(0f, 1f), 0.0001f)
        assertEquals(-1f, PanMapping.toPan(1f, 0f), 0.0001f)
        assertEquals(0.5f, PanMapping.toPan(0.5f, 1f), 0.0001f)
        assertEquals(-0.5f, PanMapping.toPan(1f, 0.5f), 0.0001f)
    }
}
