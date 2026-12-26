package org.hydrogenoid.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.ui.App
import org.jetbrains.skia.Bitmap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/** Bords de l'écran pris par le téléphone : barre d'état, barre de gestes, encoche. */
@OptIn(InternalComposeUiApi::class)
internal class PhoneInsetsTest : ControllerFixture() {

    /** L'encoche passe ici par les barres système : sur PC, Material ne lit que celles-ci. */
    private fun render(c: AppController, width: Int, height: Int, left: Int = 0, top: Int = 0, bottom: Int = 0): Bitmap {
        val insets = object : PlatformWindowInsets {
            override val systemBars = PlatformInsets(left, top, 0, bottom)
        }
        return ImageComposeScene(width, height, Density(1f)) {
            CompositionLocalProvider(LocalPlatformWindowInsets provides insets) { App(c) }
        }.use { scene ->
            repeat(3) { scene.render(System.nanoTime()) }
            Bitmap.makeFromImage(scene.render(System.nanoTime()))
        }
    }

    /** Même couleur, à l'arrondi du lissage des contours près (2 unités sur 255 constatées). */
    private fun same(a: Int, b: Int) = a == b || listOf(16, 8, 0).all { abs((a shr it and 0xff) - (b shr it and 0xff)) <= 4 }

    /** Ces bords ne comptent qu'une fois : le reste est l'appli telle que sur un écran plus petit. */
    private fun assertOnlyShifted(width: Int, height: Int, left: Int = 0, top: Int = 0, bottom: Int = 0) {
        val c = newController()
        val innerWidth = width - left
        val innerHeight = height - top - bottom
        val phone = render(c, width, height, left, top, bottom)
        val expected = render(c, innerWidth, innerHeight)
        val different = (0 until innerHeight).filter { y ->
            (0 until innerWidth).any { x -> !same(phone.getColor(x + left, y + top), expected.getColor(x, y)) }
        }
        assertEquals(emptyList(), different, "lignes différentes, sur $innerHeight")
    }

    @Test
    fun portraitWithStatusAndGestureBars() = assertOnlyShifted(393, 851, top = 45, bottom = 24)

    @Test
    fun landscapeBesideTheNotch() = assertOnlyShifted(851, 393, left = 52, bottom = 24)
}
