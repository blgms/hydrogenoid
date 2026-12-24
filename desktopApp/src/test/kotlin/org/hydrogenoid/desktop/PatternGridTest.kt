package org.hydrogenoid.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import org.hydrogenoid.ui.HydrogenoidTheme
import org.hydrogenoid.ui.PatternEditor
import kotlin.test.Test
import kotlin.test.assertEquals

/** Grille du pattern, touchée à un ou deux doigts. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
internal class PatternGridTest : ControllerFixture() {

    private fun ImageComposeScene.touch(type: PointerEventType, vararg fingers: Pair<Offset, Boolean>) {
        val pointers = fingers.mapIndexed { i, (at, down) -> ComposeScenePointer(PointerId(i.toLong()), at, down, PointerType.Touch) }
        sendPointerEvent(type, pointers)
        repeat(2) { render(System.nanoTime()) }
    }

    private fun ImageComposeScene.tap(at: Offset) {
        touch(PointerEventType.Press, at to true)
        touch(PointerEventType.Release, at to false)
    }

    /** Deux doigts autour de [center], écartés de [from] à [to] pixels ; le premier se pose et se lève seul. */
    private fun ImageComposeScene.pinch(center: Offset, from: Float, to: Float) {
        fun fingers(spread: Float) = Offset(center.x - spread / 2, center.y) to Offset(center.x + spread / 2, center.y + 40f)
        var (a, b) = fingers(from)
        touch(PointerEventType.Press, a to true)
        touch(PointerEventType.Press, a to true, b to true)
        for (k in 1..10) {
            fingers(from + (to - from) * k / 10).let { a = it.first; b = it.second }
            touch(PointerEventType.Move, a to true, b to true)
        }
        touch(PointerEventType.Release, a to true, b to false)
        touch(PointerEventType.Release, a to false)
    }

    @Test
    fun pinchingZoomsAroundTheFingers() {
        val c = newController()
        fun notes() = c.state.value.pattern!!.notes.map { it.position }.sorted()
        ImageComposeScene(600, 500, Density(1f)) {
            val state by c.state.collectAsState()
            HydrogenoidTheme { PatternEditor(c, state) }
        }.use { scene ->
            repeat(3) { scene.render(System.nanoTime()) }
            // Colonne des instruments 118, marge 14, 2,4 pixels par tick : le temps 3 (tick 96) au milieu des doigts.
            val beat3 = Offset(118 + 14 + 96 * 2.4f, 130f)
            // Doigts assez écartés pour que leur distance soit presque horizontale : zoom d'environ 2.
            scene.pinch(beat3, from = 150f, to = 302f)
            assertEquals(emptyList(), notes(), "un pincement ne pose pas de note")
            scene.tap(beat3)
            assertEquals(listOf(96), notes(), "le temps 3 est resté sous les doigts")
            // Une croche (24 ticks) plus loin : 115 pixels, contre 58 avant.
            scene.tap(beat3 + Offset(24 * 4.8f, 0f))
            assertEquals(listOf(96, 120), notes(), "grille deux fois plus large")
            // Retour : même geste à l'envers.
            scene.pinch(beat3, from = 302f, to = 150f)
            scene.tap(beat3 + Offset(24 * 2.4f, 0f))
            assertEquals(listOf(96), notes(), "la note du tick 120 est revenue à sa place")
        }
    }
}
