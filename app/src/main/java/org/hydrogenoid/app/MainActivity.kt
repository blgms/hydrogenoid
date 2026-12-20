package org.hydrogenoid.app

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.slider.Slider
import org.hydrogenoid.app.audio.AudioEngine
import org.hydrogenoid.app.drumkit.Drumkit
import org.hydrogenoid.app.drumkit.DrumkitParser
import org.hydrogenoid.app.drumkit.KitArchiveExtractor
import org.hydrogenoid.app.drumkit.PanMapping
import org.hydrogenoid.app.ui.MixerAdapter
import org.hydrogenoid.app.ui.PadsAdapter
import org.hydrogenoid.app.ui.SequencerView
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var audioEngine: AudioEngine
    private lateinit var kitNameText: TextView
    private lateinit var padsRecycler: RecyclerView
    private lateinit var mixerRecycler: RecyclerView
    private lateinit var sequencerContainer: View
    private lateinit var padsAdapter: PadsAdapter
    private lateinit var mixerAdapter: MixerAdapter
    private lateinit var sequencerView: SequencerView

    private var currentKit: Drumkit? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val transportHandler = Handler(Looper.getMainLooper())
    private val transportPoller = object : Runnable {
        override fun run() {
            sequencerView.setPlayingStep(audioEngine.currentStep())
            if (audioEngine.isSequencerPlaying()) {
                transportHandler.postDelayed(this, TRANSPORT_POLL_MS)
            } else {
                sequencerView.setPlayingStep(-1)
                sequencerView.setPlaying(false)
            }
        }
    }

    private val importFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importKitFolder(uri)
        }

    private val importArchiveLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importKitArchive(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        kitNameText = findViewById(R.id.kitNameText)
        padsRecycler = findViewById(R.id.padsRecycler)
        mixerRecycler = findViewById(R.id.mixerRecycler)
        sequencerContainer = findViewById(R.id.sequencerContainer)

        audioEngine = AudioEngine(detectSampleRate())
        if (!audioEngine.start()) {
            Toast.makeText(this, R.string.audio_start_error, Toast.LENGTH_LONG).show()
        }

        padsAdapter = PadsAdapter { instrument, velocity ->
            audioEngine.trigger(instrument.id, velocity)
        }
        padsRecycler.layoutManager = GridLayoutManager(this, PAD_COLUMNS)
        padsRecycler.adapter = padsAdapter

        mixerAdapter = MixerAdapter { instrument, volume, pan, muted ->
            val (panL, panR) = PanMapping.toGains(pan)
            audioEngine.setInstrumentParams(
                instrument.id, volume, panL, panR, instrument.gain, muted,
                instrument.applyVelocity,
            )
        }
        mixerRecycler.layoutManager = LinearLayoutManager(this)
        mixerRecycler.adapter = mixerAdapter

        findViewById<Button>(R.id.buttonPads).setOnClickListener { showPads() }
        findViewById<Button>(R.id.buttonMixer).setOnClickListener { showMixer() }
        findViewById<Button>(R.id.buttonSequencer).setOnClickListener { showSequencer() }
        findViewById<Button>(R.id.buttonImportKit).setOnClickListener {
            importFolderLauncher.launch(null)
        }
        findViewById<Button>(R.id.buttonImportFile).setOnClickListener {
            importArchiveLauncher.launch(arrayOf("*/*"))
        }
        findViewById<Slider>(R.id.masterVolumeSlider).addOnChangeListener { _, value, _ ->
            audioEngine.setMasterVolume(value)
        }

        sequencerView = SequencerView(this).also { view ->
            (sequencerContainer as android.widget.FrameLayout).addView(view)
            view.listener = object : SequencerView.Listener {
                override fun onTempoChanged(bpm: Float) {
                    audioEngine.setTempo(bpm)
                }

                override fun onPlayRequested() {
                    uploadPattern()
                    audioEngine.startSequencer()
                    startTransportPolling()
                }

                override fun onStopRequested() {
                    audioEngine.stopSequencer()
                    stopTransportPolling()
                    sequencerView.setPlayingStep(-1)
                }

                override fun onPatternChanged() {
                    uploadPattern()
                }
            }
        }

        showPads()
        loadDemoKit()
    }

    override fun onDestroy() {
        stopTransportPolling()
        audioEngine.stopSequencer()
        audioEngine.stop()
        audioEngine.release()
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private fun detectSampleRate(): Int {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val rate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        return rate?.toIntOrNull() ?: DEFAULT_SAMPLE_RATE
    }

    private fun showPads() {
        padsRecycler.visibility = View.VISIBLE
        mixerRecycler.visibility = View.GONE
        sequencerContainer.visibility = View.GONE
    }

    private fun showMixer() {
        padsRecycler.visibility = View.GONE
        mixerRecycler.visibility = View.VISIBLE
        sequencerContainer.visibility = View.GONE
    }

    private fun showSequencer() {
        padsRecycler.visibility = View.GONE
        mixerRecycler.visibility = View.GONE
        sequencerContainer.visibility = View.VISIBLE
    }

    /** Recopie le pattern courant dans le moteur natif. */
    private fun uploadPattern() {
        val pattern = sequencerView.currentPattern ?: return
        audioEngine.clearPattern()
        audioEngine.setPatternLength(pattern.totalSteps)
        pattern.forEachNote { step, instrumentIndex, velocity ->
            audioEngine.setStepNote(step, pattern.instrumentIds[instrumentIndex], velocity)
        }
    }

    private fun startTransportPolling() {
        transportHandler.removeCallbacks(transportPoller)
        transportHandler.post(transportPoller)
    }

    private fun stopTransportPolling() {
        transportHandler.removeCallbacks(transportPoller)
    }

    private fun loadDemoKit() {
        val kitDir = File(filesDir, "$DRUMKITS_DIR/$DEMO_KIT_NAME")
        if (!File(kitDir, DRUMKIT_XML).exists()) {
            copyAssetsTo("demokit", kitDir)
        }
        loadKit(kitDir)
    }

    private fun loadKit(kitDir: File) {
        val xmlFile = File(kitDir, DRUMKIT_XML)
        if (!xmlFile.isFile) {
            Toast.makeText(this, R.string.kit_xml_missing, Toast.LENGTH_LONG).show()
            return
        }
        try {
            val kit = xmlFile.inputStream().use { DrumkitParser().parse(it) }
            val errors = audioEngine.loadDrumkit(kit, kitDir)
            currentKit = kit
            kitNameText.text = kit.name
            padsAdapter.instruments = kit.instruments
            mixerAdapter.instruments = kit.instruments
            audioEngine.stopSequencer()
            stopTransportPolling()
            sequencerView.setKit(kit.instruments.map { it.id to it.name })
            uploadPattern()
            if (errors.isNotEmpty()) {
                Toast.makeText(
                    this,
                    getString(R.string.kit_sample_errors, errors.joinToString(", ")),
                    Toast.LENGTH_LONG,
                ).show()
            }
        } catch (e: Exception) {
            Toast.makeText(
                this,
                getString(R.string.kit_load_error, e.message),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun importKitFolder(treeUri: Uri) {
        Toast.makeText(this, R.string.kit_import_started, Toast.LENGTH_SHORT).show()
        ioExecutor.execute {
            try {
                val kitName = displayName(treeUri) ?: "kit"
                val targetDir = File(filesDir, "$DRUMKITS_DIR/${safeName(kitName)}")
                copyDocument(treeUri, resolveDocumentId(treeUri), targetDir)
                runOnUiThread { loadKit(findKitDir(targetDir)) }
            } catch (e: Exception) {
                showImportError(uri = treeUri, error = e)
            }
        }
    }

    private fun importKitArchive(uri: Uri) {
        Toast.makeText(this, R.string.kit_import_started, Toast.LENGTH_SHORT).show()
        ioExecutor.execute {
            try {
                val displayName = displayName(uri) ?: "kit.zip"
                val baseName = displayName.substringBeforeLast('.').ifBlank { "kit" }
                val targetDir = File(filesDir, "$DRUMKITS_DIR/${safeName(baseName)}")
                val input = contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException("Flux illisible")
                input.use { KitArchiveExtractor.extract(it, targetDir) }
                runOnUiThread { loadKit(findKitDir(targetDir)) }
            } catch (e: Exception) {
                showImportError(uri = uri, error = e)
            }
        }
    }

    private fun showImportError(uri: Uri, error: Exception) {
        runOnUiThread {
            Toast.makeText(
                this,
                getString(R.string.kit_import_error, "${error.message} (URI : $uri)"),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    /**
     * Identifiant de document tolerant : certains providers (Waydroid, gestionnaires
     * de fichiers tiers) renvoient des URI qui ne sont pas des « tree URI » au sens
     * strict de DocumentsContract.
     */
    private fun resolveDocumentId(uri: Uri): String {
        try {
            return DocumentsContract.getTreeDocumentId(uri)
        } catch (e: IllegalArgumentException) {
            // URI simple : on essaie l'identifiant de document.
        }
        try {
            return DocumentsContract.getDocumentId(uri)
        } catch (e: IllegalArgumentException) {
            // Dernier recours : dernier segment du chemin.
        }
        return uri.lastPathSegment
            ?: throw IllegalArgumentException("URI non supportée : $uri")
    }

    private fun documentUri(source: Uri, documentId: String): Uri = try {
        DocumentsContract.buildDocumentUriUsingTree(source, documentId)
    } catch (e: IllegalArgumentException) {
        DocumentsContract.buildDocumentUri(source.authority, documentId)
    }

    private fun childrenUri(source: Uri, documentId: String): Uri = try {
        DocumentsContract.buildChildDocumentsUriUsingTree(source, documentId)
    } catch (e: IllegalArgumentException) {
        DocumentsContract.buildChildDocumentsUri(source.authority, documentId)
    }

    private fun displayName(uri: Uri): String? {
        try {
            contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }
        } catch (e: Exception) {
            // Provider capricieux : le nom par défaut sera utilisé.
        }
        return null
    }

    private fun copyDocument(source: Uri, documentId: String, target: File) {
        val docUri = documentUri(source, documentId)
        if (contentResolver.getType(docUri) == DocumentsContract.Document.MIME_TYPE_DIR) {
            target.mkdirs()
            contentResolver.query(
                childrenUri(source, documentId),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0)
                    val name = displayName(documentUri(source, childId)) ?: continue
                    copyDocument(source, childId, File(target, safeName(name)))
                }
            }
        } else {
            target.parentFile?.mkdirs()
            contentResolver.openInputStream(docUri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    /** Trouve le dossier contenant le drumkit.xml, y compris dans les sous-dossiers. */
    private fun findKitDir(root: File): File {
        var level = listOf(root)
        repeat(MAX_KIT_DEPTH) {
            for (dir in level) {
                if (File(dir, DRUMKIT_XML).isFile) return dir
            }
            level = level.flatMap { dir ->
                dir.listFiles()?.filter { it.isDirectory } ?: emptyList()
            }
        }
        return root
    }

    private fun copyAssetsTo(assetDir: String, targetDir: File) {
        val names = assets.list(assetDir) ?: return
        targetDir.mkdirs()
        for (name in names) {
            assets.open("$assetDir/$name").use { input ->
                File(targetDir, name).outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    private fun safeName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_")

    companion object {
        private const val PAD_COLUMNS = 3
        private const val DEFAULT_SAMPLE_RATE = 44100
        private const val DRUMKITS_DIR = "drumkits"
        private const val DEMO_KIT_NAME = "demo"
        private const val DRUMKIT_XML = "drumkit.xml"
        private const val MAX_KIT_DEPTH = 3
        private const val TRANSPORT_POLL_MS = 60L
    }
}
