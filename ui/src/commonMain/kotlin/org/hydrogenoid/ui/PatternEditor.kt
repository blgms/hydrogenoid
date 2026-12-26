package org.hydrogenoid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.AppState
import org.hydrogenoid.core.app.GridResolution
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.PatternModeKind
import org.hydrogenoid.core.model.PlaybackMode
import org.hydrogenoid.core.model.TICKS_PER_BAR
import kotlin.math.abs
import kotlin.math.roundToInt

private val ROW_HEIGHT = 34.dp
private val INSTRUMENT_COLUMN = 118.dp
private const val BASE_DP_PER_TICK = 2.4f
private val ZOOM_RANGE = 0.5f..4f
/** Marge à gauche de la grille : les notes du premier temps restent entières. */
private val GRID_MARGIN = 14.dp

enum class RulerMode(val label: String) { VELOCITY("Vélocité"), PAN("Pan"), LEAD_LAG("Décalage"), PROBABILITY("Proba.") }

@Composable
fun PatternEditor(controller: AppController, state: AppState, modifier: Modifier = Modifier) {
    val pattern = state.pattern
    if (pattern == null) {
        EmptyHint("Aucun pattern", modifier)
        return
    }
    val zoomState = remember { mutableFloatStateOf(1f) }
    var zoom by zoomState
    val pinch = remember { PinchAnchor() }
    var rulerMode by remember { mutableStateOf(RulerMode.VELOCITY) }
    var editedNote by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val dpPerTick = BASE_DP_PER_TICK * zoom
    var showRuler by remember { mutableStateOf<Boolean?>(null) }

    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(H2Colors.window)) {
    // Écran bas (téléphone en paysage) : règle repliée par défaut.
    val rulerVisible = showRuler ?: (maxHeight >= 480.dp)
    Column(Modifier.fillMaxSize()) {
        PatternToolbar(controller, state, pattern, zoom, onZoom = { zoom = it.coerceIn(ZOOM_RANGE) })
        Row(Modifier.weight(1f).fillMaxWidth()) {
            InstrumentColumn(controller, state, vScroll)
            Box(
                Modifier.weight(1f).fillMaxHeight().pinchToZoom(zoomState, hScroll, pinch).keepPinchedTick(pinch, hScroll, dpPerTick)
                    .horizontalScroll(hScroll).verticalScroll(vScroll),
            ) {
                PatternGrid(controller, state, pattern, dpPerTick, onEditNote = { editedNote = it.instrumentId to it.position })
            }
        }
        HorizontalDivider(color = H2Colors.darker, thickness = 2.dp)
        Row(
            Modifier.fillMaxWidth().background(H2Colors.darker).padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                state.instrument?.name ?: "", fontSize = 12.sp, color = H2Colors.highlight, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.width(INSTRUMENT_COLUMN - 8.dp),
            )
            ToggleButton(if (rulerVisible) "Règle ▾" else "Règle ▴", rulerVisible, { showRuler = !rulerVisible }, height = 26.dp)
            if (rulerVisible) for (m in RulerMode.entries) ToggleButton(m.label, rulerMode == m, { rulerMode = m }, height = 26.dp)
        }
        if (rulerVisible) {
            Row(Modifier.height(96.dp).fillMaxWidth()) {
                Box(Modifier.width(INSTRUMENT_COLUMN).fillMaxHeight().background(H2Colors.darker))
                NoteRuler(controller, state, pattern, rulerMode, dpPerTick, hScroll, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
    }

    editedNote?.let { (instrumentId, position) ->
        NoteDialog(controller, state, instrumentId, position) { editedNote = null }
    }
}

/** Endroit pincé : le tick [tick] doit rester à l'abscisse [x] de la zone visible ([moved] : zoom changé, pas encore appliqué). */
private class PinchAnchor(var tick: Float = 0f, var x: Float = 0f, var moved: Boolean = false)

/**
 * Zoom horizontal par pincement. Les événements sont lus avant le défilement et les notes : dès le
 * deuxième doigt posé, ceux-ci ne reçoivent plus rien jusqu'à ce que tous les doigts soient levés.
 */
private fun Modifier.pinchToZoom(zoom: MutableFloatState, hScroll: ScrollState, anchor: PinchAnchor) = pointerInput(zoom, hScroll, anchor) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var fingers = 1
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            pinching = pinching || pressed.size >= 2
            if (pinching && pressed.isNotEmpty()) {
                val x = pressed.map { it.position.x }.average().toFloat()
                if (pressed.size != fingers) {
                    fingers = pressed.size
                    anchor.tick = (hScroll.value + x - GRID_MARGIN.toPx()) / (BASE_DP_PER_TICK * zoom.floatValue).dp.toPx()
                }
                val target = (zoom.floatValue * event.calculateZoom()).coerceIn(ZOOM_RANGE)
                if (target != zoom.floatValue) {
                    zoom.floatValue = target
                    anchor.x = x
                    anchor.moved = true
                }
            }
            if (pinching) event.changes.forEach { it.consume() }
        } while (pressed.isNotEmpty())
    }
}

/** Défile une fois la grille mesurée à sa nouvelle largeur, avant son affichage : l'endroit pincé ne bouge pas. */
private fun Modifier.keepPinchedTick(anchor: PinchAnchor, hScroll: ScrollState, dpPerTick: Float) = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    if (anchor.moved) {
        anchor.moved = false
        Snapshot.withoutReadObservation {
            hScroll.dispatchRawDelta(anchor.tick * dpPerTick.dp.toPx() + GRID_MARGIN.toPx() - anchor.x - hScroll.value)
        }
    }
    layout(content.width, content.height) { content.place(0, 0) }
}

@Composable
private fun PatternToolbar(controller: AppController, state: AppState, pattern: Pattern, zoom: Float, onZoom: (Float) -> Unit) {
    val song = state.song
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(H2Colors.dark).horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dropdown(
            selected = state.selectedPattern,
            options = song.patterns.indices.toList(),
            label = { song.patterns.getOrNull(it)?.name ?: "" },
            onSelect = controller::selectPattern,
            minWidth = 120.dp,
        )
        IconButton2(H2Icons.Plus, "Nouveau pattern", controller::addPattern, size = 34.dp)
        IconButton2(H2Icons.Copy, "Dupliquer", { controller.duplicatePattern() }, size = 34.dp)
        IconButton2(H2Icons.Delete, "Supprimer", { controller.deletePattern() }, size = 34.dp)
        Text("Taille", fontSize = 12.sp, color = H2Colors.textDim)
        Stepper(
            value = "${pattern.numerator}/${pattern.denominator}",
            onMinus = { controller.setPatternSize((pattern.numerator - 1).coerceAtLeast(1), pattern.denominator) },
            onPlus = { controller.setPatternSize(pattern.numerator + 1, pattern.denominator) },
            width = 50.dp,
        )
        Dropdown(
            selected = pattern.denominator,
            options = listOf(2, 4, 8, 16),
            label = { "/$it" },
            onSelect = { d -> controller.setPatternSize((pattern.length * d / TICKS_PER_BAR).coerceAtLeast(1), d) },
            minWidth = 44.dp,
        )
        Text("Grille", fontSize = 12.sp, color = H2Colors.textDim)
        Dropdown(state.resolution, GridResolution.entries, { it.label }, controller::setResolution, minWidth = 60.dp)
        IconButton2(H2Icons.ZoomOut, "Zoom arrière", { onZoom(zoom / 1.25f) }, size = 34.dp)
        IconButton2(H2Icons.ZoomIn, "Zoom avant", { onZoom(zoom * 1.25f) }, size = 34.dp)
        if (song.patternModeKind == PatternModeKind.STACKED) {
            ToggleButton("Empilé", true, { controller.setPatternModeKind(PatternModeKind.SELECTED) })
        }
        Box {
            IconButton2(H2Icons.More, "Plus", { menu = true }, size = 34.dp)
            DropdownMenu(menu, { menu = false }) {
                @Composable
                fun item(label: String, action: () -> Unit) = DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        menu = false
                        action()
                    },
                )
                item("Renommer…") { renaming = true }
                item("Effacer le pattern", controller::clearPattern)
                item("Aligner sur la grille", controller::quantizePattern)
                item(
                    if (song.patternModeKind == PatternModeKind.STACKED) "Mode pattern : un seul pattern" else "Mode pattern : patterns empilés",
                ) {
                    controller.setPatternModeKind(
                        if (song.patternModeKind == PatternModeKind.STACKED) PatternModeKind.SELECTED else PatternModeKind.STACKED,
                    )
                }
                item("Importer un pattern…", controller::promptImportPattern)
                item("Exporter ce pattern…", controller::exportPattern)
            }
        }
    }
    if (renaming) {
        TextInputDialog("Nom du pattern", pattern.name, onDismiss = { renaming = false }) {
            controller.renamePattern(state.selectedPattern, it)
            renaming = false
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InstrumentColumn(controller: AppController, state: AppState, vScroll: ScrollState) {
    Column(Modifier.width(INSTRUMENT_COLUMN).fillMaxHeight().background(H2Colors.dark).verticalScroll(vScroll)) {
        state.song.instruments.forEachIndexed { index, inst ->
            var menu by remember { mutableStateOf(false) }
            val selected = index == state.selectedInstrument
            Box {
                Row(
                    Modifier.fillMaxWidth().height(ROW_HEIGHT)
                        .background(if (selected) H2Colors.patternSelectedRow else if (index % 2 == 0) H2Colors.base else H2Colors.dark)
                        .combinedClickable(
                            onClick = {
                                controller.selectInstrument(index)
                                controller.preview(index)
                            },
                            onLongClick = {
                                controller.selectInstrument(index)
                                menu = true
                            },
                        )
                        .padding(start = 6.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        inst.name, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (selected) Color.Black else H2Colors.text,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                    MiniToggle("M", inst.isMuted, H2Colors.red) { controller.toggleMute(index) }
                    MiniToggle("S", inst.isSoloed, H2Colors.green) { controller.toggleSolo(index) }
                }
                DropdownMenu(menu, { menu = false }) {
                    @Composable
                    fun item(label: String, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            menu = false
                            action()
                        },
                    )
                    item("Remplir : chaque temps") { controller.fillInstrumentRow(index, 192 / (state.pattern?.denominator ?: 4)) }
                    item("Remplir : chaque croche") { controller.fillInstrumentRow(index, 24) }
                    item("Remplir : chaque double croche") { controller.fillInstrumentRow(index, 12) }
                    item("Effacer la ligne") { controller.clearInstrumentRow(index) }
                    item("Apprendre la note MIDI (frapper un pad)") { controller.setMidiLearn(true) }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MiniToggle(label: String, on: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.padding(1.dp).size(22.dp).background(if (on) color else H2Colors.darker)
            .combinedClickableCompat(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 10.sp, color = if (on) Color.Black else H2Colors.textDim, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = this.combinedClickable(onClick = onClick)

/** Indique si le pattern sélectionné est en train de jouer (pour la tête de lecture). */
private fun isPatternPlaying(state: AppState, playingColumn: Int, mode: PlaybackMode): Boolean {
    val song = state.song
    if (mode == PlaybackMode.SONG) return state.selectedPattern in song.playedPatterns(song.sequence.getOrNull(playingColumn).orEmpty())
    return if (song.patternModeKind == PatternModeKind.STACKED && state.stackedPatterns.isNotEmpty()) {
        state.selectedPattern in song.playedPatterns(state.stackedPatterns.toList())
    } else true
}

@Composable
private fun PatternGrid(controller: AppController, state: AppState, pattern: Pattern, dpPerTick: Float, onEditNote: (Note) -> Unit) {
    val instruments = state.song.instruments
    val density = LocalDensity.current
    val width = (pattern.length * dpPerTick).dp + GRID_MARGIN + 24.dp
    val height = ROW_HEIGHT * instruments.size.coerceAtLeast(1) + 24.dp
    val transport = controller.transport.collectAsState()
    val currentState by rememberUpdatedState(state)
    val currentPattern by rememberUpdatedState(pattern)

    LargeCanvas(
        width, height,
        Modifier
            .pointerInput(dpPerTick) {
                val pxPerTick = with(density) { dpPerTick.dp.toPx() }
                val rowPx = with(density) { ROW_HEIGHT.toPx() }
                val margin = with(density) { GRID_MARGIN.toPx() }
                fun hit(offset: Offset): Pair<Int, Int>? {
                    val row = (offset.y / rowPx).toInt()
                    if (row !in currentState.song.instruments.indices) return null
                    val step = currentState.resolution.ticks.coerceAtLeast(1)
                    val raw = (offset.x - margin) / pxPerTick
                    val tick = ((raw / step).roundToInt() * step)
                    if (tick < 0 || tick >= currentPattern.length) return null
                    return row to tick
                }
                fun noteNear(row: Int, offset: Offset): Note? {
                    val id = currentState.song.instruments[row].id
                    val tick = (offset.x - margin) / pxPerTick
                    val tolerance = (currentState.resolution.ticks / 2f).coerceAtLeast(2f)
                    return currentPattern.notes.filter { it.instrumentId == id }
                        .minByOrNull { abs(it.position - tick) }?.takeIf { abs(it.position - tick) <= tolerance }
                }
                detectTapGestures(
                    onTap = { offset ->
                        val (row, tick) = hit(offset) ?: return@detectTapGestures
                        controller.selectInstrument(row)
                        val existing = noteNear(row, offset)
                        if (existing != null) controller.deleteNote(existing) else controller.toggleNote(row, tick)
                    },
                    onLongPress = { offset ->
                        val (row, tick) = hit(offset) ?: return@detectTapGestures
                        controller.selectInstrument(row)
                        val existing = noteNear(row, offset)
                        if (existing != null) {
                            onEditNote(existing)
                        } else {
                            controller.toggleNote(row, tick)
                            onEditNote(Note(tick, currentState.song.instruments[row].id))
                        }
                    },
                )
            },
    ) {
        val pxPerTick = dpPerTick.dp.toPx()
        val rowPx = ROW_HEIGHT.toPx()
        val margin = GRID_MARGIN.toPx()
        val gridW = pattern.length * pxPerTick + margin
        drawContext.transform.translate(margin, 0f)
        // Lignes d'instruments.
        for (row in instruments.indices) {
            val color = when {
                row == state.selectedInstrument -> H2Colors.patternSelectedRow
                row % 2 == 0 -> H2Colors.patternBackground
                else -> H2Colors.patternAlternateRow
            }
            drawRect(color, Offset(-margin, row * rowPx), Size(gridW, rowPx))
        }
        val totalH = instruments.size * rowPx
        // Grille : pas de la résolution, temps, début du pattern.
        val step = state.resolution.ticks.coerceAtLeast(1)
        val beat = (TICKS_PER_BAR / pattern.denominator).coerceAtLeast(1)
        var t = 0
        while (t <= pattern.length) {
            val x = t * pxPerTick
            val (color, w) = when {
                t % beat == 0 -> H2Colors.patternLine to 2f
                else -> H2Colors.patternLineStep to 1f
            }
            if (step >= 3 || t % beat == 0) drawLine(color, Offset(x, 0f), Offset(x, totalH), w)
            t += if (step >= 3) step else beat
        }
        for (row in 0..instruments.size) {
            drawLine(H2Colors.patternLineBeat, Offset(0f, row * rowPx), Offset(gridW, row * rowPx), 1f)
        }
        // Notes.
        val radius = (rowPx * 0.32f).coerceAtMost((step * pxPerTick * 0.45f).coerceAtLeast(5f))
        val rowOf = instruments.withIndex().associate { it.value.id to it.index }
        for (n in pattern.notes) {
            val row = rowOf[n.instrumentId] ?: continue
            val cx = n.position * pxPerTick
            val cy = row * rowPx + rowPx / 2
            if (n.length > 0) {
                drawLine(H2Colors.noteColor(n.velocity), Offset(cx, cy), Offset((n.position + n.length).coerceAtMost(pattern.length) * pxPerTick, cy), 4f)
            }
            if (n.noteOff) {
                drawLine(H2Colors.noteOff, Offset(cx - radius, cy - radius), Offset(cx + radius, cy + radius), 4f)
                drawLine(H2Colors.noteOff, Offset(cx - radius, cy + radius), Offset(cx + radius, cy - radius), 4f)
            } else {
                drawCircle(H2Colors.noteColor(n.velocity), radius, Offset(cx, cy))
                drawCircle(Color.Black, radius, Offset(cx, cy), style = Stroke(1.5f))
                if (n.probability < 1f) drawCircle(Color.White, radius * 0.35f, Offset(cx, cy))
            }
        }
        // Tête de lecture (lue à l'affichage : pas de recomposition).
        val tr = transport.value
        if (tr.playing && isPatternPlaying(state, tr.column, tr.mode)) {
            val pos = (tr.tickInColumn % pattern.length).toFloat()
            val x = pos * pxPerTick
            drawLine(H2Colors.playhead, Offset(x, 0f), Offset(x, totalH), 3f)
        }
    }
}

@Composable
private fun NoteRuler(
    controller: AppController,
    state: AppState,
    pattern: Pattern,
    mode: RulerMode,
    dpPerTick: Float,
    hScroll: ScrollState,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val currentState by rememberUpdatedState(state)
    val currentPattern by rememberUpdatedState(pattern)
    val currentMode by rememberUpdatedState(mode)
    Canvas(
        modifier.background(H2Colors.dark).pointerInput(dpPerTick) {
            val pxPerTick = with(density) { dpPerTick.dp.toPx() }
            fun apply(pos: Offset) {
                val st = currentState
                val inst = st.instrument ?: return
                val tick = (pos.x + hScroll.value - GRID_MARGIN.toPx()) / pxPerTick
                val tolerance = (st.resolution.ticks / 2f).coerceAtLeast(2f)
                val note = currentPattern.notes.filter { it.instrumentId == inst.id }
                    .minByOrNull { abs(it.position - tick) }?.takeIf { abs(it.position - tick) <= tolerance } ?: return
                val v = (1f - pos.y / size.height).coerceIn(0f, 1f)
                val updated = when (currentMode) {
                    RulerMode.VELOCITY -> note.copy(velocity = v)
                    RulerMode.PAN -> note.copy(pan = (v * 2f - 1f).let { if (abs(it) < 0.04f) 0f else it })
                    RulerMode.LEAD_LAG -> note.copy(leadLag = (v * 2f - 1f).let { if (abs(it) < 0.04f) 0f else it })
                    RulerMode.PROBABILITY -> note.copy(probability = v)
                }
                if (updated != note) controller.updateNote(note, updated, key = "ruler")
            }
            detectDragGestures(onDragStart = { apply(it) }, onDrag = { change, _ ->
                change.consume()
                apply(change.position)
            })
        }.pointerInput(dpPerTick) {
            detectTapGestures { pos ->
                val pxPerTick = with(density) { dpPerTick.dp.toPx() }
                val st = currentState
                val inst = st.instrument ?: return@detectTapGestures
                val tick = (pos.x + hScroll.value - GRID_MARGIN.toPx()) / pxPerTick
                val tolerance = (st.resolution.ticks / 2f).coerceAtLeast(2f)
                val note = currentPattern.notes.filter { it.instrumentId == inst.id }
                    .minByOrNull { abs(it.position - tick) }?.takeIf { abs(it.position - tick) <= tolerance } ?: return@detectTapGestures
                val v = (1f - pos.y / size.height).coerceIn(0f, 1f)
                val updated = when (currentMode) {
                    RulerMode.VELOCITY -> note.copy(velocity = v)
                    RulerMode.PAN -> note.copy(pan = v * 2f - 1f)
                    RulerMode.LEAD_LAG -> note.copy(leadLag = v * 2f - 1f)
                    RulerMode.PROBABILITY -> note.copy(probability = v)
                }
                controller.updateNote(note, updated, key = "ruler")
            }
        },
    ) {
        val pxPerTick = dpPerTick.dp.toPx()
        val offsetX = -hScroll.value.toFloat() + GRID_MARGIN.toPx()
        val h = size.height
        val bipolar = mode == RulerMode.PAN || mode == RulerMode.LEAD_LAG
        if (bipolar) drawLine(H2Colors.light, Offset(0f, h / 2), Offset(size.width, h / 2), 1f)
        val beat = (TICKS_PER_BAR / pattern.denominator).coerceAtLeast(1)
        var t = 0
        while (t <= pattern.length) {
            val x = offsetX + t * pxPerTick
            drawLine(H2Colors.darker, Offset(x, 0f), Offset(x, h), 1f)
            t += beat
        }
        val inst = state.instrument ?: return@Canvas
        for (n in pattern.notes) {
            if (n.instrumentId != inst.id) continue
            val x = offsetX + n.position * pxPerTick
            if (x < -10 || x > size.width + 10) continue
            val value = when (mode) {
                RulerMode.VELOCITY -> n.velocity
                RulerMode.PAN -> (n.pan + 1f) / 2f
                RulerMode.LEAD_LAG -> (n.leadLag + 1f) / 2f
                RulerMode.PROBABILITY -> n.probability
            }
            val y = h * (1f - value)
            val color = if (mode == RulerMode.VELOCITY) H2Colors.noteColor(n.velocity) else H2Colors.highlight
            if (bipolar) {
                drawLine(color, Offset(x, h / 2), Offset(x, y), 6f)
            } else {
                drawLine(color, Offset(x, h), Offset(x, y), 6f)
            }
            drawCircle(Color.White, 4f, Offset(x, y))
        }
    }
}
