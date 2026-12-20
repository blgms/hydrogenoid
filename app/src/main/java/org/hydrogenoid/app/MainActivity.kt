package org.hydrogenoid.app

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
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
import org.hydrogenoid.app.drumkit.PanMapping
import org.hydrogenoid.app.ui.MixerAdapter
import org.hydrogenoid.app.ui.PadsAdapter
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var audioEngine: AudioEngine
    private lateinit var kitNameText: TextView
    private lateinit var padsRecycler: RecyclerView
    private lateinit var mixerRecycler: RecyclerView
    private lateinit var padsAdapter: PadsAdapter
    private lateinit var mixerAdapter: MixerAdapter

    private var currentKit: Drumkit? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val importKitLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importKit(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        kitNameText = findViewById(R.id.kitNameText)
        padsRecycler = findViewById(R.id.padsRecycler)
        mixerRecycler = findViewById(R.id.mixerRecycler)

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
        findViewById<Button>(R.id.buttonImportKit).setOnClickListener {
            importKitLauncher.launch(null)
        }
        findViewById<Slider>(R.id.masterVolumeSlider).addOnChangeListener { _, value, _ ->
            audioEngine.setMasterVolume(value)
        }

        showPads()
        loadDemoKit()
    }

    override fun onDestroy() {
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
    }

    private fun showMixer() {
        padsRecycler.visibility = View.GONE
        mixerRecycler.visibility = View.VISIBLE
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

    private fun importKit(treeUri: Uri) {
        Toast.makeText(this, R.string.kit_import_started, Toast.LENGTH_SHORT).show()
        ioExecutor.execute {
            try {
                val kitName = displayName(treeUri) ?: "kit"
                val targetDir = File(filesDir, "$DRUMKITS_DIR/${safeName(kitName)}")
                copyDocument(treeUri, DocumentsContract.getTreeDocumentId(treeUri), targetDir)
                runOnUiThread { loadKit(targetDir) }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        getString(R.string.kit_import_error, e.message),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun displayName(uri: Uri): String? {
        contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return null
    }

    private fun copyDocument(treeUri: Uri, documentId: String, target: File) {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        if (contentResolver.getType(docUri) == DocumentsContract.Document.MIME_TYPE_DIR) {
            target.mkdirs()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
            contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0)
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    val name = displayName(childUri) ?: continue
                    copyDocument(treeUri, childId, File(target, safeName(name)))
                }
            }
        } else {
            target.parentFile?.mkdirs()
            contentResolver.openInputStream(docUri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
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
    }
}
