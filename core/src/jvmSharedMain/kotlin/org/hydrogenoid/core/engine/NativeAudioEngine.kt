package org.hydrogenoid.core.engine

import org.hydrogenoid.core.log.Log
import org.hydrogenoid.core.model.CompressorSettings
import org.hydrogenoid.core.model.Instrument
import org.hydrogenoid.core.model.MAX_INSTRUMENTS
import org.hydrogenoid.core.model.PlaybackMode
import org.hydrogenoid.core.model.ReverbSettings
import org.hydrogenoid.core.model.Song
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantReadWriteLock

/**
 * Moteur natif (C++) partagé par Android (Oboe) et le PC (miniaudio).
 * La bibliothèque doit avoir été chargée via [NativeLibrary].
 *
 * L'appli peut se fermer pendant qu'un autre fil se sert du moteur (export, chargement d'un kit,
 * message MIDI) : chaque appel natif passe par [native], et [release] attend le dernier avant de
 * détruire le moteur. Un appel venu ensuite n'a plus d'effet, au lieu de faire planter l'appli.
 */
class NativeAudioEngine(requestedSampleRate: Int, bufferFrames: Int = 0) : AudioEngine {

    private var handle: Long = NativeBridge.nCreate(requestedSampleRate, bufferFrames)
    private val lifetime = ReentrantReadWriteLock()
    /** Fermeture demandée : un chargement ou un export s'arrête dès que possible. */
    @Volatile private var closing = false
    private val transportBuffer = DoubleArray(9)
    @Volatile private var running = false

    override val sampleRate: Int = NativeBridge.nSampleRate(handle)
    override val isRunning: Boolean get() = running

    /** [block] avec le moteur natif, qui ne peut pas être détruit entre-temps ; [released] s'il l'est déjà. */
    private inline fun <T> native(released: T, block: (Long) -> T): T {
        lifetime.readLock().lock()
        try {
            return if (handle == 0L) released else block(handle)
        } finally {
            lifetime.readLock().unlock()
        }
    }

    private inline fun native(block: (Long) -> Unit) = native(Unit, block)

    override fun start(): Boolean = native(false) { h -> NativeBridge.nStartAudio(h).also { running = it } }

    override fun stop() = native { h ->
        NativeBridge.nStopAudio(h)
        running = false
    }

    override fun release() {
        closing = true
        val lock = lifetime.writeLock()
        // Annulation redemandée à chaque tour : un export qui commence tout juste efface la précédente.
        while (!lock.tryLock()) {
            cancelRender()
            LockSupport.parkNanos(2_000_000)
        }
        try {
            if (handle != 0L) NativeBridge.nDestroy(handle)
            handle = 0L
            running = false
        } finally {
            lock.unlock()
        }
    }

    override fun description(): String = native("") { NativeBridge.nAudioDescription(it) }

    override fun cpuLoad(): Float = native(0f) { NativeBridge.nCpuLoad(it) }

    override fun loadInstruments(instruments: List<Instrument>, resolve: (Instrument, Int, Int) -> String?): LoadReport =
        native(LoadReport(emptyList(), 0)) { h -> loadKit(h, instruments, resolve) }

    private fun loadKit(h: Long, instruments: List<Instrument>, resolve: (Instrument, Int, Int) -> String?): LoadReport {
        val builder = NativeBridge.nKitBegin(h)
        val missing = mutableListOf<String>()
        var loaded = 0
        try {
            for ((index, inst) in instruments.take(MAX_INSTRUMENTS).withIndex()) {
                val c = inst.compressor
                val r = inst.reverb
                val ints = intArrayOf(
                    if (inst.isMuted) 1 else 0, if (inst.isSoloed) 1 else 0,
                    if (c.enabled) 1 else 0, if (r.enabled) 1 else 0,
                ) + paramInts(inst)
                val floats = floatArrayOf(inst.volume, inst.pan) + paramFloats(inst) + compressorValues(c) + reverbValues(r)
                val engineIndex = NativeBridge.nKitAddInstrument(builder, inst.id, inst.name, ints, floats)
                if (engineIndex != index) break
                for ((ci, component) in inst.components.withIndex()) {
                    for ((li, layer) in component.layers.withIndex()) {
                        if (closing) break
                        val path = resolve(inst, ci, li)
                        if (path == null) {
                            missing += "${inst.name} : ${layer.filename}"
                            continue
                        }
                        val rc = NativeBridge.nKitAddLayer(
                            builder, index, ci, component.gain, layer.minVelocity, layer.maxVelocity,
                            layer.gain, layer.pitch, path,
                        )
                        if (rc == 0) loaded++ else missing += "${inst.name} : ${layer.filename}"
                        // Réglages de l'éditeur d'échantillons d'Hydrogen (chansons), appliqués au chargement.
                        val edit = layer.sampleEdit
                        if (rc == 0 && edit != null && edit.isModified) {
                            val mode = when (edit.mode) { "reverse" -> 1; "pingpong" -> 2; else -> 0 }
                            NativeBridge.nKitLayerEdits(
                                builder, index, ci,
                                intArrayOf(mode, edit.startFrame, edit.loopFrame, edit.endFrame, edit.loops),
                                edit.volumeEnvelope.flatMap { listOf(it.first, it.second) }.toIntArray(),
                                edit.panEnvelope.flatMap { listOf(it.first, it.second) }.toIntArray(),
                            )
                            if (edit.useRubber != 0) {
                                Log.w("kit", "« ${inst.name} » : étirement Rubber Band d'Hydrogen non pris en charge (échantillon joué sans)")
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            NativeBridge.nKitDiscard(builder)
            throw t
        }
        // Appli en cours de fermeture : kit incomplet, plus personne pour l'entendre.
        if (closing) NativeBridge.nKitDiscard(builder) else NativeBridge.nKitCommit(h, builder)
        return LoadReport(missing, loaded)
    }

    override fun loadSong(song: Song) = native { h -> loadSong(h, song) }

    private fun loadSong(h: Long, song: Song) {
        val builder = NativeBridge.nSongBegin()
        NativeBridge.nSongSetGlobals(
            builder, song.bpm, song.swingFactor, song.humanizeTime, song.humanizeVelocity, song.isTimelineActivated,
        )
        if (song.velocityAutomation.isNotEmpty()) {
            val points = song.velocityAutomation
            NativeBridge.nSongSetVelocityAutomation(
                builder, FloatArray(points.size) { points[it].first }, FloatArray(points.size) { points[it].second },
            )
        }
        val idToIndex = HashMap<Int, Int>()
        song.instruments.forEachIndexed { i, inst -> if (!idToIndex.containsKey(inst.id)) idToIndex[inst.id] = i }
        for (p in song.patterns) {
            val notes = p.notes.filter { idToIndex.containsKey(it.instrumentId) && it.position in 0 until p.length }
            val n = notes.size
            NativeBridge.nSongAddPattern(
                builder, p.length, p.denominator,
                IntArray(n) { notes[it].position },
                IntArray(n) { idToIndex.getValue(notes[it].instrumentId) },
                FloatArray(n) { notes[it].velocity },
                FloatArray(n) { notes[it].pan },
                FloatArray(n) { notes[it].leadLag },
                FloatArray(n) { notes[it].totalPitch },
                FloatArray(n) { notes[it].probability },
                IntArray(n) { notes[it].length },
                BooleanArray(n) { notes[it].noteOff },
            )
        }
        val nameToIndex = song.patterns.withIndex().associate { it.value.name to it.index }
        for ((column, patterns) in song.sequence.withIndex()) {
            // Patterns virtuels d'Hydrogen : un pattern peut en déclencher d'autres.
            val expanded = LinkedHashSet<Int>()
            fun add(index: Int, depth: Int) {
                if (depth > 8 || !expanded.add(index)) return
                val name = song.patterns.getOrNull(index)?.name ?: return
                song.virtualPatterns[name]?.forEach { v -> nameToIndex[v]?.let { add(it, depth + 1) } }
            }
            patterns.forEach { add(it, 0) }
            val marker = if (song.isTimelineActivated) song.tempoMarkers.lastOrNull { it.column == column }?.bpm ?: 0f else 0f
            NativeBridge.nSongAddColumn(builder, expanded.toIntArray(), marker)
        }
        NativeBridge.nSongCommit(h, builder)
    }

    override fun play(countInBars: Int) = native { NativeBridge.nPlay(it, countInBars) }
    override fun stopTransport(rewind: Boolean) = native { NativeBridge.nStop(it, rewind) }
    override fun locate(tick: Long) = native { NativeBridge.nLocate(it, tick) }
    override fun setMode(mode: PlaybackMode) = native { NativeBridge.nSetMode(it, if (mode == PlaybackMode.SONG) 1 else 0) }
    override fun setBpm(bpm: Float) = native { NativeBridge.nSetBpm(it, bpm) }
    override fun setLoop(loop: Boolean) = native { NativeBridge.nSetLoop(it, loop) }
    override fun setPatternSelection(patterns: List<Int>, immediate: Boolean) =
        native { NativeBridge.nSetPatternSelection(it, patterns.toIntArray(), immediate) }
    override fun setMetronome(enabled: Boolean, volume: Float) = native { NativeBridge.nSetMetronome(it, enabled, volume) }
    override fun setGroove(swing: Float, humanizeTime: Float, humanizeVelocity: Float) =
        native { NativeBridge.nSetGroove(it, swing, humanizeTime, humanizeVelocity) }

    override fun transport(): TransportState = native(TransportState()) { h ->
        NativeBridge.nTransport(h, transportBuffer)
        val b = transportBuffer
        TransportState(
            playing = b[0] != 0.0,
            mode = if (b[1].toInt() == 1) PlaybackMode.SONG else PlaybackMode.PATTERN,
            tick = b[2],
            column = b[3].toInt(),
            tickInColumn = b[4],
            bpm = b[5].toFloat(),
            cycleLength = b[6].toInt(),
            clockLocked = b[7] != 0.0,
            countInBeats = b[8].toInt(),
        )
    }

    override fun setMix(index: Int, volume: Float, pan: Float, muted: Boolean, soloed: Boolean) =
        native { NativeBridge.nSetMix(it, index, volume, pan, muted, soloed) }

    override fun setCompressor(index: Int, settings: CompressorSettings) =
        native { NativeBridge.nSetCompressor(it, index, settings.enabled, compressorValues(settings)) }

    override fun setReverb(index: Int, settings: ReverbSettings) =
        native { NativeBridge.nSetReverb(it, index, settings.enabled, reverbValues(settings)) }

    override fun setInstrumentParams(index: Int, instrument: Instrument) =
        native { NativeBridge.nSetInstrumentParams(it, index, paramInts(instrument), paramFloats(instrument)) }

    override fun setMaster(volume: Float, limiter: Boolean, mono: Boolean) =
        native { NativeBridge.nSetMaster(it, volume, limiter, mono) }

    override fun meters(count: Int): MeterFrame {
        val n = count.coerceIn(0, MAX_INSTRUMENTS)
        val out = FloatArray(n * 3 + 2)
        native { NativeBridge.nMeters(it, out, n) }
        return MeterFrame(
            FloatArray(n) { out[it * 3] },
            FloatArray(n) { out[it * 3 + 1] },
            FloatArray(n) { out[it * 3 + 2] },
            out[n * 3],
            out[n * 3 + 1],
        )
    }

    override fun trigger(index: Int, velocity: Float) = native { NativeBridge.nTrigger(it, index, velocity) }

    override fun midiMessage(status: Int, data1: Int, data2: Int, timestampNs: Long) =
        native { NativeBridge.nMidi(it, status, data1, data2, timestampNs) }

    override fun setMidiSettings(settings: MidiSettings) =
        native { NativeBridge.nSetMidiConfig(it, settings.channel, settings.clockSync, settings.transportFollow, settings.syncOffsetMs) }

    override fun render(request: RenderRequest): Int = native(AudioEngine.RENDER_CANCELLED) { h ->
        if (closing) return AudioEngine.RENDER_CANCELLED
        NativeBridge.nRender(
            h, request.path, request.sampleRate, request.format.bits,
            if (request.mode == PlaybackMode.SONG) 1 else 0, request.loops, request.tailSeconds,
            request.includeMetronome, request.stemsDirectory,
        )
    }

    override fun renderProgress(): Float = native(0f) { NativeBridge.nRenderProgress(it) }

    override fun cancelRender() = native { NativeBridge.nCancelRender(it) }

    override fun pollLogs(): List<EngineLogLine> {
        val out = ArrayList<EngineLogLine>()
        while (out.size < 200) {
            val line = NativeBridge.nPollLog() ?: break
            val parts = line.split('\t', limit = 3)
            if (parts.size == 3) out += EngineLogLine(parts[0].toIntOrNull() ?: 1, parts[1], parts[2])
        }
        return out
    }

    private val audioInfoBuffer = DoubleArray(5)

    override fun audioInfo(): AudioInfo? = native<AudioInfo?>(null) { h ->
        NativeBridge.nAudioInfo(h, audioInfoBuffer)
        val b = audioInfoBuffer
        if (b[0] <= 0.0) null else AudioInfo(b[0].toInt(), b[1].toInt(), b[2].toInt(), b[3].toInt(), b[4])
    }

    override fun setInterpolation(mode: Interpolation) = native { NativeBridge.nSetInterpolation(it, mode.ordinal) }

    override fun sampleOverview(path: String, buckets: Int, edit: org.hydrogenoid.core.model.SampleEdit?): SampleOverview? {
        val loops = if (edit == null) IntArray(0) else intArrayOf(
            when (edit.mode) { "reverse" -> 1; "pingpong" -> 2; else -> 0 }, edit.startFrame, edit.loopFrame, edit.endFrame, edit.loops,
        )
        val raw = NativeBridge.nSampleOverview(
            path, buckets, loops,
            edit?.volumeEnvelope.orEmpty().flatMap { listOf(it.first, it.second) }.toIntArray(),
            edit?.panEnvelope.orEmpty().flatMap { listOf(it.first, it.second) }.toIntArray(),
        ) ?: return null
        val n = (raw.size - 2) / 2
        return SampleOverview(raw[0].toInt(), raw[1].toInt(), FloatArray(n) { raw[2 + 2 * it] }, FloatArray(n) { raw[3 + 2 * it] })
    }

    override fun setBufferFrames(frames: Int): Boolean = native(false) { NativeBridge.nSetBufferFrames(it, frames) }

    override fun outputDevices(): List<String> = native(emptyList()) { NativeBridge.nOutputDevices(it).toList() }

    override fun setOutputDevice(name: String): Boolean = native(false) { NativeBridge.nSetOutputDevice(it, name) }

    private val statsBuffer = LongArray(8)

    override fun stats(): EngineStats? = native<EngineStats?>(null) { h ->
        NativeBridge.nStats(h, statsBuffer)
        val b = statsBuffer
        EngineStats(b[0], b[1], b[2], b[3], b[4], b[5] / 1000f, b[6].toInt(), b[7])
    }

    /** Libère les objets rendus par le fil audio (à appeler régulièrement). */
    fun collect() = native { NativeBridge.nCollect(it) }

    private fun paramInts(i: Instrument) = intArrayOf(
        if (i.applyVelocity) 1 else 0,
        if (i.filterActive) 1 else 0,
        i.muteGroup,
        if (i.isStopNote) 1 else 0,
        i.sampleSelection.ordinal,
        i.midiOutNote,
    )

    private fun paramFloats(i: Instrument) = floatArrayOf(
        i.gain, i.pitchOffset, i.randomPitchFactor, i.filterCutoff, i.filterResonance,
        i.attack.toFloat(), i.decay.toFloat(), i.sustain, i.release.toFloat(),
    )

    private fun compressorValues(c: CompressorSettings) =
        floatArrayOf(c.thresholdDb, c.ratio, c.attackMs, c.releaseMs, c.kneeDb, c.makeupDb)

    private fun reverbValues(r: ReverbSettings) =
        floatArrayOf(r.roomSize, r.damping, r.wet, r.dry, r.width, r.preDelayMs)
}
