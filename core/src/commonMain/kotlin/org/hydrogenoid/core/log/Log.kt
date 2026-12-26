package org.hydrogenoid.core.log

import kotlin.concurrent.Volatile

enum class LogLevel(val label: String) {
    DEBUG("DEBUG"),
    INFO("INFO"),
    WARN("ATTENTION"),
    ERROR("ERREUR"),
}

/** Une ligne du journal. [timeMs] : horloge murale (ms depuis 1970). */
class LogEntry(
    val timeMs: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
    /** Pile d'appels d'une exception, le cas échéant. */
    val details: String? = null,
)

/**
 * Destination du journal, fournie par la plate-forme (fichier de session,
 * logcat…). Les appels peuvent venir de n'importe quel fil (interface, MIDI,
 * chargement) mais jamais du fil audio.
 */
interface LogBackend {
    /** Messages de débogage (détail MIDI…) consignés ou non. */
    val verbose: Boolean
    fun write(level: LogLevel, tag: String, message: String, error: Throwable?)
}

/**
 * Journal de l'application. Usage : `Log.i("midi", "DR-101 connectée")`.
 * Étiquettes employées : app, ui, audio, moteur, midi, kit, export, fichier,
 * kits-en-ligne, crash. Sans destination (tests), les messages sont ignorés.
 */
object Log {
    @Volatile
    var backend: LogBackend? = null

    val verbose: Boolean get() = backend?.verbose == true

    /** Message de débogage, construit seulement si le journal détaillé est actif. */
    fun d(tag: String, message: () -> String) {
        val b = backend ?: return
        if (b.verbose) b.write(LogLevel.DEBUG, tag, message(), null)
    }

    fun i(tag: String, message: String) {
        backend?.write(LogLevel.INFO, tag, message, null)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        backend?.write(LogLevel.WARN, tag, message, error)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        backend?.write(LogLevel.ERROR, tag, message, error)
    }
}

/** Ce que l'écran « Journal » sait faire avec le journal de session. */
interface SessionLogStore {
    /** Augmente à chaque nouvelle ligne (rafraîchissement de l'écran). */
    val revision: kotlinx.coroutines.flow.StateFlow<Long>
    var verbose: Boolean
    /** Dernières lignes de la session en cours (les plus anciennes d'abord). */
    fun recent(max: Int = 400): List<LogEntry>
    /** Fichier de la session en cours, ou null s'il n'a pas pu être créé. */
    val currentFile: String?
    /** Fichiers conservés (sessions précédentes comprises), du plus ancien au plus récent. */
    fun sessionFiles(): List<String>
    /** Écrit les [sessions] dernières sessions dans un seul fichier texte. */
    fun exportTo(path: String, sessions: Int = 10)
    /** Met en forme une ligne comme dans le fichier (heure locale, niveau, étiquette). */
    fun format(entry: LogEntry): String
    /** Force l'écriture sur disque (mise en arrière-plan, fermeture). */
    fun flush()
}
