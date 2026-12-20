package org.hydrogenoid.app.drumkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrumkitParserTest {

    private fun parseTestKit(): Drumkit {
        val stream = requireNotNull(javaClass.getResourceAsStream("/drumkit-test.xml"))
        return stream.use { DrumkitParser().parse(it) }
    }

    @Test
    fun `métadonnées du kit`() {
        val kit = parseTestKit()
        assertEquals("Kit de test", kit.name)
        assertEquals("Testeur", kit.author)
        assertEquals("MIT", kit.license)
    }

    @Test
    fun `instruments et couches de vélocité`() {
        val kit = parseTestKit()
        assertEquals(2, kit.instruments.size)

        val kick = kit.instruments[0]
        assertEquals(0, kick.id)
        assertEquals("Grosse caisse", kick.name)
        assertEquals(0.8f, kick.volume, 0.0001f)
        assertEquals(1f, kick.panL, 0.0001f)
        assertEquals(0.5f, kick.panR, 0.0001f)
        assertFalse(kick.isMuted)
        assertTrue(kick.applyVelocity)

        assertEquals(2, kick.layers.size)
        assertEquals("kick_soft.wav", kick.layers[0].filename)
        assertEquals(0f, kick.layers[0].minVelocity, 0.0001f)
        assertEquals(0.5f, kick.layers[0].maxVelocity, 0.0001f)
        assertEquals(0.9f, kick.layers[0].gain, 0.0001f)
        assertEquals("kick_hard.wav", kick.layers[1].filename)
        assertEquals(0.5f, kick.layers[1].minVelocity, 0.0001f)
    }

    @Test
    fun `valeurs par défaut pour les éléments absents`() {
        val kit = parseTestKit()
        val snare = kit.instruments[1]
        assertEquals(1, snare.id)
        assertEquals("Claire", snare.name)
        assertEquals(1f, snare.volume, 0.0001f)
        assertEquals(1f, snare.panL, 0.0001f)
        assertEquals(1f, snare.panR, 0.0001f)
        assertEquals(1f, snare.gain, 0.0001f)
        assertFalse(snare.isMuted)
        assertTrue(snare.applyVelocity)
        assertEquals(1, snare.layers.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `racine XML invalide rejetée`() {
        val xml = "<notadrumkit/>".byteInputStream()
        DrumkitParser().parse(xml)
    }

    @Test
    fun `valeurs non finies remplacées par les défauts`() {
        val xml = """
            <drumkit_info><name>K</name><instrumentList><instrument>
              <id>0</id><name>X</name>
              <volume>NaN</volume><pan_L>Infinity</pan_L><pan_R>-Infinity</pan_R><gain>NaN</gain>
              <instrumentComponent><layer>
                <filename>a.wav</filename><min>NaN</min><max>Infinity</max><gain>NaN</gain>
              </layer></instrumentComponent>
            </instrument></instrumentList></drumkit_info>
        """.trimIndent()

        val instrument = DrumkitParser().parse(xml.byteInputStream()).instruments[0]

        assertEquals(1f, instrument.volume, 0.0001f)
        assertEquals(1f, instrument.panL, 0.0001f)
        assertEquals(1f, instrument.panR, 0.0001f)
        assertEquals(1f, instrument.gain, 0.0001f)
        assertEquals(0f, instrument.layers[0].minVelocity, 0.0001f)
        assertEquals(1f, instrument.layers[0].maxVelocity, 0.0001f)
        assertEquals(1f, instrument.layers[0].gain, 0.0001f)
    }
}
