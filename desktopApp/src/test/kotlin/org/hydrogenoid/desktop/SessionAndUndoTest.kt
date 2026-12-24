package org.hydrogenoid.desktop

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.asCoroutineDispatcher
import org.hydrogenoid.core.app.ExportSettings
import org.hydrogenoid.core.app.MidiDeviceInfo
import org.hydrogenoid.core.app.OnlineKit
import org.hydrogenoid.core.app.RecorderNames
import org.hydrogenoid.core.engine.RenderRequest
import org.hydrogenoid.core.engine.TransportState
import org.hydrogenoid.core.format.H2SongFormat
import org.hydrogenoid.core.io.HttpOnlineKitService
import org.hydrogenoid.core.io.LocalFileSource
import org.hydrogenoid.core.model.CompressorSettings
import org.hydrogenoid.core.model.Note
import org.hydrogenoid.core.model.Pattern
import org.hydrogenoid.core.model.PatternModeKind
import org.hydrogenoid.core.model.PlaybackMode
import org.hydrogenoid.core.model.ReverbSettings
import org.hydrogenoid.core.model.SampleEdit
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Annuler, déplacer un pattern, reprendre la session après un arrêt brutal, fermer pendant un
 * travail en cours : ce que l'écran montre, ce que le moteur joue et ce qui est sur le disque
 * doivent rester d'accord.
 */
internal class SessionAndUndoTest : ControllerFixture() {
    // ------------------------------------------------------------------ annuler, patterns

    @Test
    fun undoRestoresTheSoundNotOnlyTheScreen() {
        val c = newController()
        onMain { c.toggleNote(0, 0) }
        val before = sound()
        onMain {
            c.updateInstrument(0, key = null) { it.copy(pitchOffset = 7f) }
            c.setCompressor(0, CompressorSettings(enabled = true, thresholdDb = -40f, ratio = 10f))
            c.setReverb(0, ReverbSettings(enabled = true))
        }
        val changed = sound()
        assertFalse(same(before, changed))
        onMain { repeat(3) { c.undo() } }
        assertTrue(same(before, sound()), "annuler : le moteur joue encore les réglages annulés")
        onMain { repeat(3) { c.redo() } }
        assertTrue(same(changed, sound()), "rétablir : le moteur joue encore les anciens réglages")
    }

    @Test
    fun monoOutputIsPlayedAndUndone() {
        val c = newController()
        onMain {
            c.toggleNote(0, 0)
            c.setPan(0, -1f)
        }
        /** Même son des deux côtés d'un WAV 16 bits : son tramage diffère de deux unités au plus. */
        fun mono(wav: ByteArray): Boolean {
            val samples = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return (0 until samples.limit() - 1 step 2).all { abs(samples[it] - samples[it + 1]) <= 2 }
        }
        val stereo = sound()
        assertFalse(mono(stereo))
        onMain { c.setMasterMono(true) }
        assertTrue(mono(sound()), "même son des deux côtés")
        onMain { c.setMasterVolume(c.song.volume * 0.5f) }
        assertTrue(mono(sound()), "le volume général garde la sortie en mono")
        onMain { repeat(2) { c.undo() } }
        assertTrue(same(stereo, sound()), "annuler : le moteur est resté en mono")
    }

    @Test
    fun theSelectedPatternStaysSelectedWhenOthersMove() {
        val c = newController()
        onMain {
            c.renamePattern(0, "A")
            c.addPattern()
            c.renamePattern(1, "B")
            c.addPattern()
            c.renamePattern(2, "C")
            c.selectPattern(1)
        }
        fun check(what: String) {
            assertEquals("B", c.state.value.pattern!!.name, "$what : à l'écran")
            assertEquals(listOf("B"), engine.selection.map { c.song.patterns.getOrNull(it)?.name }, "$what : dans le moteur")
        }
        onMain { c.movePattern(0, 1) }
        check("A descendu sous B")
        onMain { c.movePattern(2, 0) }
        check("C monté en tête")
        onMain { c.movePattern(1, 2) }
        check("B déplacé lui-même")
        onMain { c.deletePattern(0) }
        check("C supprimé au-dessus de B")
        onMain { c.duplicatePattern(0) }
        assertEquals("A 2", c.state.value.pattern!!.name, "une copie devient le pattern choisi")
    }

    @Test
    fun stackedPatternsFollowTheirPattern() {
        val c = newController()
        onMain {
            c.renamePattern(0, "A")
            c.addPattern()
            c.renamePattern(1, "B")
            c.addPattern()
            c.renamePattern(2, "C")
            c.selectPattern(1)
            c.setPatternModeKind(PatternModeKind.STACKED)
            c.toggleStacked(2)
        }
        fun stacked() = c.state.value.stackedPatterns.sorted().map { c.song.patterns.getOrNull(it)?.name }.toSet()
        fun played() = engine.selection.map { c.song.patterns.getOrNull(it)?.name }.toSet()
        assertEquals(setOf<String?>("B", "C"), stacked())
        onMain { c.movePattern(0, 2) }
        assertEquals(setOf<String?>("B", "C"), stacked(), "A descendu en dernier")
        assertEquals(setOf<String?>("B", "C"), played(), "A descendu en dernier")
        onMain { c.duplicatePattern(0) }
        assertEquals(setOf<String?>("B", "C"), stacked(), "copie de B insérée")
        onMain { c.undo() }
        assertEquals(setOf<String?>("B", "C"), stacked(), "copie annulée")
        onMain { c.undo() }
        assertEquals(setOf<String?>("B", "C"), stacked(), "déplacement annulé")
        assertEquals(setOf<String?>("B", "C"), played(), "déplacement annulé")
    }

    @Test
    fun virtualPatternsArePlayedLikeStackedOnes() {
        val c = newController()
        val a = Pattern("A", length = 96, notes = listOf(Note(0, c.song.instruments[0].id)))
        val b = Pattern("B", notes = listOf(Note(48, c.song.instruments[2].id), Note(144, c.song.instruments[2].id)))
        fun open(name: String, virtual: Map<String, List<String>>) {
            val xml = H2SongFormat.write(c.song.copy(name = name, patterns = listOf(a, b), sequence = listOf(listOf(0)), virtualPatterns = virtual))
            onMain { c.openSong(BytesSource("$name.h2song", xml.toByteArray())) }
            waitFor("$name ouverte") { c.song.name == name && c.state.value.busy == null }
        }
        open("Seul", emptyMap())
        val alone = sound()
        onMain {
            c.setPatternModeKind(PatternModeKind.STACKED)
            c.toggleStacked(1)
        }
        val stacked = sound()
        assertFalse(same(alone, stacked), "B s'entend")
        open("Virtuel", mapOf("A" to listOf("B")))
        assertTrue(same(stacked, sound()), "mode pattern : A avec B virtuel = A et B empilés")
        // Autre pattern choisi, puis virtuel annulé avec le nom qui le portait : le moteur suit.
        onMain { c.selectPattern(1) }
        assertEquals(listOf(1), engine.selection)
        onMain { c.selectPattern(0) }
        assertEquals(setOf(0, 1), engine.selection.toSet())
        onMain { c.deletePattern(1) }
        assertEquals(listOf(0), engine.selection)
    }

    @Test
    fun aSmallerKitKeepsTheNotesAndSaysSo() {
        val c = newController()
        val big = c.song.instruments.size
        val small = c.state.value.kits.first { it.name != c.song.instruments.first().drumkitName && it.instrumentCount < big }
        onMain { for (i in 0 until big) c.toggleNote(i, 0) }
        val notes = c.song.patterns.first().notes
        val messages = mutableListOf<String>()
        onMain { c.loadKit(small) }
        waitFor("petit kit chargé") {
            c.state.value.message?.let { if (it !in messages) messages += it }
            c.state.value.busy == null && messages.any { small.name in it }
        }
        assertEquals(notes, c.song.patterns.first().notes)
        assertEquals(big, c.song.instruments.size)
        assertEquals(emptyList(), c.state.value.missingSamples, "les sons gardés sont chargés")
        val kept = big - small.instrumentCount
        assertTrue(messages.any { "$kept instruments de l'ancien kit" in it }, "messages : $messages")
    }

    @Test
    fun aDeviceDisconnectedByHandComesBackWhenPluggedAgain() {
        // Sur PC, un appareil retrouve le même identifiant à chaque branchement.
        val c = newController()
        val dr101 = MidiDeviceInfo("DR-101|MIDI 1|Swissonic", "DR-101 MIDI 1", "Swissonic")
        val other = MidiDeviceInfo("Midi Through|0", "Midi Through", virtual = true)
        onMain { platform.plug(dr101) }
        waitFor("connectée") { c.state.value.midiConnected == dr101.name }
        onMain { c.disconnectMidi() }
        onMain { platform.plug(other); platform.unplug(other.id) }
        assertNull(c.state.value.midiConnected, "déconnectée à la main et toujours branchée : elle le reste")
        onMain { platform.unplug(dr101.id) }
        onMain { platform.plug(dr101) }
        assertEquals(dr101.name, c.state.value.midiConnected, "débranchée puis rebranchée")
    }

    @Test
    fun theSelectedInstrumentExistsAfterUndoingAKit() {
        val c = newController()
        val big = c.song.instruments.size
        val small = c.state.value.kits.first { it.name != c.song.instruments.first().drumkitName && it.instrumentCount < big }
        onMain { c.loadKit(small) }
        waitFor("petit kit chargé") { c.song.instruments.size == small.instrumentCount && c.state.value.busy == null }
        onMain { c.undo() }
        onMain { c.selectInstrument(big - 1) }
        onMain { c.redo() }
        assertNotNull(c.state.value.instrument, "instrument ${c.state.value.selectedInstrument} sur ${c.song.instruments.size}")
    }

    @Test
    fun theLatestInstrumentsReachTheEngineLast() {
        val c = newController()
        onMain { c.toggleNote(1, 0) }
        val original = c.song.instruments.map { it.components }
        // Premier chargement lent (gros kit, carte mémoire) : la suite n'attend pas.
        val calls = AtomicInteger()
        engine.beforeLoad = { if (calls.getAndIncrement() == 0) Thread.sleep(700) }
        onMain { c.setLayerEdit(0, 0, 0, SampleEdit(isModified = true, endFrame = 2000)) }
        waitFor("premier chargement commencé") { calls.get() == 1 }
        onMain { c.undo() }
        onMain { c.updateInstrument(1, key = null) { it.copy(pitchOffset = 9f) } }
        Thread.sleep(1500)
        waitFor("chargements terminés") { c.state.value.busy == null }
        assertEquals(original, engine.loads.last().map { it.components }, "un ancien chargement est arrivé après le dernier")
        val now = sound()
        onMain { c.updateInstrument(1, key = null) { it } }   // renvoie les réglages affichés au moteur
        assertTrue(same(sound(), now), "un réglage fait pendant le chargement est perdu dans le moteur")
    }

    @Test
    fun aRecordedTakeIsOneUndoStep() {
        val c = newController()
        onMain { c.toggleNote(2, 0) }
        fun notes() = c.state.value.pattern!!.notes.map { it.instrumentId }.toSet()
        val before = notes()
        engine.playing = TransportState(playing = true, tickInColumn = 48.0)
        onMain {
            c.toggleRecording()
            c.padHit(0, 0.9f)
            c.padHit(1, 0.9f)
            c.toggleRecording()
        }
        val take = notes()
        assertEquals(before.size + 2, take.size)
        onMain { c.undo() }
        assertEquals(before, notes(), "la prise entière est annulée, et elle seule")
        onMain { c.redo() }
        assertEquals(take, notes())
        // Enregistrement armé puis arrêté sans une note : rien à annuler de plus.
        onMain {
            c.undo()
            c.undo()
            c.toggleRecording()
            c.toggleRecording()
        }
        assertFalse(c.state.value.canUndo)
        assertTrue(c.state.value.canRedo, "rien n'a changé : rétablir reste possible")
    }

    @Test
    fun anEditedSampleIsHeardOnceReloaded() {
        val c = newController()
        val loads = engine.loads.size
        engine.beforeLoad = { Thread.sleep(400) }   // plus long que toute attente fixe
        val edited = SampleEdit(isModified = true, endFrame = 2000)
        onMain { c.setLayerEdit(0, 0, 0, edited, listen = true) }
        waitFor("échantillon joué") { engine.triggers.isNotEmpty() }
        assertEquals(loads + 1, engine.loads.size, "joué avant d'être rechargé")
        onMain { c.setLayerEdit(0, 0, 0, edited, listen = true) }
        assertEquals(2, engine.triggers.size, "rien n'a changé : joué tout de suite")
        assertEquals(loads + 1, engine.loads.size, "rechargé pour rien")
    }

    @Test
    fun aTempoThatIsNotANumberIsIgnored() {
        val c = newController()
        val before = c.song
        onMain {
            c.setBpm("NaN".toFloat())
            c.setTempoMarker(0, Float.POSITIVE_INFINITY)
        }
        assertEquals(before, c.song)
    }

    // ------------------------------------------------------------------ reprise de session

    @Test
    fun aCrashNeverMixesTwoSongs() {
        val first = newController()
        onMain {
            first.setSongInfo("Ancienne", "", "", "")
            first.saveSong()
        }
        waitFor("chanson enregistrée") { first.state.value.songPath != null }
        val other = File(data, "songs/Autre.h2song")
        other.writeText(H2SongFormat.write(first.song.copy(name = "Autre")))
        onMain { first.toggleNote(0, 0) }
        waitFor("sauvegarde automatique") { settings()["session.modified"] == "true" }
        onMain { first.openSongFile(other.absolutePath) }
        waitFor("autre chanson ouverte") { first.song.name == "Autre" && first.state.value.busy == null }
        onMain { first.setCountInBars(2) }   // un réglage quelconque : les réglages sont réécrits
        waitFor("réglage enregistré") { settings()["record.countIn"] == "2" }
        kill(first)
        val st = newController().state.value
        assertEquals(other.absolutePath, st.songPath)
        assertEquals("Autre", st.song.name, "l'ancienne chanson revient sous le fichier de la nouvelle")
        assertEquals(0, st.song.patterns.sumOf { it.notes.size })
        assertFalse(st.modified)
    }

    @Test
    fun aCrashJustAfterSavingKeepsWhatWasSaved() {
        val first = newController()
        onMain { first.toggleNote(0, 0) }
        waitFor("sauvegarde automatique") { settings()["session.modified"] == "true" }
        onMain {
            first.toggleNote(0, 48)
            first.saveSong()
        }
        waitFor("chanson enregistrée") { first.state.value.songPath != null && settings()["session.songPath"] == first.state.value.songPath }
        kill(first)   // avant la sauvegarde automatique suivante
        val st = newController().state.value
        assertEquals(2, st.pattern!!.notes.size, "une sauvegarde automatique plus ancienne que le fichier a été reprise")
        assertFalse(st.modified)
    }

    @Test
    fun aNewSongReplacesTheOldOneAfterACrash() {
        val first = newController()
        onMain { first.toggleNote(0, 0) }
        waitFor("sauvegarde automatique") { settings()["session.modified"] == "true" }
        onMain { first.newSong() }
        waitFor("nouvelle chanson") { first.song.patterns.sumOf { it.notes.size } == 0 && first.state.value.busy == null }
        Thread.sleep(300)
        kill(first)
        assertEquals(0, newController().song.patterns.sumOf { it.notes.size }, "l'ancienne chanson est revenue")
    }

    @Test
    fun closingWritesTheSessionBeforeReturning() {
        val pool = Executors.newSingleThreadExecutor()
        val gate = CountDownLatch(1)
        try {
            val c = newController(io = pool.asCoroutineDispatcher())
            // Disque occupé : les écritures en attente passent après la fermeture.
            pool.execute { gate.await() }
            onMain {
                c.setCountInBars(0)
                c.toggleNote(0, 0)
                c.setCountInBars(2)
            }
            close(c)
            assertEquals("true", settings()["session.modified"], "modifications ignorées à la prochaine ouverture")
            assertEquals("2", settings()["record.countIn"])
            gate.countDown()
            Thread.sleep(400)
            assertEquals("true", settings()["session.modified"], "une écriture en retard a tout défait")
            assertEquals("2", settings()["record.countIn"], "une écriture en retard a tout défait")
            assertEquals(1, H2SongFormat.parse(File(data, "autosave.h2song").readText()).patterns.sumOf { it.notes.size })
        } finally {
            gate.countDown()
            pool.shutdown()
        }
    }

    @Test
    fun closingBeforeTheSessionIsBackKeepsIt() {
        val first = newController()
        onMain { first.toggleNote(0, 0) }
        close(first)
        val pool = Executors.newSingleThreadExecutor()
        val gate = CountDownLatch(1)
        try {
            pool.execute { gate.await() }   // carte mémoire lente : rien n'est encore relu
            val c = newController(io = pool.asCoroutineDispatcher(), ready = false)
            onMain { c.flushAutosave() }   // l'appli passe en arrière-plan
            close(c)
        } finally {
            gate.countDown()
            pool.shutdown()
        }
        val st = newController().state.value
        assertEquals(1, st.song.patterns.sumOf { it.notes.size }, "une session vide a remplacé la précédente")
        assertTrue(st.modified)
    }

    @Test
    fun theSessionIsSavedEvenIfChangesNeverStop() {
        val c = newController(speed = 20)
        // Une modification toutes les 20 ms : jamais 2,5 s de calme, mais 10 s passent sur son horloge.
        val end = System.nanoTime() + 5_000_000_000L
        var tick = 0
        while (settings()["session.modified"] != "true") {
            assertTrue(System.nanoTime() < end, "rien n'est enregistré tant que les modifications s'enchaînent")
            onMain { c.toggleNote(0, 12 * (tick++ % 16)) }
            Thread.sleep(20)
        }
        assertTrue(H2SongFormat.parse(File(data, "autosave.h2song").readText()).patterns.isNotEmpty())
    }

    @Test
    fun closingStopsWatchingMidiDevices() {
        val c = newController()
        assertTrue(platform.watching)
        close(c)
        assertFalse(platform.watching)
    }

    @Test
    fun closingDuringAnExportStopsItFirst() {
        val c = newController()
        onMain { c.toggleNote(0, 0) }
        val result = CompletableFuture<Int>()
        val out = File(data, "long.wav").absolutePath
        thread { result.complete(engine.render(RenderRequest(out, mode = PlaybackMode.PATTERN, loops = 1500))) }
        waitFor("export commencé") { engine.renderProgress() > 0f }
        close(c)
        assertEquals(-2, result.get(20, TimeUnit.SECONDS), "l'export devait être annulé")
        // Un appel en retard n'a plus d'effet, au lieu de faire planter l'appli.
        assertFalse(engine.transport().playing)
        engine.setMix(0, 1f, 0f, muted = false, soloed = false)
        engine.trigger(0, 1f)
        assertEquals(0, engine.loadInstruments(c.song.instruments) { _, _, _ -> null }.loadedLayers)
    }

    // ------------------------------------------------------------------ fichiers

    @Test
    fun aMidiFileWithoutAnyKnownNoteLeavesTheSongAlone() {
        val c = newController()
        onMain { c.toggleNote(0, 0) }
        val before = c.song
        // Format 0, une piste, une seule note : 1, qu'aucun kit de batterie n'utilise.
        val midi = "4d546864 00000006 0000 0001 0060  4d54726b 0000000c  00900164 60800100 00ff2f00"
        val bytes = midi.filter { it != ' ' }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        onMain { c.importMidi(BytesSource("Basse.mid", bytes)) }
        waitFor("message d'import") { c.state.value.message != null }
        assertEquals(before, c.song, "la chanson a été vidée")
        assertTrue(c.state.value.message.orEmpty().contains("aucune note", ignoreCase = true), c.state.value.message)
    }

    @Test
    fun aFailedExportSaysWhy() {
        val c = newController()
        platform.placeError = "disque plein"
        onMain { c.exportSong() }
        waitFor("message") { c.state.value.message != null }
        assertEquals("Export impossible : disque plein", c.state.value.message)
    }

    @Test
    fun separateTracksCarryTheCurrentNames() {
        val c = newController()
        val tracks = File(data, "${c.song.name}_pistes")
        onMain {
            c.toggleNote(0, 0)
            c.renameInstrument(0, "Grosse caisse")
            c.exportAudio(ExportSettings(tailSeconds = 0f), stems = true)
        }
        val index = File(tracks, "PISTES.TXT").readText()
        assertTrue("Grosse caisse" in index, index)
        assertEquals(c.song.instruments.size, tracks.list { _, name -> name.endsWith(".WAV") }!!.size)
        assertTrue(c.state.value.message.orEmpty().contains(tracks.path), c.state.value.message)
    }

    @Test
    fun aFailedExportLeavesNoEmptyTracksFolder() {
        val c = newController()
        onMain { c.toggleNote(0, 0) }
        File(data, "${RecorderNames.shortName(c.song.name)}.wav").mkdirs()   // le fichier ne pourra pas être créé
        val tracks = File(data, "${c.song.name}_pistes")
        onMain { c.exportAudio(stems = true) }
        assertFalse(tracks.exists(), "dossier de pistes laissé par un export raté")
        assertEquals("Export impossible : le fichier ne peut pas être créé", c.state.value.message)
        val mine = File(tracks, "à moi.txt").apply { parentFile.mkdirs(); writeText("gardé") }
        onMain { c.exportAudio(stems = true) }
        assertTrue(mine.isFile, "un dossier qui existait déjà n'est jamais effacé")
    }

    @Test
    fun pathsWithAnEmojiAreReadAndWritten() {
        // Sans objet si ce système ne sait pas nommer un tel fichier.
        if (!Charset.forName(System.getProperty("sun.jnu.encoding")).newEncoder().canEncode("🥁")) return
        val c = newController()
        onMain { c.toggleNote(0, 0) }
        val dir = File(data, "Batterie 🥁 été").apply { mkdirs() }
        val sample = File(resources, "common/drumkits/GMRockKit/Snare-Hardest.wav").copyTo(File(dir, "Caisse 🔥.wav"))
        assertNotNull(engine.sampleOverview(sample.absolutePath, 10, null), "échantillon introuvable")
        val out = File(dir, "Prise 🎧.wav")
        assertEquals(0, engine.render(RenderRequest(out.absolutePath, mode = PlaybackMode.PATTERN, tailSeconds = 0f)))
        assertTrue(out.isFile, "écrit sous un autre nom : ${dir.list().orEmpty().toList()}")
    }

    @Test
    fun anOnlineKitWithAPercentSignInItsNameIsDownloaded() {
        val archive = File(repo, "core/src/jvmTest/resources/hydrogen-tests/kits/Boss_DR-110.h2drumkit").readBytes()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            ex.responseHeaders.add("Content-Type", "application/octet-stream")
            ex.sendResponseHeaders(200, archive.size.toLong())
            ex.responseBody.use { it.write(archive) }
        }
        server.start()
        try {
            val service = HttpOnlineKitService(cacheDir = File(data, "cache"), tempDir = File(data, "tmp"), userAgent = "Hydrogenoid-test", indexUrls = emptyList())
            val url = "http://127.0.0.1:${server.address.port}/kit.h2drumkit"
            for (folder in listOf("100% DR-110", "DR+110", "")) {
                val source = service.download(OnlineKit(name = "Boss DR-110", url = url, folderName = folder)) { _, _ -> }
                assertEquals(archive.size.toLong(), (source as LocalFileSource).file.length())
                service.cleanup(source)
            }
        } finally {
            server.stop(0)
        }
    }

    // ------------------------------------------- mise à jour de l'appli d'avant la refonte

    /** Ce qu'elle laisse : ses patterns, et un kit déballé d'une archive avec son propre dossier. */
    private fun leavePreviousAppData() {
        File(resources, "common/drumkits/TR808EmulationKit").copyRecursively(File(data, "drumkits/TR808/TR808EmulationKit"))
        File(repo, "core/src/jvmTest/resources/previous-app/patterns.txt").copyTo(File(data, "patterns.txt"))
    }

    @Test
    fun patternsOfThePreviousAppAreTakenOnce() {
        leavePreviousAppData()
        val c = newController()
        waitFor("reprise annoncée") { c.state.value.message != null }
        assertEquals("Patterns de la version précédente repris dans la chanson « Mes patterns ».", c.state.value.message)
        assertEquals("Pattern 2", c.state.value.pattern!!.name, "le pattern affiché en dernier")
        assertEquals(listOf(1), engine.selection, "le même dans le moteur")
        assertEquals(File(data, "songs/Mes patterns.h2song").absolutePath, c.state.value.songPath)
        assertFalse(c.state.value.modified, "déjà dans les chansons")
        assertEquals(emptyList(), c.state.value.missingSamples)
        assertTrue(sound().drop(44).any { it != 0.toByte() }, "le kit retrouvé joue")

        onMain { c.toggleNote(3, 0) }
        val changed = c.song.patterns
        close(c)
        val next = newController()
        assertEquals(changed, next.song.patterns, "au retour, la chanson telle que laissée, pas l'ancien fichier")
        onMain { next.newSong() }
        waitFor("nouvelle chanson") { next.song.name == "Sans titre" }
        close(next)
        assertEquals("Sans titre", newController().song.name)
        assertEquals(listOf("Mes patterns.h2song"), File(data, "songs").list()!!.toList())
    }

    @Test
    fun patternsOfThePreviousAppNeverReplaceASession() {
        close(newController())
        leavePreviousAppData()
        val c = newController()
        assertEquals("Sans titre", c.song.name)
        close(c)
        assertTrue(File(data, "autosave.h2song").delete())
        assertEquals("Sans titre", newController().song.name, "même si la session est perdue")
    }
}
