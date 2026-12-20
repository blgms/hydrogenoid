package org.hydrogenoid.desktop

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.hydrogenoid.ui.App

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "Hydrogenoid") {
        App()
    }
}
