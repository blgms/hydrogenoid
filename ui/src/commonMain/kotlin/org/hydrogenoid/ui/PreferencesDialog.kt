package org.hydrogenoid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.AppState

/** Réglages de l'appli qui ne dépendent pas de la chanson (enregistrement, audio…). */
@Composable
fun PreferencesDialog(controller: AppController, state: AppState, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Préférences") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enregistrement en direct", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Décompte avant la prise", Modifier.weight(1f))
                    Dropdown(
                        state.countInBars, listOf(0, 1, 2),
                        { when (it) { 0 -> "aucun"; 1 -> "1 mesure"; else -> "$it mesures" } },
                        controller::setCountInBars,
                    )
                }
                Text(
                    "Quand l'enregistrement ● est armé, la lecture démarre après ce décompte (un clic par temps, " +
                        "accent sur le premier), calé exactement sur la mesure. Sans enregistrement, pas de décompte : " +
                        "rien ne s'entend en trop vers l'enregistreur multipiste.",
                    fontSize = 12.sp, color = H2Colors.textDim,
                )
                if (controller.platform.isMobile) {
                    HorizontalDivider()
                    Text("Lecture", fontWeight = FontWeight.Bold)
                    LabeledSwitch("Garder l'écran allumé pendant la lecture", state.keepScreenOn, controller::setKeepScreenOn)
                    Text(
                        "La lecture continue écran éteint ou appli en arrière-plan (notification « Hydrogenoid — lecture », " +
                            "bouton Arrêter). Sur Xiaomi (MIUI), réglez la batterie de Hydrogenoid sur « Pas de restrictions » " +
                            "pour qu'elle ne soit jamais coupée pendant une prise.",
                        fontSize = 12.sp, color = H2Colors.textDim,
                    )
                }
            }
        },
    )
}
