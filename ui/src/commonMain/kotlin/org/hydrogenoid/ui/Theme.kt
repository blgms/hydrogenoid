package org.hydrogenoid.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/** Palette du thème par défaut d'Hydrogen 1.2 (src/core/Preferences/Theme.cpp). */
object H2Colors {
    val window = Color(58, 62, 72)
    val base = Color(88, 94, 112)
    val light = Color(138, 144, 162)
    val midLight = Color(128, 134, 152)
    val dark = Color(81, 86, 99)
    val darker = Color(44, 47, 55)
    val text = Color(255, 255, 255)
    val textDim = Color(206, 211, 224)
    val highlight = Color(206, 150, 30)
    val accent = Color(67, 96, 131)
    val red = Color(247, 100, 100)
    val green = Color(127, 191, 127)
    val spinBox = Color(51, 74, 100)

    val songBackground = Color(128, 134, 152)
    val songAlternateRow = Color(106, 111, 126)
    val songSelectedRow = Color(149, 157, 178)
    val songLine = Color(54, 57, 67)
    val songCell = Color(67, 96, 131)
    val songCellPlaying = Color(206, 150, 30)
    val stackedOn = Color(127, 159, 127)

    val patternBackground = Color(165, 166, 160)
    val patternAlternateRow = Color(133, 134, 129)
    val patternSelectedRow = Color(194, 195, 187)
    val patternLine = Color(45, 45, 45)
    val patternLineBeat = Color(75, 75, 75)
    val patternLineStep = Color(115, 115, 115)
    val noteOff = Color(71, 79, 191)
    val playhead = Color(20, 20, 20)

    private val velocityZero = Color(255, 255, 255)
    private val velocityHalf = Color(89, 131, 175)
    private val velocityDefault = Color(40, 40, 40)
    private val velocityFull = Color(247, 100, 100)

    /** Couleur d'une note selon sa vélocité, comme l'éditeur de pattern d'Hydrogen. */
    fun noteColor(velocity: Float): Color = when {
        velocity < 0.5f -> lerp(velocityZero, velocityHalf, velocity / 0.5f)
        velocity < 0.8f -> lerp(velocityHalf, velocityDefault, (velocity - 0.5f) / 0.3f)
        else -> lerp(velocityDefault, velocityFull, ((velocity - 0.8f) / 0.2f).coerceIn(0f, 1f))
    }

    /** Couleurs de patterns du mode chanson (cycle). */
    val patternPalette = listOf(
        Color(67, 96, 131), Color(89, 131, 175), Color(127, 159, 127), Color(176, 139, 87),
        Color(150, 100, 160), Color(90, 150, 150), Color(160, 110, 100), Color(110, 120, 170),
    )
}

private val scheme = darkColorScheme(
    primary = H2Colors.highlight,
    onPrimary = Color.Black,
    secondary = H2Colors.accent,
    onSecondary = Color.White,
    tertiary = H2Colors.green,
    background = H2Colors.window,
    onBackground = H2Colors.text,
    surface = H2Colors.window,
    onSurface = H2Colors.text,
    surfaceVariant = H2Colors.base,
    onSurfaceVariant = H2Colors.textDim,
    surfaceContainer = H2Colors.dark,
    surfaceContainerHigh = H2Colors.base,
    surfaceContainerHighest = H2Colors.light,
    surfaceContainerLow = H2Colors.darker,
    outline = H2Colors.light,
    outlineVariant = H2Colors.dark,
    error = H2Colors.red,
)

@Composable
fun HydrogenoidTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
