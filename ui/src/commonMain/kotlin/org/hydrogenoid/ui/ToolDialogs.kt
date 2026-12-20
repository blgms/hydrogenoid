package org.hydrogenoid.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.app.AppState
import org.hydrogenoid.core.app.KitInfo
import org.hydrogenoid.core.app.OnlineKit
import org.hydrogenoid.core.log.LogLevel
import kotlin.math.roundToInt

/** Journal de la session : dernières lignes, journal détaillé, export pour analyse. */
@Composable
fun JournalDialog(controller: AppController, state: AppState, onDismiss: () -> Unit) {
    val store = controller.logStore
    val noLog = remember { MutableStateFlow(0L) }
    val revision by (store?.revision ?: noLog).collectAsState()
    var problemsOnly by remember { mutableStateOf(false) }
    val entries = remember(revision, problemsOnly) {
        (store?.recent(500) ?: emptyList()).filter { !problemsOnly || it.level >= LogLevel.WARN }.asReversed()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Journal de session") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        dismissButton = { if (store != null) TextButton(onClick = controller::exportLogs) { Text("Exporter…") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (store == null) {
                    Text("Journal indisponible.")
                    return@Column
                }
                Text(
                    "Fichier : ${store.currentFile?.substringAfterLast('/')?.substringAfterLast('\\') ?: "non créé"} — " +
                        "${store.sessionFiles().size} session(s) conservée(s)",
                    fontSize = 12.sp, color = H2Colors.textDim,
                )
                LabeledSwitch("Journal détaillé (chaque note MIDI…)", state.logVerbose, controller::setLogVerbose)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleButton("Tout", !problemsOnly, { problemsOnly = false })
                    ToggleButton("Problèmes seulement", problemsOnly, { problemsOnly = true })
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 340.dp).clip(RoundedCornerShape(5.dp)).background(Color(20, 24, 30)).padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(entries) { e ->
                        Text(
                            store.format(e), fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                            color = when (e.level) {
                                LogLevel.ERROR -> H2Colors.red
                                LogLevel.WARN -> H2Colors.highlight
                                LogLevel.DEBUG -> H2Colors.light
                                LogLevel.INFO -> H2Colors.text
                            },
                        )
                    }
                }
                Text(
                    "Le journal reste sur l'appareil (une session par lancement, les 15 dernières sont gardées). " +
                        "« Exporter… » enregistre les 10 dernières dans un fichier texte à transmettre pour analyse.",
                    fontSize = 11.sp, color = H2Colors.textDim,
                )
            }
        },
    )
}

/** Kits publiés sur le site d'Hydrogen : liste, recherche, téléchargement et installation. */
@Composable
fun OnlineKitsDialog(controller: AppController, state: AppState, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { controller.loadOnlineKits(refresh = true) }
    var query by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<OnlineKit?>(null) }
    val index = state.onlineKits
    val kits = index?.kits?.filter { k ->
        query.isBlank() || listOf(k.name, k.author, k.description, k.license).any { it.contains(query.trim(), ignoreCase = true) }
    } ?: emptyList()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kits en ligne (hydrogen-music.org)") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        dismissButton = {
            TextButton(onClick = { controller.loadOnlineKits(refresh = true) }, enabled = !state.onlineKitsLoading) { Text("Actualiser") }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    state.onlineKitsLoading -> {
                        Text("Téléchargement de la liste…", fontSize = 12.sp)
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = H2Colors.highlight)
                    }
                    state.onlineKitsError != null -> Text(
                        "Liste indisponible : ${state.onlineKitsError}" + if (index != null) " — affichage de la dernière liste téléchargée." else "",
                        fontSize = 12.sp, color = H2Colors.red,
                    )
                    index != null -> Text(
                        "${index.kits.size} kits publiés par le projet Hydrogen${if (index.fromCache) " (liste en mémoire)" else ""}.",
                        fontSize = 12.sp, color = H2Colors.textDim,
                    )
                }
                OutlinedTextField(query, { query = it }, label = { Text("Rechercher") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(kits, key = { it.url }) { kit ->
                        OnlineKitRow(
                            kit, controller.installedKitFor(kit),
                            onInstall = { if (kit.sizeBytes > 50L * 1024 * 1024) confirm = kit else controller.installOnlineKit(kit) },
                            onLoad = controller::loadKit,
                        )
                    }
                }
                Text(
                    "Les kits sont hébergés par leurs auteurs (SourceForge et autres sites) ; chacun a sa propre licence. " +
                        "Le fichier reçu est contrôlé avec l'empreinte publiée par Hydrogen avant l'installation.",
                    fontSize = 11.sp, color = H2Colors.textDim,
                )
            }
        },
    )
    confirm?.let { kit ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Télécharger « ${kit.name} » ?") },
            text = { Text("Ce kit pèse ${formatSize(kit.sizeBytes)} : préférez le Wi-Fi sur téléphone.") },
            confirmButton = {
                TextButton(onClick = {
                    controller.installOnlineKit(kit)
                    confirm = null
                }) { Text("Télécharger") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun OnlineKitRow(kit: OnlineKit, installed: KitInfo?, onInstall: () -> Unit, onLoad: (KitInfo) -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(kit.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (kit.sizeBytes > 0) Text(formatSize(kit.sizeBytes), fontSize = 11.sp, color = H2Colors.light)
            }
            val facts = listOfNotNull(
                kit.author.takeIf { it.isNotBlank() },
                kit.instruments.takeIf { it > 0 }?.let { "$it instruments" },
                kit.license.takeIf { it.isNotBlank() }?.let { "licence : ${it.lines().first()}" },
            )
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), fontSize = 11.sp, color = H2Colors.textDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (kit.description.isNotBlank()) Text(kit.description, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (installed != null) {
                    Text("Installé", fontSize = 12.sp, color = H2Colors.green, modifier = Modifier.padding(end = 4.dp))
                    ToggleButton("Charger", false, { onLoad(installed) })
                    ToggleButton("Réinstaller", false, onInstall)
                } else {
                    ToggleButton("Télécharger et installer", true, onInstall)
                }
            }
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes o"
    bytes < 1024 * 1024 -> "${bytes / 1024} Ko"
    else -> "${((bytes / 1048576.0) * 10).roundToInt() / 10.0} Mo".replace('.', ',')
}
