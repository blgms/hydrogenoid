package org.hydrogenoid.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals

/** La fenêtre s'ouvre entière, même sur un petit écran de portable. */
class WindowSizeTest {
    @Test
    fun theWindowFitsTheScreen() {
        val wanted = DpSize(1280.dp, 820.dp)
        assertEquals(wanted, firstWindowSize(Rectangle(0, 0, 1920, 1040)))
        assertEquals(DpSize(1280.dp, 728.dp), firstWindowSize(Rectangle(0, 0, 1366, 728)))
        assertEquals(DpSize(1024.dp, 768.dp), firstWindowSize(Rectangle(0, 0, 1024, 768)))
        assertEquals(wanted, firstWindowSize(null), "écran inconnu")
        assertEquals(wanted, firstWindowSize(Rectangle()), "écran vide")
    }
}
