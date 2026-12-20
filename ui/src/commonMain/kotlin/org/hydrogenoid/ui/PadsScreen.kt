package org.hydrogenoid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.AppState
import org.hydrogenoid.core.format.GmDrums

/**
 * Pads tactiles 4×4 (comme la DR-101) : la vélocité dépend de la hauteur de
 * la frappe dans le pad (en haut = fort), ou d'une valeur fixe. Multitouche.
 * En enregistrement, les frappes sont quantifiées sur la grille du pattern.
 */
@Composable
fun PadsScreen(controller: AppController, state: AppState, modifier: Modifier = Modifier) {
    val instruments = state.song.instruments
    var page by remember { mutableIntStateOf(0) }
    var fixedVelocity by remember { mutableStateOf(false) }
    var velocity by remember { mutableFloatStateOf(0.8f) }
    val pages = ((instruments.size + 15) / 16).coerceAtLeast(1)
    if (page >= pages) page = 0

    Column(modifier.background(H2Colors.window).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pages > 1) {
                for (p in 0 until pages) ToggleButton("${p * 16 + 1}–${minOf((p + 1) * 16, instruments.size)}", page == p, { page = p })
            }
            ToggleButton("Vélocité fixe", fixedVelocity, { fixedVelocity = !fixedVelocity })
            if (fixedVelocity) {
                Box(Modifier.width(180.dp)) {
                    LabeledSlider("", velocity, { velocity = it }, 0.05f..1f, ::formatPercent)
                }
            } else {
                Text("Frappez haut = fort, bas = doux", fontSize = 12.sp, color = H2Colors.textDim)
            }
            if (state.recording) Text("● ENREGISTREMENT", color = H2Colors.red, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val landscape = maxWidth > maxHeight
            val cols = if (landscape) 8 else 4
            val rows = 16 / cols
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Comme la DR-101 : le pad 1 est en bas à gauche.
                for (r in rows - 1 downTo 0) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0 until cols) {
                            val index = page * 16 + r * cols + c
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                if (index < instruments.size) {
                                    Pad(
                                        name = instruments[index].name,
                                        note = instruments[index].midiOutNote,
                                        selected = index == state.selectedInstrument,
                                        onHit = { relY ->
                                            val v = if (fixedVelocity) velocity else (1f - relY).coerceIn(0.05f, 1f)
                                            controller.selectInstrument(index)
                                            controller.padHit(index, v)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pad(name: String, note: Int, selected: Boolean, onHit: (Float) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    var lastVelocity by remember { mutableFloatStateOf(0f) }
    val hit by rememberUpdatedState(onHit)
    val base = if (selected) H2Colors.base else H2Colors.dark
    val color = if (pressed) lerp(H2Colors.highlight, H2Colors.red, lastVelocity) else base
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(color)
            .border(2.dp, if (selected) H2Colors.highlight else H2Colors.darker, RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val rel = (down.position.y / size.height).coerceIn(0f, 1f)
                    lastVelocity = 1f - rel
                    pressed = true
                    hit(rel)
                    down.consume()
                    waitForUpOrCancellation()
                    pressed = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                name, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = if (pressed) Color.Black else H2Colors.text,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Text(
                "MIDI $note" + (GmDrums.NAMES[note]?.let { "\n$it" } ?: ""), fontSize = 9.sp, textAlign = TextAlign.Center,
                color = if (pressed) Color.Black else H2Colors.light, maxLines = 2,
            )
        }
    }
}
