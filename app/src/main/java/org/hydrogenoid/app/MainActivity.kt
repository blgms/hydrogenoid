package org.hydrogenoid.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.InputFilter
import android.text.InputType
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
import org.hydrogenoid.app.audio.AudioEngine
import org.hydrogenoid.app.drumkit.Drumkit
import org.hydrogenoid.app.drumkit.DrumkitInstrument
import org.hydrogenoid.app.drumkit.DrumkitParser
import org.hydrogenoid.app.drumkit.KitArchiveExtractor
import org.hydrogenoid.app.drumkit.PanMapping
import org.hydrogenoid.app.music.Pattern
import org.hydrogenoid.app.music.PatternStore
import org.hydrogenoid.app.music.Quantizer
import org.hydrogenoid.app.music.Song
import org.hydrogenoid.app.music.SongSegment
import org.hydrogenoid.app.music.SongStore
import org.hydrogenoid.app.ui.MixerAdapter
import org.hydrogenoid.app.ui.PadsAdapter
import org.hydrogenoid.app.ui.SequencerView
import org.hydrogenoid.app.ui.SongView
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private enum class TransportState { STOPPED, PLAYING, PAUSED }
    private enum class PlaybackMode { PATTERN, SONG }

    private lateinit var audioEngine: AudioEngine
    private lateinit var kitNameText: TextView
    private lateinit var padsRecycler: RecyclerView
    private lateinit var padsContainer: View
    private lateinit var mixerRecycler: RecyclerView
    private lateinit var mixerContainer: View
    private lateinit var chansonContainer: FrameLayout
    private lateinit var sequencerContainer: FrameLayout
    private lateinit var tabLayout: TabLayout
    private lateinit var padsAdapter: PadsAdapter
    private lateinit var mixerAdapter: MixerAdapter
    private lateinit var sequencerView: SequencerView
    private lateinit var songView: SongView

    private lateinit var buttonPlay: Button
    private lateinit var buttonStop: Button
    private lateinit var buttonRecord: Button
    private lateinit var buttonPatternName: Button
    private lateinit var buttonClearPattern: Button
    private lateinit var buttonSignature: Button
    private lateinit var buttonBpm: Button

    private var currentKit: Drumkit? = null
    private var currentKitPath: String? = null
    private var sequencerInstruments: List<DrumkitInstrument> = emptyList()
    private var patterns: MutableList<Pattern> = mutableListOf(Pattern(emptyList()))
    private var song: Song = Song()
    private var playbackMode = PlaybackMode.PATTERN
    private var currentTab = TAB_PATTERN
    private var stateRestored = false
    private var patternSwitchPending = false
    private var metronomeEnabled = false
    private var currentPatternIndex = 0
    private var transportState = TransportState.STOPPED
    private var currentBpm = DEFAULT_BPM
    private var recordArmed = false
    private var quantizationSteps = 1

    private val storeFile: File get() = File(filesDir, STORE_FILE_NAME)
    private val songStoreFile: File get() = File(filesDir, SONG_STORE_FILE_NAME)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    // Playhead synchronisé sur chaque frame d'affichage tant que ça joue.
    private val choreographer = Choreographer.getInstance()
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (playbackMode == PlaybackMode.SONG) {
                songView.setPlaybackPosition(
                    audioEngine.songSegmentIndex(),
                    audioEngine.songRepetitionIndex(),
                    audioEngine.currentStep(),
                )
            } else {
                if (patternSwitchPending && !audioEngine.hasPendingPattern()) {
                    patternSwitchPending = false
                }
                sequencerView.setPlayingStep(audioEngine.currentStep())
            }
            if (audioEngine.isSequencerPlaying()) {
                choreographer.postFrameCallback(this)
            } else if (transportState == TransportState.PLAYING) {
                transportState = TransportState.STOPPED
                if (playbackMode == PlaybackMode.SONG) {
                    songView.setPlaybackPosition(-1, -1, -1)
                } else {
                    sequencerView.setPlayingStep(-1)
                }
                updateTransportButtons()
            }
        }
    }

    private val saveHandler = Handler(Looper.getMainLooper())
    private val saveRunnable = Runnable { saveState() }

    private val importFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importKitFolder(uri)
        }

    private val importArchiveLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importKitArchive(uri)
        }

    private val mixerListener = object : MixerAdapter.Listener {
        override fun onMasterVolume(volume: Float) {
            audioEngine.setMasterVolume(volume)
        }

        override fun onMonoChanged(mono: Boolean) {
            audioEngine.setMonoOutput(mono)
        }

        override fun onInstrumentChanged(instrumentIndex: Int) {
            val instrument = currentKit?.instruments?.getOrNull(instrumentIndex) ?: return
            val state = mixerAdapter.stateOf(instrumentIndex)
            val (panL, panR) = PanMapping.toGains(state.pan)
            audioEngine.setInstrumentParams(
                instrument.id, state.volume, panL, panR, instrument.gain,
                state.muted, state.soloed, instrument.applyVelocity,
            )
        }
    }

    private val sequencerListener = object : SequencerView.Listener {
        override fun onNoteChanged(step: Int, instrumentIndex: Int, velocity: Float) {
            val pattern = patterns[currentPatternIndex]
            if (instrumentIndex in pattern.instrumentIds.indices) {
                val instrumentId = pattern.instrumentIds[instrumentIndex]
                if (patternSwitchPending) {
                    // Bascule en attente : on édite le buffer qui prendra le relais.
                    audioEngine.setPendingStepNote(step, instrumentId, velocity)
                } else {
                    audioEngine.setStepNote(step, instrumentId, velocity)
                }
            }
            updateClearPatternDescription()
            scheduleSave()
        }

        override fun onPreviewRequested(instrumentIndex: Int, velocity: Float) {
            val pattern = patterns[currentPatternIndex]
            if (instrumentIndex in pattern.instrumentIds.indices) {
                audioEngine.trigger(pattern.instrumentIds[instrumentIndex], velocity)
            }
        }
    }

    private val songListener = object : SongView.Listener {
        override fun onAddSegmentRequested() = addSongSegment()
        override fun onDeleteSegmentRequested(index: Int) = deleteSongSegment(index)
        override fun onMoveSegmentRequested(index: Int, direction: Int) =
            moveSongSegment(index, direction)
        override fun onPatternRequested(index: Int) = showSongPatternDialog(index)
        override fun onRepetitionsRequested(index: Int) = showSongRepetitionsDialog(index)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!::audioEngine.isInitialized) {
            audioEngine = AudioEngine(detectSampleRate())
            if (!audioEngine.start()) {
                Toast.makeText(this, R.string.audio_start_error, Toast.LENGTH_LONG).show()
            }
            audioEngine.setTempo(currentBpm.toFloat())
            padsAdapter = PadsAdapter { instrument, velocity -> onPadHit(instrument, velocity) }
            mixerAdapter = MixerAdapter(mixerListener)
            sequencerView = SequencerView(this).also { it.listener = sequencerListener }
            songView = SongView(this).also { it.listener = songListener }
        }
        setContentView(R.layout.activity_main)
        bindUi()
        if (!stateRestored) {
            stateRestored = true
            restoreOrLoadDemo()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // L'activité n'est pas recréée (configChanges au manifeste) : le moteur
        // audio et la lecture en cours survivent à la rotation. On ré-inflate
        // le layout adapté à la nouvelle orientation et on rattache les vues.
        setContentView(R.layout.activity_main)
        bindUi()
    }

    /** Rattache les vues du layout courant aux contrôleurs existants. */
    private fun bindUi() {
        kitNameText = findViewById(R.id.kitNameText)
        padsRecycler = findViewById(R.id.padsRecycler)
        padsContainer = findViewById(R.id.padsContainer)
        mixerRecycler = findViewById(R.id.mixerRecycler)
        mixerContainer = findViewById(R.id.mixerContainer)
        chansonContainer = findViewById(R.id.chansonContainer)
        sequencerContainer = findViewById(R.id.sequencerContainer)
        tabLayout = findViewById(R.id.tabLayout)
        buttonPlay = findViewById(R.id.buttonPlay)
        buttonStop = findViewById(R.id.buttonStop)
        buttonRecord = findViewById(R.id.buttonRecord)
        buttonPatternName = findViewById(R.id.buttonPatternName)
        buttonClearPattern = findViewById(R.id.buttonClearPattern)
        buttonSignature = findViewById(R.id.buttonSignature)
        buttonBpm = findViewById(R.id.buttonBpm)

        padsRecycler.layoutManager = GridLayoutManager(this, PAD_COLUMNS)
        padsRecycler.adapter = padsAdapter
        mixerRecycler.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        mixerRecycler.adapter = mixerAdapter

        (sequencerView.parent as? ViewGroup)?.removeView(sequencerView)
        sequencerContainer.addView(sequencerView)
        (songView.parent as? ViewGroup)?.removeView(songView)
        chansonContainer.addView(songView)
        songView.setSong(song, patterns)

        setupTabs()
        setupTransportButtons()

        findViewById<Button>(R.id.buttonImportKit).setOnClickListener {
            importFolderLauncher.launch(null)
        }
        findViewById<Button>(R.id.buttonImportFile).setOnClickListener {
            importArchiveLauncher.launch(arrayOf("*/*"))
        }

        updateTransportButtons()
        updateRecordButton()
        updateMetronomeButton()
        updatePatternBar()
        showTab(currentTab)
        applyFullscreenForOrientation()
    }

    /** En paysage, la barre d'état est masquée pour gagner de la place. */
    private fun applyFullscreenForOrientation() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onPause() {
        saveState()
        super.onPause()
    }

    override fun onDestroy() {
        stopTransportPolling()
        saveHandler.removeCallbacks(saveRunnable)
        saveState()
        audioEngine.stopSequencer()
        audioEngine.stop()
        audioEngine.release()
        ioExecutor.shutdown()
        super.onDestroy()
    }

    // --- Onglets (Pads, Pattern, Chanson, Mixeur) ---

    private fun setupTabs() {
        listOf(R.string.tab_pads, R.string.tab_pattern, R.string.tab_chanson, R.string.tab_mixer)
            .forEach { label -> tabLayout.addTab(tabLayout.newTab().setText(label)) }
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = showTab(tab.position)
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
        showTab(currentTab)
        tabLayout.getTabAt(currentTab)?.select()
    }

    private fun showTab(tab: Int) {
        val newMode = when (tab) {
            TAB_PATTERN -> PlaybackMode.PATTERN
            TAB_SONG -> PlaybackMode.SONG
            else -> null
        }
        if (newMode != null && newMode != playbackMode) {
            if (transportState != TransportState.STOPPED) onStopClicked()
            if (recordArmed) {
                recordArmed = false
                updateRecordButton()
            }
            playbackMode = newMode
            patternSwitchPending = false
            audioEngine.setSongMode(newMode == PlaybackMode.SONG)
            if (newMode == PlaybackMode.PATTERN) {
                uploadPattern()
                updatePatternBar()
            }
        }
        currentTab = tab
        padsContainer.visibility = if (tab == TAB_PADS) View.VISIBLE else View.GONE
        sequencerContainer.visibility = if (tab == TAB_PATTERN) View.VISIBLE else View.GONE
        chansonContainer.visibility = if (tab == TAB_SONG) View.VISIBLE else View.GONE
        mixerContainer.visibility = if (tab == TAB_MIXER) View.VISIBLE else View.GONE
        updatePatternControls()
    }

    private fun updatePatternControls() {
        val enabled = playbackMode == PlaybackMode.PATTERN
        findViewById<Button>(R.id.buttonPatternPrev).isEnabled = enabled
        buttonPatternName.isEnabled = enabled
        findViewById<Button>(R.id.buttonPatternNext).isEnabled = enabled
        findViewById<Button>(R.id.buttonPatternAdd).isEnabled = enabled
        buttonClearPattern.isEnabled = enabled
        buttonSignature.isEnabled = enabled
        buttonRecord.isEnabled = enabled
    }

    // --- Transport ---

    private fun setupTransportButtons() {
        // Le thème Material3 teint par défaut les fonds de boutons (violet) :
        // on neutralise le tint pour laisser nos drawables parler.
        listOf(
            R.id.buttonPlay, R.id.buttonStop, R.id.buttonRecord,
            R.id.buttonPatternPrev, R.id.buttonPatternName, R.id.buttonPatternNext,
            R.id.buttonPatternAdd, R.id.buttonClearPattern, R.id.buttonSignature, R.id.buttonBpm,
        ).forEach { id -> findViewById<Button>(id).backgroundTintList = null }

        buttonPlay.setOnClickListener { onPlayPauseClicked() }
        buttonStop.setOnClickListener { onStopClicked() }
        buttonRecord.setOnClickListener { onRecordClicked() }
        buttonRecord.setOnLongClickListener {
            showQuantizationDialog()
            true
        }
        findViewById<Button>(R.id.buttonPatternPrev).setOnClickListener {
            selectPattern((currentPatternIndex + patterns.size - 1) % patterns.size)
        }
        findViewById<Button>(R.id.buttonPatternNext).setOnClickListener {
            selectPattern((currentPatternIndex + 1) % patterns.size)
        }
        findViewById<Button>(R.id.buttonPatternAdd).setOnClickListener { addPattern() }
        buttonClearPattern.setOnClickListener { confirmClearPattern() }
        buttonPatternName.setOnClickListener { showPatternListDialog() }
        buttonPatternName.setOnLongClickListener {
            showRenamePatternDialog()
            true
        }
        buttonSignature.setOnClickListener { showSignatureDialog() }
        buttonBpm.setOnClickListener { showBpmDialog() }
        buttonBpm.setOnLongClickListener {
            toggleMetronome()
            true
        }
    }

    // --- Métronome (appui long sur le bouton de tempo) ---

    private fun toggleMetronome() {
        metronomeEnabled = !metronomeEnabled
        audioEngine.setMetronome(metronomeEnabled)
        updateMetronomeButton()
        Toast.makeText(
            this,
            if (metronomeEnabled) R.string.metronome_on else R.string.metronome_off,
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun updateMetronomeButton() {
        buttonBpm.backgroundTintList = null
        buttonBpm.background = AppCompatResources.getDrawable(
            this,
            if (metronomeEnabled) R.drawable.bg_button_metronome else R.drawable.bg_button_rounded,
        )
    }

    private fun onPlayPauseClicked() {
        when (transportState) {
            TransportState.STOPPED -> {
                if (playbackMode == PlaybackMode.SONG) {
                    if (!uploadSong()) {
                        Toast.makeText(
                            this,
                            if (song.segments.isEmpty()) {
                                R.string.song_empty_error
                            } else {
                                R.string.song_invalid_pattern_error
                            },
                            Toast.LENGTH_SHORT,
                        ).show()
                        return
                    }
                } else {
                    uploadPattern()
                }
                audioEngine.startSequencer()
                transportState = TransportState.PLAYING
                startTransportPolling()
            }
            TransportState.PAUSED -> {
                audioEngine.startSequencer()
                transportState = TransportState.PLAYING
                startTransportPolling()
            }
            TransportState.PLAYING -> {
                audioEngine.pauseSequencer()
                transportState = TransportState.PAUSED
                stopTransportPolling()
            }
        }
        updateTransportButtons()
    }

    private fun onStopClicked() {
        // Stop désarme aussi l'enregistrement.
        if (recordArmed) {
            recordArmed = false
            updateRecordButton()
        }
        if (transportState == TransportState.STOPPED) return
        audioEngine.stopSequencer()
        patternSwitchPending = false
        transportState = TransportState.STOPPED
        stopTransportPolling()
        sequencerView.setPlayingStep(-1)
        if (::songView.isInitialized) songView.setPlaybackPosition(-1, -1, -1)
        updateTransportButtons()
    }

    private fun onRecordClicked() {
        if (playbackMode != PlaybackMode.PATTERN) return
        // Arme/désarme uniquement : la lecture se lance avec le bouton Play.
        recordArmed = !recordArmed
        updateRecordButton()
    }

    private fun updateTransportButtons() {
        val playing = transportState == TransportState.PLAYING
        buttonPlay.isEnabled = true
        buttonStop.isEnabled = transportState != TransportState.STOPPED
        buttonRecord.isEnabled = playbackMode == PlaybackMode.PATTERN
        buttonPlay.text = getString(if (playing) R.string.transport_pause else R.string.transport_play)
        buttonPlay.textSize = if (playing) 11f else 20f
        buttonPlay.contentDescription = getString(
            when (transportState) {
                TransportState.PLAYING -> R.string.cd_pause
                TransportState.PAUSED -> R.string.cd_resume
                TransportState.STOPPED -> R.string.cd_play
            },
        )
        buttonPlay.backgroundTintList = null
        buttonPlay.background = AppCompatResources.getDrawable(
            this,
            if (playing) R.drawable.bg_button_play else R.drawable.bg_button_play_idle,
        )
        buttonPlay.setTextColor(if (playing) Color.BLACK else Color.WHITE)
        updatePatternControls()
    }

    private fun updateRecordButton() {
        buttonRecord.backgroundTintList = null
        buttonRecord.background = AppCompatResources.getDrawable(
            this,
            // Désarmé : rouge discret ; armé : rouge franc.
            if (recordArmed) R.drawable.bg_button_record else R.drawable.bg_button_record_idle,
        )
    }

    private fun startTransportPolling() {
        choreographer.removeFrameCallback(frameCallback)
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stopTransportPolling() {
        choreographer.removeFrameCallback(frameCallback)
    }

    private fun confirmClearPattern() {
        val pattern = patterns[currentPatternIndex]
        val delete = pattern.isEmpty()
        if (delete && patterns.size == 1) {
            Toast.makeText(this, R.string.last_pattern_error, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(if (delete) R.string.delete_pattern_title else R.string.clear_pattern_title)
            .setMessage(
                if (delete) {
                    getString(R.string.delete_pattern_message, patternDisplayName(currentPatternIndex))
                } else {
                    getString(R.string.clear_pattern_message)
                },
            )
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (delete) {
                    deleteCurrentPattern()
                } else {
                    onStopClicked()
                    sequencerView.clearPattern()
                    uploadPattern()
                    updatePatternBar()
                    scheduleSave()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- Patterns ---

    private fun selectPattern(index: Int) {
        if (index !in patterns.indices || index == currentPatternIndex) return
        currentPatternIndex = index
        onCurrentPatternChanged()
    }

    private fun addPattern() {
        val current = patterns[currentPatternIndex]
        val pattern = Pattern(sequencerInstruments.map { it.id })
        pattern.setTimeSignature(current.numerator, current.denominator, current.bars)
        val index = currentPatternIndex + 1
        patterns.add(index, pattern)
        song.onPatternInserted(index)
        currentPatternIndex = index
        onCurrentPatternChanged()
    }

    private fun deleteCurrentPattern() {
        if (patterns.size <= 1) return
        if (song.usesPattern(currentPatternIndex)) {
            Toast.makeText(this, R.string.pattern_used_in_song, Toast.LENGTH_SHORT).show()
            return
        }
        val removedIndex = currentPatternIndex
        patterns.removeAt(removedIndex)
        song.onPatternRemoved(removedIndex)
        currentPatternIndex = minOf(removedIndex, patterns.lastIndex)
        onCurrentPatternChanged()
    }

    private fun onCurrentPatternChanged() {
        sequencerView.setPattern(
            patterns[currentPatternIndex],
            sequencerInstruments.map { it.name },
        )
        when {
            playbackMode == PlaybackMode.SONG -> {
                if (transportState != TransportState.STOPPED) onStopClicked()
            }
            transportState == TransportState.PLAYING -> {
                queuePatternUpload()
                patternSwitchPending = true
            }
            else -> uploadPattern()
        }
        updatePatternBar()
        if (::songView.isInitialized) songView.setSong(song, patterns)
        scheduleSave()
    }

    private fun queuePatternUpload() {
        val pattern = patterns[currentPatternIndex]
        audioEngine.clearPendingPattern()
        audioEngine.setPendingPatternLength(pattern.totalSteps)
        pattern.forEachNote { step, instrumentIndex, velocity ->
            audioEngine.setPendingStepNote(step, pattern.instrumentIds[instrumentIndex], velocity)
        }
        audioEngine.commitPendingPattern()
    }

    private fun bindCurrentPattern() {
        sequencerView.setPattern(
            patterns[currentPatternIndex],
            sequencerInstruments.map { it.name },
        )
        uploadPattern()
    }

    private fun uploadPattern() {
        patternSwitchPending = false
        audioEngine.cancelPendingPattern()
        val pattern = patterns[currentPatternIndex]
        audioEngine.clearPattern()
        audioEngine.setPatternLength(pattern.totalSteps)
        pattern.forEachNote { step, instrumentIndex, velocity ->
            audioEngine.setStepNote(step, pattern.instrumentIds[instrumentIndex], velocity)
        }
    }

    private fun patternDisplayName(index: Int): String =
        patterns.getOrNull(index)?.name
            ?: getString(R.string.pattern_name_format, index + 1)

    private fun updatePatternBar() {
        val pattern = patterns[currentPatternIndex]
        if (playbackMode == PlaybackMode.PATTERN) {
            audioEngine.setMetronomeSignature(pattern.numerator, pattern.denominator)
        }
        val displayName = patternDisplayName(currentPatternIndex)
        buttonPatternName.text = displayName
        buttonPatternName.contentDescription = getString(R.string.cd_pattern_name, displayName)
        updateClearPatternDescription()
        buttonSignature.text = getString(
            R.string.signature_format, pattern.numerator, pattern.denominator,
        )
        buttonBpm.text = getString(R.string.sequencer_tempo_format, currentBpm)
    }

    private fun updateClearPatternDescription() {
        buttonClearPattern.contentDescription = getString(
            if (patterns[currentPatternIndex].isEmpty()) {
                R.string.cd_delete_pattern
            } else {
                R.string.cd_clear_pattern
            },
        )
    }

    private fun showPatternListDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.pattern_dialog_title)
            .setItems(patterns.indices.map { patternDisplayName(it) }.toTypedArray()) { _, which ->
                selectPattern(which)
            }
            .show()
    }

    private fun showRenamePatternDialog() {
        val pattern = patterns[currentPatternIndex]
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(Pattern.MAX_NAME_LENGTH))
            hint = getString(R.string.pattern_rename_hint, currentPatternIndex + 1)
            setText(pattern.name)
            setSelection(text.length)
        }
        val container = LinearLayout(this).apply {
            setPadding(32, 24, 32, 0)
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.rename_pattern_title)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                pattern.rename(input.text.toString())
                updatePatternBar()
                if (::songView.isInitialized) songView.setSong(song, patterns)
                scheduleSave()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSignatureDialog() {
        val pattern = patterns[currentPatternIndex]
        val numeratorSpinner = makeSpinner((1..Pattern.MAX_NUMERATOR).map { it.toString() })
        val denominatorSpinner = makeSpinner(Pattern.ALLOWED_DENOMINATORS.map { it.toString() })
        val barsSpinner = makeSpinner((1..Pattern.MAX_BARS).map { it.toString() })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(32, 24, 32, 0)
            addView(numeratorSpinner)
            addView(TextView(this@MainActivity).apply { text = "/"; textSize = 18f })
            addView(denominatorSpinner)
            addView(TextView(this@MainActivity).apply {
                text = "×"; textSize = 18f; setPadding(24, 0, 8, 0)
            })
            addView(barsSpinner)
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.signature_bars_label); setPadding(8, 0, 0, 0)
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.signature_dialog_title)
            .setView(row)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onStopClicked()
                // Lectures défensives : en cas de valeur illisible, on conserve
                // la valeur actuelle plutôt que de tronquer le pattern.
                val numerator = numeratorSpinner.selectedItem?.toString()?.toIntOrNull()
                    ?: pattern.numerator
                val denominator = denominatorSpinner.selectedItem?.toString()?.toIntOrNull()
                    ?: pattern.denominator
                val bars = barsSpinner.selectedItem?.toString()?.toIntOrNull()
                    ?: pattern.bars
                pattern.setTimeSignature(numerator, denominator, bars)
                sequencerView.refresh()
                uploadPattern()
                updatePatternBar()
                scheduleSave()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        // setSelection avant l'attachement à la fenêtre n'est pas fiable sur
        // Spinner : on applique les sélections une fois le dialogue affiché.
        dialog.setOnShowListener {
            numeratorSpinner.setSelection(pattern.numerator - 1)
            denominatorSpinner.setSelection(
                Pattern.ALLOWED_DENOMINATORS.indexOf(pattern.denominator),
            )
            barsSpinner.setSelection(pattern.bars - 1)
        }
        dialog.show()
    }

    private fun showBpmDialog() {
        val valueText = TextView(this).apply {
            text = getString(R.string.sequencer_tempo_format, currentBpm)
            gravity = Gravity.CENTER
            textSize = 20f
        }
        val slider = Slider(this).apply {
            valueFrom = MIN_BPM.toFloat()
            valueTo = MAX_BPM.toFloat()
            stepSize = 1f
            value = currentBpm.toFloat()
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    currentBpm = value.toInt()
                    audioEngine.setTempo(value)
                    valueText.text = getString(R.string.sequencer_tempo_format, currentBpm)
                    buttonBpm.text = getString(R.string.sequencer_tempo_format, currentBpm)
                    scheduleSave()
                }
            }
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
            addView(valueText)
            addView(slider, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.bpm_dialog_title)
            .setView(container)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showQuantizationDialog() {
        val pattern = patterns[currentPatternIndex]
        val options = listOf(
            getString(R.string.quantization_step) to 1,
            getString(R.string.quantization_eighth) to 2,
            getString(R.string.quantization_quarter) to 4,
            getString(R.string.quantization_half) to 8,
            getString(R.string.quantization_bar) to pattern.stepsPerBar,
        )
        val checked = options.indexOfFirst { it.second == quantizationSteps }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.quantization_dialog_title)
            .setSingleChoiceItems(options.map { it.first }.toTypedArray(), checked) { dialog, which ->
                quantizationSteps = options[which].second
                dialog.dismiss()
            }
            .show()
    }

    private fun makeSpinner(values: List<String>): Spinner =
        Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_item, values,
            ).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
        }

    // --- Chanson ---

    private fun uploadSong(): Boolean {
        if (song.segments.isEmpty() || song.segments.size > Song.MAX_SEGMENTS) return false
        if (song.segments.any { it.patternIndex !in patterns.indices }) return false
        audioEngine.setSongMode(true)
        audioEngine.clearSong()
        audioEngine.setSongSegmentCount(song.segments.size)
        song.segments.forEachIndexed { index, segment ->
            val pattern = patterns[segment.patternIndex]
            audioEngine.setSongSegmentInfo(
                index,
                segment.repetitions,
                pattern.totalSteps,
                pattern.numerator,
                pattern.denominator,
            )
            pattern.forEachNote { step, instrumentIndex, velocity ->
                audioEngine.setSongStepNote(
                    index,
                    step,
                    pattern.instrumentIds[instrumentIndex],
                    velocity,
                )
            }
        }
        return true
    }

    private fun stopForSongEdit() {
        if (transportState != TransportState.STOPPED) onStopClicked()
    }

    private fun onSongChanged() {
        songView.setSong(song, patterns)
        scheduleSave()
    }

    private fun addSongSegment() {
        if (song.segments.size >= Song.MAX_SEGMENTS) {
            Toast.makeText(this, R.string.song_too_many_segments, Toast.LENGTH_SHORT).show()
            return
        }
        stopForSongEdit()
        val index = (songView.selectedSegment() + 1).coerceIn(0, song.segments.size)
        song.addSegment(currentPatternIndex.coerceIn(patterns.indices), index)
        songView.setSelectedSegment(index)
        onSongChanged()
    }

    private fun deleteSongSegment(index: Int) {
        if (index !in song.segments.indices) return
        stopForSongEdit()
        song.removeSegment(index)
        if (song.segments.isNotEmpty()) {
            songView.setSelectedSegment(minOf(index, song.segments.lastIndex))
        }
        onSongChanged()
    }

    private fun moveSongSegment(index: Int, direction: Int) {
        val target = index + direction
        if (index !in song.segments.indices || target !in song.segments.indices) return
        stopForSongEdit()
        song.moveSegment(index, target)
        songView.setSelectedSegment(target)
        onSongChanged()
    }

    private fun showSongPatternDialog(index: Int) {
        if (index !in song.segments.indices) return
        AlertDialog.Builder(this)
            .setTitle(R.string.song_pattern_dialog_title)
            .setItems(patterns.indices.map { patternDisplayName(it) }.toTypedArray()) { _, which ->
                stopForSongEdit()
                song.setPatternIndex(index, which)
                songView.setSelectedSegment(index)
                onSongChanged()
            }
            .show()
    }

    private fun showSongRepetitionsDialog(index: Int) {
        val segment = song.segments.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.song_repetitions_dialog_title)
            .setSingleChoiceItems(
                (1..SongSegment.MAX_REPETITIONS).map { it.toString() }.toTypedArray(),
                segment.repetitions - 1,
            ) { dialog, which ->
                stopForSongEdit()
                song.setRepetitions(index, which + 1)
                songView.setSelectedSegment(index)
                onSongChanged()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- Pads et enregistrement ---

    private fun onPadHit(instrument: DrumkitInstrument, velocity: Float) {
        audioEngine.trigger(instrument.id, velocity)
        if (playbackMode != PlaybackMode.PATTERN || !recordArmed ||
            transportState != TransportState.PLAYING
        ) return
        val position = audioEngine.transportPositionSteps()
        if (position < 0f) return
        val pattern = patterns[currentPatternIndex]
        val step = Quantizer.quantizeStep(position, pattern.totalSteps, quantizationSteps)
        val index = sequencerInstruments.indexOfFirst { it.id == instrument.id }
        if (index < 0) return
        pattern.setVelocity(step, index, velocity)
        if (patternSwitchPending) {
            audioEngine.setPendingStepNote(step, instrument.id, velocity)
        } else {
            audioEngine.setStepNote(step, instrument.id, velocity)
        }
        sequencerView.refreshStep(step)
        updateClearPatternDescription()
        scheduleSave()
    }

    // --- Persistance ---

    private fun scheduleSave() {
        saveHandler.removeCallbacks(saveRunnable)
        saveHandler.postDelayed(saveRunnable, SAVE_DEBOUNCE_MS)
    }

    private fun saveState() {
        PatternStore.save(storeFile, patterns, currentPatternIndex, currentBpm, currentKitPath)
        SongStore.save(songStoreFile, song)
    }

    private fun restoreOrLoadDemo() {
        val saved = PatternStore.read(storeFile)
        val savedSong = SongStore.read(songStoreFile)
        if (savedSong != null) song = savedSong
        if (saved != null) {
            patterns = MutableList(saved.patternCount.coerceAtLeast(1)) { Pattern(emptyList()) }
            currentPatternIndex = saved.currentIndex.coerceIn(0, patterns.lastIndex)
            currentBpm = saved.bpm.coerceIn(MIN_BPM, MAX_BPM)
            audioEngine.setTempo(currentBpm.toFloat())
        }
        song.sanitize(patterns.size)
        // Le chemin sauvegardé peut être relatif à filesDir (nouveau format)
        // ou un simple nom de dossier (ancien format) : on essaie les deux,
        // puis on re-valide avec findKitDir (kits imbriqués).
        val savedKitDir = saved?.kitDirName?.let { raw ->
            listOf(File(filesDir, raw), File(filesDir, "$DRUMKITS_DIR/$raw"))
                .firstOrNull { it.exists() }
                ?.let { findKitDir(it) }
                ?.takeIf { File(it, DRUMKIT_XML).isFile }
        }
        if (savedKitDir != null) loadKit(savedKitDir) else loadDemoKit()
        if (saved != null) {
            PatternStore.apply(saved, patterns)
            bindCurrentPattern()
            updatePatternBar()
        }
        songView.setSong(song, patterns)
    }

    // --- Chargement de kits ---

    private fun detectSampleRate(): Int {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val rate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        return rate?.toIntOrNull() ?: DEFAULT_SAMPLE_RATE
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
            // Mémoriser l'état de lecture pour une reprise automatique après
            // le chargement du nouveau kit.
            val resumePlayback = transportState == TransportState.PLAYING
            // Arrêter le transport AVANT de remplacer les samples : les voix en
            // cours pointent vers les anciens buffers ; les libérer pendant la
            // lecture produirait du bruit (voire un crash natif).
            onStopClicked()
            val errors = audioEngine.loadDrumkit(kit, kitDir)
            currentKit = kit
            // Chemin relatif à filesDir : un .h2drumkit contient souvent un
            // sous-dossier, le simple nom ne suffirait pas à le restaurer.
            currentKitPath = runCatching { kitDir.relativeTo(filesDir).path }
                .getOrNull() ?: kitDir.name
            kitNameText.text = kit.name
            padsAdapter.instruments = kit.instruments
            mixerAdapter.instruments = kit.instruments

            val newInstruments = kit.instruments.take(Pattern.MAX_INSTRUMENTS)
            // Conservation des patterns au changement de kit : les notes sont
            // attachées à la position de l'instrument (sémantique Hydrogen),
            // pas recréées — seul le mapping des ids natifs est mis à jour.
            val newIds = newInstruments.map { it.id }
            patterns.forEach { it.setInstrumentIds(newIds) }
            sequencerInstruments = newInstruments
            sequencerView.setPlayingStep(-1)
            sequencerView.setPattern(
                patterns[currentPatternIndex],
                sequencerInstruments.map { it.name },
            )
            if (playbackMode == PlaybackMode.PATTERN) uploadPattern()
            songView.setSong(song, patterns)
            updatePatternBar()
            updateTransportButtons()

            if (resumePlayback) {
                val canResume = playbackMode != PlaybackMode.SONG || uploadSong()
                if (canResume) {
                    audioEngine.startSequencer()
                    transportState = TransportState.PLAYING
                    startTransportPolling()
                    updateTransportButtons()
                } else {
                    Toast.makeText(this, R.string.song_empty_error, Toast.LENGTH_SHORT).show()
                }
            }
            scheduleSave()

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
        private const val DEFAULT_BPM = 120
        private const val MIN_BPM = 40
        private const val MAX_BPM = 240
        private const val TAB_PADS = 0
        private const val TAB_PATTERN = 1
        private const val TAB_SONG = 2
        private const val TAB_MIXER = 3
        private const val STORE_FILE_NAME = "patterns.txt"
        private const val SONG_STORE_FILE_NAME = "song.txt"
        private const val SAVE_DEBOUNCE_MS = 500L
    }
}
