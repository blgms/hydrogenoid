package org.hydrogenoid.core.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.hydrogenoid.core.engine.AudioEngine
import org.hydrogenoid.core.engine.ExportFormat
import org.hydrogenoid.core.engine.MeterFrame
import org.hydrogenoid.core.engine.MidiSettings
import org.hydrogenoid.core.engine.RenderRequest
import org.hydrogenoid.core.engine.TransportState
import org.hydrogenoid.core.format.H2PatternFormat
import org.hydrogenoid.core.format.H2SongFormat
import org.hydrogenoid.core.format.MidiSongConverter
import org.hydrogenoid.core.format.PatternFile
import org.hydrogenoid.core.model.CompressorSettings
import org.hydrogenoid.core.model.Instrument
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.PatternModeKind
import org.hydrogenoid.core.model.PlaybackMode
import org.hydrogenoid.core.model.ReverbSettings
import org.hydrogenoid.core.model.Song
import org.hydrogenoid.core.model.TICKS_PER_BAR
import kotlin.math.abs
import kotlin.math.roundToInt

data class ExportSettings(
    val sampleRate: Int = 48000,
    val format: ExportFormat = ExportFormat.PCM24,
    val tailSeconds: Float = 3f,
    val loops: Int = 1,
    val includeMetronome: Boolean = false,
)

data class AppState(
    val song: Song = Song(),
    val songPath: String? = null,
    val modified: Boolean = false,
    val selectedPattern: Int = 0,
    val selectedInstrument: Int = 0,
    /** Mode pattern « empilé » : patterns joués ensemble. */
    val stackedPatterns: Set<Int> = emptySet(),
    val resolution: GridResolution = GridResolution.SIXTEENTH,
    val metronomeOn: Boolean = false,
    val metronomeVolume: Float = 0.5f,
    val recording: Boolean = false,
    val kits: List<KitInfo> = emptyList(),
    val missingSamples: List<String> = emptyList(),
    val message: String? = null,
    val busy: String? = null,
    val progress: Float? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val audioOk: Boolean = false,
    val audioDescription: String = "",
    val midiSettings: MidiSettings = MidiSettings(),
    val midiInputs: List<MidiDeviceInfo> = emptyList(),
    val midiConnected: String? = null,
    val midiLearn: Boolean = false,
    val lastMidiNote: Int? = null,
    val exportSettings: ExportSettings = ExportSettings(),
) {
    val pattern: Pattern? get() = song.patterns.getOrNull(selectedPattern)
    val instrument: Instrument? get() = song.instruments.getOrNull(selectedInstrument)
}

/**
 * Contrôleur de l'application, commun à Android et au PC : il détient l'état
 * (chanson, sélection, réglages), applique les éditions avec annuler/rétablir,
 * tient le moteur audio à jour et orchestre imports et exports.
 * Toutes les méthodes publiques s'appellent depuis le fil de l'interface.
 */
class AppController(
    private val engine: AudioEngine,
    private val kits: KitRepository,
    private val storage: Storage,
    val platform: PlatformServices,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val autosavePath: String,
) {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val _transport = MutableStateFlow(TransportState())
    val transport: StateFlow<TransportState> = _transport.asStateFlow()

    private val _meters = MutableStateFlow<MeterFrame?>(null)
    val meters: StateFlow<MeterFrame?> = _meters.asStateFlow()

    private data class Snapshot(val song: Song, val selectedPattern: Int, val key: String?, val time: Long)

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var pollJob: Job? = null
    private var autosaveJob: Job? = null
    private var pendingSongSync: Job? = null
    private var metersEnabled = false
    private var tapTimes = mutableListOf<Long>()
    private var clock: () -> Long = { 0L }

    val song: Song get() = _state.value.song

    // =================================================================== cycle de vie

    /** [nowMs] : horloge monotone en millisecondes (tap tempo, regroupement des annulations). */
    fun start(nowMs: () -> Long) {
        clock = nowMs
        val settings = runCatching { storage.loadSettings() }.getOrDefault(emptyMap())
        applySettings(settings)
        val ok = engine.start()
        _state.update { it.copy(audioOk = ok, audioDescription = engine.description()) }
        if (!ok) message("La sortie audio n'a pas pu démarrer : ${engine.description()}")

        scope.launch {
            val kitList = withContext(io) { kits.list() }
            _state.update { it.copy(kits = kitList) }
            val restored = withContext(io) { restoreSession(settings) }
            if (restored == null) {
                val defaultKit = kitList.firstOrNull { it.name == DEFAULT_KIT } ?: kitList.firstOrNull()
                val kit = defaultKit?.let { k -> withContext(io) { runCatching { kits.load(k.directory) }.getOrNull() } }
                setSong(SongEdits.newSong(kit), path = null, modified = false)
            } else {
                setSong(restored.first, restored.second, restored.third)
            }
            refreshMidiInputs()
            settings["midi.device"]?.let { id -> if (_state.value.midiInputs.any { it.id == id }) connectMidi(id) }
        }
        pollJob = scope.launch {
            var lastPlaying = false
            var counter = 0
            while (isActive) {
                val t = engine.transport()
                _transport.value = t
                if (t.playing != lastPlaying) {
                    lastPlaying = t.playing
                    platform.keepScreenOn(t.playing)
                }
                if (metersEnabled && counter % 2 == 0) {
                    _meters.value = engine.meters(song.instruments.size)
                }
                counter++
                delay(33)
            }
        }
    }

    fun dispose() {
        pollJob?.cancel()
        autosaveNow()
        platform.closeMidiInputs()
        engine.stop()
        engine.release()
    }

    fun setMetersEnabled(enabled: Boolean) {
        metersEnabled = enabled
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun message(text: String) = _state.update { it.copy(message = text) }

    // ================================================================= chanson / sync

    private suspend fun setSong(song: Song, path: String?, modified: Boolean) {
        undoStack.clear()
        redoStack.clear()
        val selected = 0
        _state.update {
            it.copy(
                song = song, songPath = path, modified = modified, selectedPattern = selected,
                selectedInstrument = 0, stackedPatterns = emptySet(), canUndo = false, canRedo = false,
            )
        }
        engine.stopTransport(rewind = true)
        reloadInstruments()
        syncSong()
        syncPlayback()
    }

    /** Recharge les échantillons (changement de kit ou d'instruments). */
    private suspend fun reloadInstruments() {
        val s = song
        val path = _state.value.songPath
        _state.update { it.copy(busy = "Chargement des échantillons…") }
        // Volume des composants du kit (componentList d'Hydrogen) appliqué au gain des composants.
        val forEngine = s.instruments.map { inst ->
            inst.copy(components = inst.components.map { c ->
                c.copy(gain = c.gain * (s.components.firstOrNull { it.id == c.componentId }?.volume ?: 1f))
            })
        }
        val report = withContext(io) {
            runCatching {
                engine.loadInstruments(forEngine) { inst, ci, li ->
                    inst.components.getOrNull(ci)?.layers?.getOrNull(li)?.let { kits.resolveSample(inst, it, path) }
                }
            }
        }
        _state.update { it.copy(busy = null) }
        report.onSuccess { r ->
            _state.update { it.copy(missingSamples = r.missingSamples) }
            if (r.missingSamples.isNotEmpty()) {
                message("${r.missingSamples.size} échantillon(s) introuvable(s) — kit « ${s.instruments.firstOrNull()?.drumkitName ?: "?"} » non installé ?")
            }
        }.onFailure { message("Erreur de chargement des échantillons : ${it.message}") }
        syncMixer()
    }

    private fun syncSong() {
        pendingSongSync?.cancel()
        pendingSongSync = null
        engine.loadSong(song)
    }

    private fun syncMixer() {
        val s = song
        s.instruments.forEachIndexed { i, inst -> engine.setMix(i, inst.volume, inst.pan, inst.isMuted, inst.isSoloed) }
        engine.setMaster(s.volume, s.masterLimiter)
    }

    private fun syncPlayback() {
        val st = _state.value
        val s = st.song
        engine.setMode(s.mode)
        engine.setLoop(s.loopEnabled)
        engine.setMetronome(st.metronomeOn, s.metronomeVolume)
        engine.setGroove(s.swingFactor, s.humanizeTime, s.humanizeVelocity)
        engine.setBpm(s.bpm)
        syncSelection(immediate = true)
    }

    private fun playingSelection(st: AppState = _state.value): List<Int> =
        if (st.song.patternModeKind == PatternModeKind.STACKED && st.stackedPatterns.isNotEmpty()) {
            st.stackedPatterns.filter { it in st.song.patterns.indices }.sorted()
        } else {
            listOf(st.selectedPattern).filter { it in st.song.patterns.indices }
        }

    private fun syncSelection(immediate: Boolean) {
        engine.setPatternSelection(playingSelection(), immediate)
    }

    /**
     * Applique une édition de la chanson avec annulation. [key] regroupe les
     * éditions continues (glissement d'un fader) en une seule étape.
     */
    private fun edit(key: String? = null, syncEngine: Boolean = true, transform: (Song) -> Song) {
        val before = _state.value
        val after = transform(before.song)
        if (after == before.song) return
        val now = clock()
        val last = undoStack.lastOrNull()
        if (key == null || last == null || last.key != key || now - last.time > 1500) {
            undoStack.addLast(Snapshot(before.song, before.selectedPattern, key, now))
            if (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        }
        redoStack.clear()
        _state.update {
            it.copy(
                song = after, modified = true, canUndo = undoStack.isNotEmpty(), canRedo = false,
                selectedPattern = it.selectedPattern.coerceIn(0, (after.patterns.size - 1).coerceAtLeast(0)),
                selectedInstrument = it.selectedInstrument.coerceIn(0, (after.instruments.size - 1).coerceAtLeast(0)),
            )
        }
        if (syncEngine) syncSong()
        scheduleAutosave()
    }

    fun undo() = restoreFrom(undoStack, redoStack)

    fun redo() = restoreFrom(redoStack, undoStack)

    private fun restoreFrom(from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>) {
        val snap = from.removeLastOrNull() ?: return
        val cur = _state.value
        to.addLast(Snapshot(cur.song, cur.selectedPattern, null, clock()))
        val instrumentsChanged = cur.song.instruments.map { it.components } != snap.song.instruments.map { it.components }
        _state.update {
            it.copy(
                song = snap.song, selectedPattern = snap.selectedPattern.coerceIn(0, (snap.song.patterns.size - 1).coerceAtLeast(0)),
                modified = true, canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty(),
            )
        }
        if (instrumentsChanged) scope.launch { reloadInstruments() } else syncMixer()
        syncSong()
        syncPlayback()
        scheduleAutosave()
    }

    // =========================================================================== transport

    fun togglePlay() {
        if (_transport.value.playing) engine.stopTransport(rewind = false) else {
            syncSelection(immediate = true)
            engine.play()
        }
    }

    fun stop() {
        engine.stopTransport(rewind = true)
        if (_state.value.recording) _state.update { it.copy(recording = false) }
    }

    fun setMode(mode: PlaybackMode) {
        edit(syncEngine = false) { it.copy(mode = mode) }
        engine.setMode(mode)
        if (mode == PlaybackMode.SONG && song.sequence.isEmpty()) message("La séquence est vide : ajoute des patterns dans l'éditeur de chanson.")
    }

    fun setBpm(bpm: Float) {
        val v = (bpm * 100f).roundToInt() / 100f
        edit(key = "bpm", syncEngine = false) { it.copy(bpm = v.coerceIn(20f, 400f)) }
        engine.setBpm(song.bpm)
    }

    /** Tempo tapé : moyenne des derniers intervalles. */
    fun tapTempo() {
        val now = clock()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2000) tapTimes.clear()
        tapTimes.add(now)
        if (tapTimes.size > 6) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            val intervals = tapTimes.zipWithNext { a, b -> b - a }
            val avg = intervals.average()
            if (avg > 0) setBpm((60000.0 / avg).toFloat())
        }
    }

    fun toggleLoop() {
        edit(syncEngine = false) { it.copy(loopEnabled = !it.loopEnabled) }
        engine.setLoop(song.loopEnabled)
    }

    fun toggleMetronome() {
        _state.update { it.copy(metronomeOn = !it.metronomeOn) }
        engine.setMetronome(_state.value.metronomeOn, song.metronomeVolume)
        saveSettings()
    }

    fun setMetronomeVolume(volume: Float) {
        edit(key = "metronome", syncEngine = false) { it.copy(metronomeVolume = volume.coerceIn(0f, 1.5f)) }
        engine.setMetronome(_state.value.metronomeOn, song.metronomeVolume)
    }

    fun locateColumn(column: Int) {
        var tick = 0L
        for (c in 0 until column.coerceAtMost(song.sequence.size)) tick += song.columnLength(c)
        engine.locate(tick)
    }

    fun setGroove(swing: Float? = null, humanizeTime: Float? = null, humanizeVelocity: Float? = null) {
        edit(key = "groove", syncEngine = false) {
            it.copy(
                swingFactor = (swing ?: it.swingFactor).coerceIn(0f, 1f),
                humanizeTime = (humanizeTime ?: it.humanizeTime).coerceIn(0f, 1f),
                humanizeVelocity = (humanizeVelocity ?: it.humanizeVelocity).coerceIn(0f, 1f),
            )
        }
        engine.setGroove(song.swingFactor, song.humanizeTime, song.humanizeVelocity)
    }

    // ============================================================================ patterns

    fun selectPattern(index: Int) {
        if (index !in song.patterns.indices) return
        _state.update { it.copy(selectedPattern = index) }
        // En lecture, Hydrogen change de pattern à la fin du pattern en cours.
        syncSelection(immediate = !_transport.value.playing)
    }

    fun setPatternModeKind(kind: PatternModeKind) {
        edit(syncEngine = false) { it.copy(patternModeKind = kind) }
        if (kind == PatternModeKind.STACKED && _state.value.stackedPatterns.isEmpty()) {
            _state.update { it.copy(stackedPatterns = setOf(it.selectedPattern)) }
        }
        syncSelection(immediate = !_transport.value.playing)
    }

    fun toggleStacked(index: Int) {
        _state.update {
            val set = it.stackedPatterns.toMutableSet()
            if (!set.add(index)) set.remove(index)
            it.copy(stackedPatterns = set)
        }
        syncSelection(immediate = false)
    }

    fun setResolution(resolution: GridResolution) {
        _state.update { it.copy(resolution = resolution) }
        saveSettings()
    }

    private fun editPattern(index: Int = _state.value.selectedPattern, key: String? = null, transform: (Pattern) -> Pattern) {
        edit(key) { s -> s.patterns.getOrNull(index)?.let { SongEdits.replacePattern(s, index, transform(it)) } ?: s }
    }

    /** Clic dans la grille : ajoute ou retire la note (vélocité par défaut 0.8 comme Hydrogen). */
    fun toggleNote(instrumentIndex: Int, position: Int, velocity: Float = 0.8f) {
        val inst = song.instruments.getOrNull(instrumentIndex) ?: return
        val pattern = _state.value.pattern ?: return
        val had = SongEdits.noteAt(pattern, position, inst.id) != null
        editPattern { SongEdits.toggleNote(it, position, inst.id, velocity) }
        if (!had && !_transport.value.playing) engine.trigger(instrumentIndex, velocity)
    }

    fun updateNote(old: Note, new: Note, key: String? = "note") {
        editPattern(key = key) { SongEdits.updateNote(it, old, new) }
    }

    fun deleteNote(note: Note) = editPattern { it.copy(notes = it.notes - note) }

    fun clearPattern() = editPattern { it.copy(notes = emptyList()) }

    fun clearInstrumentRow(instrumentIndex: Int) {
        val id = song.instruments.getOrNull(instrumentIndex)?.id ?: return
        editPattern { SongEdits.clearInstrument(it, id) }
    }

    fun fillInstrumentRow(instrumentIndex: Int, everyTicks: Int) {
        val id = song.instruments.getOrNull(instrumentIndex)?.id ?: return
        editPattern { SongEdits.fill(it, id, everyTicks) }
    }

    fun quantizePattern() = editPattern { SongEdits.quantize(it, _state.value.resolution.ticks) }

    fun setPatternSize(numerator: Int, denominator: Int) {
        val den = denominator.coerceIn(1, 32)
        val length = (numerator.coerceIn(1, 64) * TICKS_PER_BAR / den)
        editPattern { SongEdits.resize(it, length, den) }
        syncSelection(immediate = true)
    }

    fun renamePattern(index: Int, name: String) {
        val clean = name.trim().ifEmpty { return }
        if (song.patterns.withIndex().any { it.index != index && it.value.name == clean }) {
            message("Un pattern s'appelle déjà « $clean ».")
            return
        }
        editPattern(index) { it.copy(name = clean) }
    }

    fun setPatternInfo(index: Int, info: String, category: String) = editPattern(index) { it.copy(info = info, category = category) }

    fun addPattern() {
        var newIndex = 0
        val current = _state.value.pattern
        edit { s ->
            val (ns, i) = SongEdits.addPattern(s, "Pattern", current?.length ?: TICKS_PER_BAR, current?.denominator ?: 4)
            newIndex = i
            ns
        }
        selectPattern(newIndex)
    }

    fun duplicatePattern(index: Int = _state.value.selectedPattern) {
        var newIndex = index
        edit { s -> SongEdits.duplicatePattern(s, index).also { newIndex = it.second }.first }
        selectPattern(newIndex)
    }

    fun deletePattern(index: Int = _state.value.selectedPattern) {
        if (song.patterns.size <= 1) {
            message("Il faut garder au moins un pattern.")
            return
        }
        edit { SongEdits.deletePattern(it, index) }
        _state.update { st -> st.copy(stackedPatterns = st.stackedPatterns.filter { it != index }.map { if (it > index) it - 1 else it }.toSet()) }
        selectPattern(_state.value.selectedPattern.coerceAtMost(song.patterns.size - 1))
    }

    fun movePattern(from: Int, to: Int) {
        edit { SongEdits.movePattern(it, from, to) }
        if (_state.value.selectedPattern == from) _state.update { it.copy(selectedPattern = to) }
    }

    // ============================================================================ chanson

    fun toggleCell(column: Int, patternIndex: Int) = edit { SongEdits.toggleCell(it, column, patternIndex) }

    fun setCell(column: Int, patternIndex: Int, on: Boolean) = edit(key = "paint") { SongEdits.setCell(it, column, patternIndex, on) }

    fun insertColumn(at: Int) = edit { SongEdits.insertColumn(it, at) }

    fun deleteColumn(at: Int) = edit { SongEdits.deleteColumn(it, at) }

    fun duplicateColumn(at: Int) = edit { SongEdits.duplicateColumn(it, at) }

    fun setTempoMarker(column: Int, bpm: Float?) = edit { SongEdits.setTempoMarker(it, column, bpm) }

    fun setTimelineActive(active: Boolean) = edit { it.copy(isTimelineActivated = active) }

    fun setSongInfo(name: String, author: String, notes: String, license: String) =
        edit(syncEngine = false) { it.copy(name = name.ifBlank { "Sans titre" }, author = author, notes = notes, license = license) }

    // ============================================================================ mixeur

    fun selectInstrument(index: Int) {
        if (index in song.instruments.indices) _state.update { it.copy(selectedInstrument = index) }
    }

    private fun editMix(index: Int, key: String?, transform: (Instrument) -> Instrument) {
        edit(key = key?.let { "$it:$index" }, syncEngine = false) { SongEdits.updateInstrument(it, index, transform) }
        val inst = song.instruments.getOrNull(index) ?: return
        engine.setMix(index, inst.volume, inst.pan, inst.isMuted, inst.isSoloed)
    }

    fun setVolume(index: Int, volume: Float) = editMix(index, "volume") { it.copy(volume = volume.coerceIn(0f, 1.5f)) }

    fun setPan(index: Int, pan: Float) = editMix(index, "pan") { it.copy(pan = pan.coerceIn(-1f, 1f)) }

    fun toggleMute(index: Int) = editMix(index, null) { it.copy(isMuted = !it.isMuted) }

    fun toggleSolo(index: Int) = editMix(index, null) { it.copy(isSoloed = !it.isSoloed) }

    fun setCompressor(index: Int, settings: CompressorSettings) {
        edit(key = "comp:$index", syncEngine = false) { SongEdits.updateInstrument(it, index) { i -> i.copy(compressor = settings) } }
        engine.setCompressor(index, settings)
    }

    fun setReverb(index: Int, settings: ReverbSettings) {
        edit(key = "rev:$index", syncEngine = false) { SongEdits.updateInstrument(it, index) { i -> i.copy(reverb = settings) } }
        engine.setReverb(index, settings)
    }

    /** Réglages de son de l'instrument (ADSR, hauteur, filtre, groupe…). */
    fun updateInstrument(index: Int, key: String? = "instrument", transform: (Instrument) -> Instrument) {
        edit(key = key?.let { "$it:$index" }, syncEngine = false) { SongEdits.updateInstrument(it, index, transform) }
        song.instruments.getOrNull(index)?.let { engine.setInstrumentParams(index, it) }
    }

    fun renameInstrument(index: Int, name: String) {
        val clean = name.trim().ifEmpty { return }
        edit(syncEngine = false) { SongEdits.updateInstrument(it, index) { i -> i.copy(name = clean) } }
    }

    fun setMasterVolume(volume: Float) {
        edit(key = "master", syncEngine = false) { it.copy(volume = volume.coerceIn(0f, 1.5f)) }
        engine.setMaster(song.volume, song.masterLimiter)
    }

    fun setMasterLimiter(on: Boolean) {
        edit(syncEngine = false) { it.copy(masterLimiter = on) }
        engine.setMaster(song.volume, song.masterLimiter)
    }

    /** Écoute d'un instrument (pads, liste d'instruments). */
    fun preview(index: Int, velocity: Float = 0.8f) = engine.trigger(index, velocity)

    // ================================================================ jeu en direct, enregistrement

    fun toggleRecording() {
        val on = !_state.value.recording
        if (on) {
            // Une seule étape d'annulation pour toute la prise.
            val st = _state.value
            undoStack.addLast(Snapshot(st.song, st.selectedPattern, "record", clock()))
            redoStack.clear()
            _state.update { it.copy(recording = true, canUndo = true, canRedo = false) }
        } else {
            _state.update { it.copy(recording = false) }
        }
    }

    /** Frappe sur un pad de l'application. */
    fun padHit(index: Int, velocity: Float) {
        engine.trigger(index, velocity)
        recordHit(index, velocity)
    }

    private fun recordHit(index: Int, velocity: Float) {
        val st = _state.value
        if (!st.recording) return
        val t = _transport.value.takeIf { it.playing } ?: engine.transport()
        if (!t.playing) return
        val inst = st.song.instruments.getOrNull(index) ?: return
        val patternIndex = if (t.mode == PlaybackMode.SONG) {
            val column = st.song.sequence.getOrNull(t.column) ?: return
            if (st.selectedPattern in column) st.selectedPattern else column.firstOrNull() ?: return
        } else {
            st.selectedPattern
        }
        val pattern = st.song.patterns.getOrNull(patternIndex) ?: return
        val step = st.resolution.ticks.coerceAtLeast(1)
        val raw = t.tickInColumn
        var position = ((raw / step).roundToInt() * step) % pattern.length
        if (position < 0) position = 0
        val note = Note(position = position, instrumentId = inst.id, velocity = velocity.coerceIn(0.05f, 1f))
        val updated = SongEdits.putNote(pattern, note)
        val newSong = SongEdits.replacePattern(st.song, patternIndex, updated)
        _state.update { it.copy(song = newSong, modified = true) }
        // Note quantifiée en avant de la tête de lecture : on attend qu'elle soit
        // dépassée avant de recharger, sinon le séquenceur la rejouerait aussitôt.
        val ahead = position - (raw % pattern.length)
        pendingSongSync?.cancel()
        if (ahead in 0.0..(step.toDouble())) {
            val msPerTick = 60000.0 / (t.bpm.coerceAtLeast(1f) * 48.0)
            pendingSongSync = scope.launch {
                delay((ahead * msPerTick).toLong() + 30)
                engine.loadSong(song)
            }
        } else {
            engine.loadSong(newSong)
        }
        scheduleAutosave()
    }

    /** Message MIDI reçu (fil MIDI) : son immédiat dans le moteur, puis traitement dans l'interface. */
    fun onMidiMessage(status: Int, data1: Int, data2: Int, timestampNs: Long) {
        engine.midiMessage(status, data1, data2, timestampNs)
        val type = status and 0xF0
        if (type == 0x90 && data2 > 0) {
            val channel = status and 0x0F
            val cfg = _state.value.midiSettings
            if (cfg.channel >= 0 && cfg.channel != channel) return
            scope.launch { onMidiNote(data1, data2) }
        } else if (status == 0xFA || status == 0xFC || status == 0xFB) {
            scope.launch { _transport.value = engine.transport() }
        }
    }

    private fun onMidiNote(note: Int, velocity: Int) {
        val st = _state.value
        _state.update { it.copy(lastMidiNote = note) }
        if (st.midiLearn) {
            val index = st.selectedInstrument
            updateInstrument(index, key = null) { it.copy(midiOutNote = note) }
            _state.update { it.copy(midiLearn = false) }
            message("Note MIDI $note associée à « ${song.instruments.getOrNull(index)?.name} ».")
            return
        }
        val index = instrumentForNote(note)
        if (index >= 0) recordHit(index, velocity / 127f)
    }

    /** Même règle que le moteur : note de l'instrument, sinon note - 36. */
    fun instrumentForNote(note: Int): Int {
        val list = song.instruments
        val byNote = list.indexOfFirst { it.midiOutNote == note }
        if (byNote >= 0) return byNote
        val idx = note - 36
        return if (idx in list.indices) idx else -1
    }

    fun setMidiLearn(on: Boolean) = _state.update { it.copy(midiLearn = on) }

    // ===================================================================================== MIDI

    fun refreshMidiInputs() {
        val inputs = runCatching { platform.midiInputs() }.getOrDefault(emptyList())
        _state.update { it.copy(midiInputs = inputs) }
    }

    fun connectMidi(id: String) {
        platform.closeMidiInputs()
        val ok = platform.openMidiInput(id) { s, d1, d2, ts -> onMidiMessage(s, d1, d2, ts) }
        val name = _state.value.midiInputs.firstOrNull { it.id == id }?.name ?: id
        _state.update { it.copy(midiConnected = if (ok) name else null) }
        if (ok) {
            message("Entrée MIDI connectée : $name")
            saveSettings(extra = mapOf("midi.device" to id))
        } else {
            message("Impossible d'ouvrir l'entrée MIDI « $name ».")
        }
    }

    fun disconnectMidi() {
        platform.closeMidiInputs()
        _state.update { it.copy(midiConnected = null) }
        saveSettings(extra = mapOf("midi.device" to ""))
    }

    fun setMidiSettings(settings: MidiSettings) {
        _state.update { it.copy(midiSettings = settings) }
        engine.setMidiSettings(settings)
        saveSettings()
    }

    // ================================================================================== kits

    fun refreshKits() {
        scope.launch {
            val list = withContext(io) { kits.list() }
            _state.update { it.copy(kits = list) }
        }
    }

    /** Remplace le kit de la chanson (les notes sont conservées, comme dans Hydrogen). */
    fun loadKit(kit: KitInfo) {
        scope.launch {
            val drumkit = withContext(io) { runCatching { kits.load(kit.directory) } }.getOrElse {
                message("Kit illisible : ${it.message}")
                return@launch
            }
            edit(syncEngine = false) { SongEdits.replaceKit(it, drumkit) }
            reloadInstruments()
            syncSong()
            message("Kit « ${drumkit.name} » chargé (${drumkit.instruments.size} instruments).")
        }
    }

    fun importKit(source: ImportSource) {
        scope.launch {
            _state.update { it.copy(busy = "Import du kit « ${source.displayName} »…") }
            val result = withContext(io) { runCatching { kits.install(source) } }
            _state.update { it.copy(busy = null) }
            result.onSuccess { info ->
                val list = withContext(io) { kits.list() }
                _state.update { it.copy(kits = list) }
                message("Kit « ${info.name} » installé (${info.instrumentCount} instruments).")
            }.onFailure { message("Import impossible : ${it.message}") }
        }
    }

    fun deleteKit(kit: KitInfo) {
        scope.launch {
            val ok = withContext(io) { kits.delete(kit) }
            refreshKits()
            message(if (ok) "Kit « ${kit.name} » supprimé." else "Ce kit ne peut pas être supprimé.")
        }
    }

    fun exportKit(kit: KitInfo) {
        platform.saveDocument(DocumentKind.KIT, "${safeFileName(kit.name)}.h2drumkit", produce = { path ->
            withContext(io) { runCatching { kits.exportH2Drumkit(kit, path) }.isSuccess }
        }) { dest -> if (dest != null) message("Kit exporté : $dest") }
    }

    // ============================================================================ fichiers

    fun newSong() {
        scope.launch {
            val kitName = song.instruments.firstOrNull()?.drumkitName ?: DEFAULT_KIT
            val info = kits.findByName(kitName) ?: _state.value.kits.firstOrNull()
            val kit = info?.let { k -> withContext(io) { runCatching { kits.load(k.directory) }.getOrNull() } }
            setSong(SongEdits.newSong(kit), path = null, modified = false)
        }
    }

    fun openSong(source: ImportSource) {
        scope.launch {
            val parsed = withContext(io) { runCatching { H2SongFormat.parse(source.readBytes().decodeToString()) } }
            parsed.onSuccess { s ->
                val local = withContext(io) {
                    // Copie locale dans les chansons de l'application.
                    val path = storage.join(storage.songsDir, safeFileName(source.displayName.ifBlank { s.name }).let {
                        if (it.endsWith(".h2song")) it else "$it.h2song"
                    })
                    runCatching { storage.writeText(path, H2SongFormat.write(s)) }
                    path
                }
                setSong(s, local, modified = false)
                message("Chanson « ${s.name} » ouverte (${s.patterns.size} patterns).")
            }.onFailure { message("Chanson illisible : ${it.message}") }
        }
    }

    fun openSongFile(path: String) {
        scope.launch {
            val parsed = withContext(io) { runCatching { H2SongFormat.parse(storage.readText(path)) } }
            parsed.onSuccess { setSong(it, path, modified = false) }
                .onFailure { message("Chanson illisible : ${it.message}") }
        }
    }

    fun listSongs(): List<String> = storage.list(storage.songsDir, setOf("h2song"))

    private fun songXml(s: Song): String = H2SongFormat.write(s) { inst, layer -> layerFileName(inst, layer) }

    /** Écrit les échantillons des kits par leur nom relatif, comme Hydrogen. */
    private fun layerFileName(inst: Instrument, layer: org.hydrogenoid.core.model.Layer): String {
        val f = layer.filename.replace('\\', '/')
        val dir = inst.drumkitPath.replace('\\', '/').trimEnd('/')
        return if (dir.isNotEmpty() && f.startsWith("$dir/")) f.removePrefix("$dir/") else layer.filename
    }

    /** Enregistre dans le fichier courant (ou dans les chansons de l'application). */
    fun saveSong() {
        val st = _state.value
        val path = st.songPath ?: storage.join(storage.songsDir, safeFileName(st.song.name) + ".h2song")
        scope.launch {
            val ok = withContext(io) { runCatching { storage.writeText(path, songXml(st.song)) } }
            ok.onSuccess {
                _state.update { it.copy(songPath = path, modified = false) }
                message("Chanson enregistrée : ${storage.fileName(path)}")
                saveSettings()
            }.onFailure { message("Échec de l'enregistrement : ${it.message}") }
        }
    }

    /** Exporte le .h2song vers un emplacement choisi (pour Hydrogen sur PC, partage…). */
    fun exportSong() {
        val s = song
        platform.saveDocument(DocumentKind.SONG, safeFileName(s.name) + ".h2song", produce = { path ->
            withContext(io) { runCatching { storage.writeText(path, songXml(s)) }.isSuccess }
        }) { dest -> if (dest != null) message("Chanson exportée : $dest") }
    }

    fun importMidi(source: ImportSource) {
        scope.launch {
            val result = withContext(io) { runCatching { MidiSongConverter.import(source.readBytes(), song, "MIDI") } }
            result.onSuccess { r ->
                edit { r.song.copy(name = if (song.patterns.all { it.notes.isEmpty() }) source.displayName.substringBeforeLast('.') else song.name) }
                _state.update { it.copy(selectedPattern = 0) }
                syncPlayback()
                val extra = if (r.unmappedNotes.isNotEmpty()) " — ${r.skippedNotes} note(s) sans instrument (notes MIDI ${r.unmappedNotes.sorted().joinToString()})" else ""
                message("MIDI importé : ${r.importedNotes} notes, ${r.song.patterns.size} patterns, ${r.song.sequence.size} mesures$extra")
            }.onFailure { message("Fichier MIDI illisible : ${it.message}") }
        }
    }

    fun exportMidi(multiTrack: Boolean = true) {
        val s = song
        val mode = s.mode
        val selection = playingSelection()
        val loops = _state.value.exportSettings.loops
        platform.saveDocument(DocumentKind.MIDI, safeFileName(s.name) + ".mid", produce = { path ->
            withContext(io) {
                runCatching { storage.writeBytes(path, MidiSongConverter.export(s, multiTrack, mode, selection, loops)) }.isSuccess
            }
        }) { dest -> if (dest != null) message("MIDI exporté : $dest") }
    }

    fun importPattern(source: ImportSource) {
        scope.launch {
            val result = withContext(io) { runCatching { H2PatternFormat.parse(source.readBytes().decodeToString()) } }
            result.onSuccess { file ->
                var newIndex = 0
                edit { s ->
                    val name = SongEdits.uniquePatternName(s, file.pattern.name)
                    val validIds = s.instruments.map { it.id }.toSet()
                    val p = file.pattern.copy(name = name, notes = file.pattern.notes.filter { it.instrumentId in validIds })
                    newIndex = s.patterns.size
                    s.copy(patterns = s.patterns + p)
                }
                selectPattern(newIndex)
                message("Pattern « ${file.pattern.name} » importé.")
            }.onFailure { message("Pattern illisible : ${it.message}") }
        }
    }

    fun exportPattern() {
        val p = _state.value.pattern ?: return
        val s = song
        val file = PatternFile(s.instruments.firstOrNull()?.drumkitName ?: "", s.author, s.license, p)
        platform.saveDocument(DocumentKind.PATTERN, safeFileName(p.name) + ".h2pattern", produce = { path ->
            withContext(io) { runCatching { storage.writeText(path, H2PatternFormat.write(file)) }.isSuccess }
        }) { dest -> if (dest != null) message("Pattern exporté : $dest") }
    }

    fun setExportSettings(settings: ExportSettings) {
        _state.update { it.copy(exportSettings = settings) }
        saveSettings()
    }

    /**
     * Rendu audio de la chanson (mode chanson) ou du pattern (mode pattern) en WAV
     * stéréo, prêt à copier sur l'enregistreur multipiste. [stems] : une piste par
     * instrument en plus (dans un dossier à côté du fichier, ou dossier temporaire).
     */
    fun exportAudio(settings: ExportSettings = _state.value.exportSettings, stems: Boolean = false) {
        val s = song
        val mode = s.mode
        if (mode == PlaybackMode.SONG && s.sequence.isEmpty()) {
            message("La séquence est vide : rien à exporter en mode chanson.")
            return
        }
        val base = safeFileName(s.name)
        platform.saveDocument(DocumentKind.WAV, "$base.wav", produce = { path ->
            val stemsDir = if (stems) {
                storage.join(path.substringBeforeLast('/', storage.exportsDir), "${base}_pistes").also { storage.mkdirs(it) }
            } else ""
            _state.update { it.copy(busy = "Export audio…", progress = 0f) }
            val progressJob = scope.launch {
                while (isActive) {
                    _state.update { it.copy(progress = engine.renderProgress()) }
                    delay(100)
                }
            }
            val rc = withContext(io) {
                engine.render(
                    RenderRequest(
                        path = path, sampleRate = settings.sampleRate, format = settings.format, mode = mode,
                        loops = settings.loops, tailSeconds = settings.tailSeconds,
                        includeMetronome = settings.includeMetronome, stemsDirectory = stemsDir,
                    ),
                )
            }
            progressJob.cancel()
            _state.update { it.copy(busy = null, progress = null) }
            if (rc != 0 && rc != -2) message("Échec de l'export audio (code $rc).")
            if (stems && rc == 0) message("Pistes séparées écrites dans : $stemsDir")
            rc == 0
        }) { dest -> if (dest != null) message("Export audio terminé : $dest") }
    }

    fun cancelExport() = engine.cancelRender()

    // ======================================================== sélecteurs de fichiers

    fun promptOpenSong() = platform.openDocument(DocumentKind.SONG) { it?.let(::openSong) }

    fun promptImportMidi() = platform.openDocument(DocumentKind.MIDI) { it?.let(::importMidi) }

    fun promptImportPattern() = platform.openDocument(DocumentKind.PATTERN) { it?.let(::importPattern) }

    fun promptImportKit() = platform.openDocument(DocumentKind.KIT) { it?.let(::importKit) }

    fun promptImportKitFolder() = platform.openKitFolder { it?.let(::importKit) }

    fun deleteSongFile(path: String) {
        scope.launch {
            withContext(io) { storage.delete(path) }
            if (_state.value.songPath == path) _state.update { it.copy(songPath = null, modified = true) }
        }
    }

    // ============================================================== réglages et session

    private fun applySettings(s: Map<String, String>) {
        val midi = MidiSettings(
            channel = s["midi.channel"]?.toIntOrNull() ?: -1,
            clockSync = s["midi.clockSync"] == "true",
            transportFollow = s["midi.transportFollow"] == "true",
            syncOffsetMs = s["midi.offsetMs"]?.toFloatOrNull() ?: 0f,
        )
        val export = ExportSettings(
            sampleRate = s["export.sampleRate"]?.toIntOrNull() ?: 48000,
            format = runCatching { ExportFormat.valueOf(s["export.format"] ?: "") }.getOrDefault(ExportFormat.PCM24),
            tailSeconds = s["export.tail"]?.toFloatOrNull() ?: 3f,
            loops = s["export.loops"]?.toIntOrNull() ?: 1,
            includeMetronome = s["export.metronome"] == "true",
        )
        val resolution = runCatching { GridResolution.valueOf(s["ui.resolution"] ?: "") }.getOrDefault(GridResolution.SIXTEENTH)
        _state.update {
            it.copy(midiSettings = midi, exportSettings = export, resolution = resolution, metronomeOn = s["metronome.on"] == "true")
        }
        engine.setMidiSettings(midi)
    }

    private fun saveSettings(extra: Map<String, String> = emptyMap()) {
        val st = _state.value
        val values = runCatching { storage.loadSettings() }.getOrDefault(emptyMap()).toMutableMap()
        values["midi.channel"] = st.midiSettings.channel.toString()
        values["midi.clockSync"] = st.midiSettings.clockSync.toString()
        values["midi.transportFollow"] = st.midiSettings.transportFollow.toString()
        values["midi.offsetMs"] = st.midiSettings.syncOffsetMs.toString()
        values["export.sampleRate"] = st.exportSettings.sampleRate.toString()
        values["export.format"] = st.exportSettings.format.name
        values["export.tail"] = st.exportSettings.tailSeconds.toString()
        values["export.loops"] = st.exportSettings.loops.toString()
        values["export.metronome"] = st.exportSettings.includeMetronome.toString()
        values["ui.resolution"] = st.resolution.name
        values["metronome.on"] = st.metronomeOn.toString()
        values["session.songPath"] = st.songPath ?: ""
        values.putAll(extra)
        scope.launch(io) { runCatching { storage.saveSettings(values) } }
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = scope.launch {
            delay(2500)
            autosaveNow()
        }
    }

    /** Écrit tout de suite la sauvegarde automatique (mise en arrière-plan sur Android). */
    fun flushAutosave() {
        autosaveJob?.cancel()
        scope.launch(io) { autosaveNow() }
    }

    private fun autosaveNow() {
        val st = _state.value
        val xml = runCatching { songXml(st.song) }.getOrNull() ?: return
        runCatching { storage.writeText(autosavePath, xml) }
        saveSettings(extra = mapOf("session.modified" to st.modified.toString()))
    }

    /** Session précédente : sauvegarde automatique si elle avait des changements, sinon le fichier. */
    private fun restoreSession(settings: Map<String, String>): Triple<Song, String?, Boolean>? {
        val path = settings["session.songPath"]?.takeIf { it.isNotBlank() }
        val modified = settings["session.modified"] == "true"
        if (storage.exists(autosavePath) && (modified || path == null)) {
            runCatching { H2SongFormat.parse(storage.readText(autosavePath)) }.getOrNull()?.let {
                return Triple(it, path, modified)
            }
        }
        if (path != null && storage.exists(path)) {
            runCatching { H2SongFormat.parse(storage.readText(path)) }.getOrNull()?.let { return Triple(it, path, false) }
        }
        return null
    }

    companion object {
        const val DEFAULT_KIT = "GMRockKit"
        private const val MAX_UNDO = 200

        fun safeFileName(name: String): String =
            name.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").ifEmpty { "sans_titre" }
    }
}
