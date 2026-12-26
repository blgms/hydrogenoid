package org.hydrogenoid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.AppState
import org.hydrogenoid.core.engine.MeterFrame
import org.hydrogenoid.core.model.CompressorSettings
import org.hydrogenoid.core.model.ReverbSettings
import kotlin.math.roundToInt

@Composable
fun MixerScreen(controller: AppController, state: AppState, modifier: Modifier = Modifier) {
    val meters by controller.meters.collectAsState()
    var fxIndex by remember { mutableStateOf<Int?>(null) }
    Row(modifier.background(H2Colors.window)) {
        MasterStrip(controller, state, meters, Modifier.fillMaxHeight())
        Row(
            Modifier.weight(1f).fillMaxHeight().horizontalScroll(rememberScrollState()).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.song.instruments.forEachIndexed { index, _ ->
                ChannelStrip(controller, state, index, meters, onFx = { fxIndex = index })
            }
        }
    }
    fxIndex?.let { index -> FxDialog(controller, state, index) { fxIndex = null } }
}

@Composable
private fun ChannelStrip(controller: AppController, state: AppState, index: Int, meters: MeterFrame?, onFx: () -> Unit) {
    val inst = state.song.instruments[index]
    val selected = index == state.selectedInstrument
    Column(
        Modifier.width(80.dp).fillMaxHeight().clip(RoundedCornerShape(6.dp))
            .background(if (selected) H2Colors.base else H2Colors.dark)
            .border(1.dp, if (selected) H2Colors.highlight else H2Colors.darker, RoundedCornerShape(6.dp))
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            inst.name, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold, color = if (selected) H2Colors.highlight else H2Colors.text, lineHeight = 13.sp,
            modifier = Modifier.fillMaxWidth().height(30.dp).clickable { controller.selectInstrument(index) },
        )
        val fxLabel = buildString {
            append("FX")
            if (inst.compressor.enabled) append(" C")
            if (inst.reverb.enabled) append(" R")
        }
        ToggleButton(fxLabel, inst.compressor.enabled || inst.reverb.enabled, onFx, minWidth = 68.dp, height = 28.dp, activeColor = H2Colors.green)
        Knob(
            value = inst.pan, onValueChange = { controller.setPan(index, it) }, range = -1f..1f, default = 0f,
            bipolar = true, valueText = ::formatPan, size = 34.dp,
        )
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            VerticalFader(inst.volume, { controller.setVolume(index, it) }, Modifier.fillMaxHeight())
            Spacer(Modifier.width(4.dp))
            LevelMeter(meters?.peaksL?.getOrNull(index) ?: 0f, meters?.peaksR?.getOrNull(index) ?: 0f, Modifier.fillMaxHeight())
        }
        val gr = meters?.gainReductionDb?.getOrNull(index) ?: 0f
        Text(
            formatDb(inst.volume) + if (inst.compressor.enabled && gr < -0.5f) "  ↓${(-gr).roundToInt()}" else "",
            fontSize = 10.sp, color = H2Colors.textDim, maxLines = 1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            ToggleButton("M", inst.isMuted, { controller.toggleMute(index) }, activeColor = H2Colors.red, minWidth = 30.dp, height = 28.dp)
            ToggleButton("S", inst.isSoloed, { controller.toggleSolo(index) }, activeColor = H2Colors.green, minWidth = 30.dp, height = 28.dp)
        }
        IconButton2(H2Icons.Play, "Écouter", { controller.preview(index) }, size = 30.dp)
    }
}

@Composable
private fun MasterStrip(controller: AppController, state: AppState, meters: MeterFrame?, modifier: Modifier) {
    val song = state.song
    Column(
        modifier.width(132.dp).background(H2Colors.dark).verticalScroll(rememberScrollState()).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Maître", fontWeight = FontWeight.Bold, color = H2Colors.highlight)
        Row(Modifier.height(220.dp), horizontalArrangement = Arrangement.Center) {
            VerticalFader(song.volume, controller::setMasterVolume, Modifier.fillMaxHeight(), max = 1.5f, default = 0.5f)
            Spacer(Modifier.width(6.dp))
            LevelMeter(meters?.masterL ?: 0f, meters?.masterR ?: 0f, Modifier.fillMaxHeight().width(18.dp))
        }
        Text(formatDb(song.volume), fontSize = 11.sp, color = H2Colors.textDim)
        ToggleButton("Limiteur", song.masterLimiter, { controller.setMasterLimiter(!song.masterLimiter) }, minWidth = 120.dp)
        ToggleButton("Mono", song.masterMono, { controller.setMasterMono(!song.masterMono) }, minWidth = 120.dp)
        HorizontalDivider(color = H2Colors.dark)
        Text("Groove", fontSize = 12.sp, color = H2Colors.textDim)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Knob(song.swingFactor, { controller.setGroove(swing = it) }, label = "Swing", size = 34.dp)
            Knob(song.humanizeTime, { controller.setGroove(humanizeTime = it) }, label = "Hum. T", size = 34.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Knob(song.humanizeVelocity, { controller.setGroove(humanizeVelocity = it) }, label = "Hum. V", size = 34.dp)
            Knob(song.metronomeVolume, controller::setMetronomeVolume, range = 0f..1.5f, default = 0.5f, label = "Métro", size = 34.dp)
        }
    }
}

/** Compresseur et réverb de la piste (insert, avant le fader). */
@Composable
fun FxDialog(controller: AppController, state: AppState, index: Int, onDismiss: () -> Unit) {
    val inst = state.song.instruments.getOrNull(index) ?: return
    val meters by controller.meters.collectAsState()
    val c = inst.compressor
    val r = inst.reverb
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        title = { Text("Effets — ${inst.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                LabeledSwitch("Compresseur", c.enabled, { controller.setCompressor(index, c.copy(enabled = it)) })
                val gr = meters?.gainReductionDb?.getOrNull(index) ?: 0f
                if (c.enabled) {
                    Box(Modifier.fillMaxWidth().height(8.dp).background(H2Colors.darker)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((-gr / 24f).coerceIn(0f, 1f)).background(H2Colors.highlight))
                    }
                    Text("Réduction de gain : ${((-gr) * 10).roundToInt() / 10f} dB", fontSize = 12.sp, color = H2Colors.textDim)
                }
                LabeledSlider("Seuil", c.thresholdDb, { controller.setCompressor(index, c.copy(thresholdDb = it)) }, -60f..0f, { "${it.roundToInt()} dB" }, enabled = c.enabled)
                LabeledSlider("Taux", c.ratio, { controller.setCompressor(index, c.copy(ratio = it)) }, 1f..20f, { "${(it * 10).roundToInt() / 10f}:1" }, enabled = c.enabled)
                LabeledSlider("Attaque", c.attackMs, { controller.setCompressor(index, c.copy(attackMs = it)) }, 0.1f..100f, { "${(it * 10).roundToInt() / 10f} ms" }, enabled = c.enabled)
                LabeledSlider("Relâchement", c.releaseMs, { controller.setCompressor(index, c.copy(releaseMs = it)) }, 10f..1000f, { "${it.roundToInt()} ms" }, enabled = c.enabled)
                LabeledSlider("Genou", c.kneeDb, { controller.setCompressor(index, c.copy(kneeDb = it)) }, 0f..12f, { "${it.roundToInt()} dB" }, enabled = c.enabled)
                LabeledSlider("Gain de compensation", c.makeupDb, { controller.setCompressor(index, c.copy(makeupDb = it)) }, 0f..24f, { "+${(it * 10).roundToInt() / 10f} dB" }, enabled = c.enabled)
                TextButton(onClick = { controller.setCompressor(index, CompressorSettings(enabled = c.enabled)) }) { Text("Valeurs par défaut") }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                LabeledSwitch("Réverb", r.enabled, { controller.setReverb(index, r.copy(enabled = it)) })
                LabeledSlider("Taille de la pièce", r.roomSize, { controller.setReverb(index, r.copy(roomSize = it)) }, 0f..1f, ::formatPercent, enabled = r.enabled)
                LabeledSlider("Amortissement", r.damping, { controller.setReverb(index, r.copy(damping = it)) }, 0f..1f, ::formatPercent, enabled = r.enabled)
                LabeledSlider("Niveau d'effet", r.wet, { controller.setReverb(index, r.copy(wet = it)) }, 0f..1f, ::formatPercent, enabled = r.enabled)
                LabeledSlider("Son direct", r.dry, { controller.setReverb(index, r.copy(dry = it)) }, 0f..1f, ::formatPercent, enabled = r.enabled)
                LabeledSlider("Largeur stéréo", r.width, { controller.setReverb(index, r.copy(width = it)) }, 0f..1f, ::formatPercent, enabled = r.enabled)
                LabeledSlider("Pré-délai", r.preDelayMs, { controller.setReverb(index, r.copy(preDelayMs = it)) }, 0f..150f, { "${it.roundToInt()} ms" }, enabled = r.enabled)
                TextButton(onClick = { controller.setReverb(index, ReverbSettings(enabled = r.enabled)) }) { Text("Valeurs par défaut") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    IconButton2(H2Icons.Play, "Écouter", { controller.preview(index) }, size = 36.dp)
                }
            }
        },
        containerColor = H2Colors.window,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp, bottom = 4.dp), fontWeight = FontWeight.Bold, color = H2Colors.highlight, fontSize = 14.sp)
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(H2Colors.dark).border(1.dp, H2Colors.darker, RoundedCornerShape(8.dp)).padding(10.dp),
    ) { content() }
}

@Composable
fun FullScreenColumn(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

val PanelColor = Color(70, 75, 88)
