package org.hydrogenoid.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Icônes vectorielles dessinées à la main (aucune dépendance d'icônes). */
object H2Icons {
    private fun icon(name: String, filled: Boolean = true, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (filled) {
                path(fill = SolidColor(Color.White), pathBuilder = block)
            } else {
                path(
                    stroke = SolidColor(Color.White), strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block,
                )
            }
        }.build()

    val Play = icon("play") { moveTo(7f, 4f); lineTo(20f, 12f); lineTo(7f, 20f); close() }
    val Pause = icon("pause") {
        moveTo(6f, 4f); lineTo(10f, 4f); lineTo(10f, 20f); lineTo(6f, 20f); close()
        moveTo(14f, 4f); lineTo(18f, 4f); lineTo(18f, 20f); lineTo(14f, 20f); close()
    }
    val Stop = icon("stop") { moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close() }
    val Record = icon("record") {
        moveTo(12f, 5f)
        arcTo(7f, 7f, 0f, true, true, 11.99f, 5f)
        close()
    }
    val Loop = icon("loop", filled = false) {
        moveTo(4f, 12f); lineTo(4f, 9f); quadTo(4f, 6f, 7f, 6f); lineTo(18f, 6f)
        moveTo(15f, 3f); lineTo(18f, 6f); lineTo(15f, 9f)
        moveTo(20f, 12f); lineTo(20f, 15f); quadTo(20f, 18f, 17f, 18f); lineTo(6f, 18f)
        moveTo(9f, 21f); lineTo(6f, 18f); lineTo(9f, 15f)
    }
    val Metronome = icon("metronome", filled = false) {
        moveTo(8f, 21f); lineTo(10f, 3f); lineTo(14f, 3f); lineTo(16f, 21f); close()
        moveTo(12f, 17f); lineTo(18f, 6f)
    }
    val Menu = icon("menu", filled = false) {
        moveTo(4f, 6f); lineTo(20f, 6f); moveTo(4f, 12f); lineTo(20f, 12f); moveTo(4f, 18f); lineTo(20f, 18f)
    }
    val Plus = icon("plus", filled = false) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Minus = icon("minus", filled = false) { moveTo(5f, 12f); lineTo(19f, 12f) }
    val Undo = icon("undo", filled = false) {
        moveTo(9f, 14f); lineTo(4f, 9f); lineTo(9f, 4f)
        moveTo(4f, 9f); lineTo(15f, 9f); quadTo(20f, 9f, 20f, 14f); quadTo(20f, 19f, 15f, 19f); lineTo(11f, 19f)
    }
    val Redo = icon("redo", filled = false) {
        moveTo(15f, 14f); lineTo(20f, 9f); lineTo(15f, 4f)
        moveTo(20f, 9f); lineTo(9f, 9f); quadTo(4f, 9f, 4f, 14f); quadTo(4f, 19f, 9f, 19f); lineTo(13f, 19f)
    }
    val Rewind = icon("rewind") {
        moveTo(5f, 5f); lineTo(7f, 5f); lineTo(7f, 19f); lineTo(5f, 19f); close()
        moveTo(19f, 5f); lineTo(8f, 12f); lineTo(19f, 19f); close()
    }
    val Grid = icon("grid", filled = false) {
        moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
        moveTo(4f, 12f); lineTo(20f, 12f); moveTo(12f, 4f); lineTo(12f, 20f)
    }
    val Song = icon("song", filled = false) {
        moveTo(3f, 6f); lineTo(9f, 6f); moveTo(11f, 6f); lineTo(21f, 6f)
        moveTo(3f, 12f); lineTo(13f, 12f); moveTo(15f, 12f); lineTo(21f, 12f)
        moveTo(3f, 18f); lineTo(7f, 18f); moveTo(9f, 18f); lineTo(21f, 18f)
    }
    val Pads = icon("pads", filled = false) {
        moveTo(4f, 4f); lineTo(10f, 4f); lineTo(10f, 10f); lineTo(4f, 10f); close()
        moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f); lineTo(14f, 10f); close()
        moveTo(4f, 14f); lineTo(10f, 14f); lineTo(10f, 20f); lineTo(4f, 20f); close()
        moveTo(14f, 14f); lineTo(20f, 14f); lineTo(20f, 20f); lineTo(14f, 20f); close()
    }
    val Mixer = icon("mixer", filled = false) {
        moveTo(6f, 3f); lineTo(6f, 21f); moveTo(12f, 3f); lineTo(12f, 21f); moveTo(18f, 3f); lineTo(18f, 21f)
        moveTo(4f, 14f); lineTo(8f, 14f); moveTo(10f, 8f); lineTo(14f, 8f); moveTo(16f, 16f); lineTo(20f, 16f)
    }
    val Kit = icon("kit", filled = false) {
        moveTo(3f, 14f); quadTo(12f, 22f, 21f, 14f); moveTo(3f, 14f); quadTo(12f, 6f, 21f, 14f)
        moveTo(6f, 4f); lineTo(18f, 4f)
    }
    val Close = icon("close", filled = false) { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
    val Copy = icon("copy", filled = false) {
        moveTo(8f, 8f); lineTo(20f, 8f); lineTo(20f, 20f); lineTo(8f, 20f); close()
        moveTo(4f, 16f); lineTo(4f, 4f); lineTo(16f, 4f)
    }
    val Delete = icon("delete", filled = false) {
        moveTo(5f, 7f); lineTo(19f, 7f); moveTo(9f, 7f); lineTo(10f, 4f); lineTo(14f, 4f); lineTo(15f, 7f)
        moveTo(7f, 7f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(17f, 7f)
    }
    val More = icon("more") {
        moveTo(12f, 4f); arcTo(2f, 2f, 0f, true, true, 11.99f, 4f); close()
        moveTo(12f, 10f); arcTo(2f, 2f, 0f, true, true, 11.99f, 10f); close()
        moveTo(12f, 16f); arcTo(2f, 2f, 0f, true, true, 11.99f, 16f); close()
    }
    val ZoomIn = icon("zoomin", filled = false) {
        moveTo(10f, 3f); arcTo(7f, 7f, 0f, true, true, 9.99f, 3f); moveTo(15f, 15f); lineTo(21f, 21f)
        moveTo(10f, 7f); lineTo(10f, 13f); moveTo(7f, 10f); lineTo(13f, 10f)
    }
    val ZoomOut = icon("zoomout", filled = false) {
        moveTo(10f, 3f); arcTo(7f, 7f, 0f, true, true, 9.99f, 3f); moveTo(15f, 15f); lineTo(21f, 21f)
        moveTo(7f, 10f); lineTo(13f, 10f)
    }
    val Midi = icon("midi", filled = false) {
        moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 11.99f, 3f)
        moveTo(7f, 12f); lineTo(7.1f, 12f); moveTo(9f, 8f); lineTo(9.1f, 8f); moveTo(15f, 8f); lineTo(15.1f, 8f)
        moveTo(17f, 12f); lineTo(17.1f, 12f); moveTo(12f, 6.5f); lineTo(12.1f, 6.5f)
    }
}
