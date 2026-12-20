package org.hydrogenoid.app

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo as AndroidMidiInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.hydrogenoid.core.app.DocumentKind
import org.hydrogenoid.core.app.ImportSource
import org.hydrogenoid.core.app.MidiDeviceInfo
import org.hydrogenoid.core.app.PlatformServices
import org.hydrogenoid.core.io.FolderSource
import org.hydrogenoid.core.io.StreamSource
import java.io.File

/**
 * Services Android : sélecteurs de documents (SAF, aucune permission de
 * stockage nécessaire), MIDI USB/Bluetooth via MidiManager, écran allumé.
 */
class AndroidPlatform(private val context: Context) : PlatformServices {

    override val platformName: String = "Android"
    override val isMobile: Boolean = true

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activity: ComponentActivity? = null
    private var openLauncher: ActivityResultLauncher<Array<String>>? = null
    private var treeLauncher: ActivityResultLauncher<Uri?>? = null
    private val createLaunchers = mutableMapOf<DocumentKind, ActivityResultLauncher<String>>()
    private var pendingOpen: ((Uri?) -> Unit)? = null
    private var pendingTree: ((Uri?) -> Unit)? = null
    private var pendingCreate: ((Uri?) -> Unit)? = null

    /** À appeler dans onCreate de l'activité (avant qu'elle ne démarre). */
    fun attach(activity: ComponentActivity) {
        this.activity = activity
        openLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            pendingOpen?.invoke(uri)
            pendingOpen = null
        }
        treeLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            pendingTree?.invoke(uri)
            pendingTree = null
        }
        // Un lanceur par type : le bon type MIME aide les gestionnaires de fichiers (WAV, MIDI…).
        createLaunchers.clear()
        for (kind in DocumentKind.entries) {
            createLaunchers[kind] = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(kind.mime)) { uri ->
                pendingCreate?.invoke(uri)
                pendingCreate = null
            }
        }
    }

    fun detach() {
        activity = null
    }

    private fun displayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "fichier"
    }

    override fun openDocument(kind: DocumentKind, onResult: (ImportSource?) -> Unit) {
        val launcher = openLauncher ?: return onResult(null)
        pendingOpen = { uri ->
            onResult(uri?.let { u -> StreamSource(displayName(u)) { context.contentResolver.openInputStream(u) ?: error("Flux illisible") } })
        }
        // Les gestionnaires de fichiers ne connaissent pas les types Hydrogen : on accepte tout.
        launcher.launch(arrayOf("*/*"))
    }

    override fun openKitFolder(onResult: (ImportSource?) -> Unit) {
        val launcher = treeLauncher ?: return onResult(null)
        pendingTree = { uri ->
            onResult(uri?.let { tree -> FolderSource(displayName(tree)) { target -> copyTree(tree, target) } })
        }
        launcher.launch(null)
    }

    override fun saveDocument(kind: DocumentKind, suggestedName: String, produce: suspend (String) -> Boolean, onDone: (String?) -> Unit) {
        val launcher = createLaunchers[kind] ?: return onDone(null)
        pendingCreate = { uri ->
            if (uri == null) {
                onDone(null)
            } else {
                scope.launch {
                    val temp = File(context.cacheDir, "export-${System.currentTimeMillis()}-$suggestedName")
                    val ok = runCatching { produce(temp.absolutePath) }.getOrDefault(false)
                    val copied = ok && withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri, "wt")?.use { out -> temp.inputStream().use { it.copyTo(out) } } != null
                        }.getOrDefault(false)
                    }
                    temp.delete()
                    onDone(if (copied) displayName(uri) else null)
                }
            }
        }
        launcher.launch(suggestedName)
    }

    /** Copie récursive d'un dossier choisi (URI d'arborescence, tolérante aux fournisseurs atypiques). */
    private fun copyTree(tree: Uri, target: File) {
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }
            .recoverCatching { DocumentsContract.getDocumentId(tree) }
            .getOrElse { tree.lastPathSegment ?: error("Dossier illisible") }
        copyDocument(tree, rootId, target)
    }

    private fun copyDocument(tree: Uri, documentId: String, target: File) {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
        val resolver = context.contentResolver
        if (resolver.getType(docUri) == DocumentsContract.Document.MIME_TYPE_DIR) {
            target.mkdirs()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
            resolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val childId = c.getString(0)
                    val name = c.getString(1) ?: continue
                    if (name == "." || name == ".." || name.contains('/')) continue
                    copyDocument(tree, childId, File(target, name))
                }
            }
        } else {
            target.parentFile?.mkdirs()
            resolver.openInputStream(docUri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
        }
    }

    // ------------------------------------------------------------------- MIDI

    private val midiManager: MidiManager? = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val openDevices = mutableListOf<MidiDevice>()
    private val openPorts = mutableListOf<MidiOutputPort>()

    @Suppress("DEPRECATION")
    private fun allDevices(): List<AndroidMidiInfo> = midiManager?.devices?.toList() ?: emptyList()

    override fun midiInputs(): List<MidiDeviceInfo> = allDevices()
        .filter { it.outputPortCount > 0 }
        .map { info ->
            val props = info.properties
            val name = props.getString(AndroidMidiInfo.PROPERTY_NAME)
                ?: props.getString(AndroidMidiInfo.PROPERTY_PRODUCT) ?: "MIDI ${info.id}"
            MidiDeviceInfo(id = info.id.toString(), name = name, manufacturer = props.getString(AndroidMidiInfo.PROPERTY_MANUFACTURER) ?: "")
        }

    override fun openMidiInput(id: String, onMessage: (Int, Int, Int, Long) -> Unit): Boolean {
        val manager = midiManager ?: return false
        val info = allDevices().firstOrNull { it.id.toString() == id } ?: return false
        manager.openDevice(info, { device ->
            if (device == null) return@openDevice
            synchronized(openDevices) { openDevices += device }
            // Un port de sortie du périphérique = ce que la DR-101 nous envoie.
            for (port in 0 until info.outputPortCount) {
                val output = device.openOutputPort(port) ?: continue
                synchronized(openDevices) { openPorts += output }
                output.connect(MidiParser(onMessage))
            }
        }, mainHandler)
        return true
    }

    override fun closeMidiInputs() {
        synchronized(openDevices) {
            openPorts.forEach { runCatching { it.close() } }
            openPorts.clear()
            openDevices.forEach { runCatching { it.close() } }
            openDevices.clear()
        }
    }

    /** Signale l'arrivée et le départ des périphériques (branchement USB de la DR-101). */
    fun watchMidiDevices(onChange: () -> Unit) {
        midiManager?.registerDeviceCallback(object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(device: AndroidMidiInfo?) = onChange()
            override fun onDeviceRemoved(device: AndroidMidiInfo?) = onChange()
        }, mainHandler)
    }

    override fun keepScreenOn(on: Boolean) {
        val window = activity?.window ?: return
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

/**
 * Découpe le flux d'octets MIDI en messages (statut courant, messages temps
 * réel intercalés, SysEx ignorés) et les transmet avec leur horodatage
 * (System.nanoTime, même horloge que le moteur).
 */
class MidiParser(private val onMessage: (Int, Int, Int, Long) -> Unit) : MidiReceiver() {
    private var running = 0
    private var data1 = -1
    private var inSysex = false

    override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
        for (i in offset until offset + count) {
            val b = msg[i].toInt() and 0xFF
            when {
                b >= 0xF8 -> onMessage(b, 0, 0, timestamp)                 // temps réel (horloge, start, stop)
                b == 0xF0 -> inSysex = true
                b == 0xF7 -> inSysex = false
                b >= 0x80 -> {
                    inSysex = false
                    running = b
                    data1 = -1
                    if (b == 0xF6) onMessage(b, 0, 0, timestamp)
                }
                inSysex || running == 0 -> {}
                else -> {
                    val type = running and 0xF0
                    val oneByte = type == 0xC0 || type == 0xD0 || running == 0xF1 || running == 0xF3
                    if (oneByte) {
                        onMessage(running, b, 0, timestamp)
                    } else if (data1 < 0) {
                        data1 = b
                    } else {
                        onMessage(running, data1, b, timestamp)
                        data1 = -1
                    }
                }
            }
        }
    }
}
