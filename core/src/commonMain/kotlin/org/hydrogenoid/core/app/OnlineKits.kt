package org.hydrogenoid.core.app

import org.hydrogenoid.core.format.Json
import org.hydrogenoid.core.xml.XmlParser

/** Kit publié sur hydrogen-music.org (index des « Sound Libraries » d'Hydrogen). */
data class OnlineKit(
    val name: String,
    val url: String,
    /** Empreinte SHA-256 du fichier (hexadécimal), vide si l'index n'en donne pas. */
    val sha256: String = "",
    val author: String = "",
    val description: String = "",
    val license: String = "",
    /** Taille du fichier en octets, 0 si inconnue. */
    val sizeBytes: Long = 0,
    /** Nom du dossier du kit une fois installé (Hydrogen 1.2+). */
    val folderName: String = "",
    val instruments: Int = 0,
    val samples: Int = 0,
)

data class OnlineKitIndex(
    val kits: List<OnlineKit>,
    /** Adresse d'où vient la liste. */
    val source: String,
    /** Date de mise à jour de la liste (horloge murale, ms), 0 si inconnue. */
    val fetchedAtMs: Long = 0,
    /** Liste lue dans le cache local (pas de réseau). */
    val fromCache: Boolean = false,
)

/**
 * Lecture des deux formats publiés par le site d'Hydrogen :
 * - `feeds/index.json` (Hydrogen 2.0) : nom, adresse, empreinte, taille, licence… ;
 * - `feeds/drumkit_list.php` (Hydrogen 0.9 à 1.2) : XML, sans empreinte ni taille.
 */
object OnlineKitIndexParser {
    fun parse(text: String): List<OnlineKit> {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return if (trimmed.startsWith("<")) parseXmlFeed(trimmed) else parseJson(trimmed)
    }

    fun parseJson(text: String): List<OnlineKit> {
        val root = Json.parse(text) as? Map<*, *> ?: throw IllegalArgumentException("Index JSON inattendu")
        val list = root["drumkits"] as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            fun str(key: String) = (m[key] as? String)?.trim().orEmpty()
            fun num(key: String) = (m[key] as? Double)?.toLong() ?: 0L
            val name = str("name")
            val url = str("url")
            if (name.isEmpty() || !isHttpUrl(url)) return@mapNotNull null
            OnlineKit(
                name = name, url = url, sha256 = str("hash").lowercase().takeIf { isSha256(it) }.orEmpty(),
                author = cleanText(str("author")), description = cleanText(str("description")),
                license = cleanText(str("license")), sizeBytes = num("size"), folderName = str("folderName"),
                instruments = num("instruments").toInt(), samples = num("samples").toInt(),
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun parseXmlFeed(text: String): List<OnlineKit> {
        val root = XmlParser.parse(text)
        return root.childrenNamed("drumkit").mapNotNull { e ->
            val name = e.string("name").trim()
            val url = e.string("url").trim()
            if (name.isEmpty() || !isHttpUrl(url)) return@mapNotNull null
            OnlineKit(
                name = name, url = url, author = cleanText(e.string("author")),
                description = cleanText(e.string("info")), license = cleanText(e.string("license")),
            )
        }.sortedBy { it.name.lowercase() }
    }

    private fun isHttpUrl(url: String) = url.startsWith("http://") || url.startsWith("https://")

    private fun isSha256(s: String) = s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * UTF-8 relu comme du Latin-1 dans l'index (« MaurÃ­cio » pour « Maurício ») :
     * réparé quand la relecture donne un UTF-8 valide.
     */
    fun fixMojibake(s: String): String {
        if (s.none { it == 'Ã' || it == 'Â' } || s.any { it.code > 0xFF }) return s
        val bytes = ByteArray(s.length) { s[it].code.toByte() }
        return runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrDefault(s)
    }

    /** Les descriptions de kits sont parfois du texte riche de Qt (HTML) : on n'en garde que le texte. */
    fun cleanText(raw: String): String {
        val s = fixMojibake(raw)
        if (!s.contains('<')) return s.trim()
        return s.replace(Regex("(?s)<style.*?</style>"), "")
            .replace(Regex("(?s)<head>.*?</head>"), "")
            .replace(Regex("<br\\s*/?>|</p>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&quot;", "\"").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
            .lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("p, li") }
            .joinToString("\n")
    }
}

/** Accès réseau aux kits en ligne (implémenté sur la JVM : Android et PC). */
interface OnlineKitService {
    /** Télécharge la liste à jour (et la met en cache). Bloquant : hors du fil de l'interface. */
    fun fetchIndex(): OnlineKitIndex
    /** Dernière liste téléchargée, ou null. */
    fun cachedIndex(): OnlineKitIndex?
    /**
     * Télécharge l'archive du kit dans un fichier temporaire, vérifie sa taille
     * et son empreinte SHA-256, et renvoie le fichier prêt à installer.
     * [progress] reçoit (octets reçus, total ou 0). Bloquant.
     */
    fun download(kit: OnlineKit, progress: (Long, Long) -> Unit): ImportSource
    /** Interrompt le téléchargement en cours (il lève alors une exception). */
    fun cancel()
    /** Supprime les fichiers temporaires laissés par [download]. */
    fun cleanup(source: ImportSource)
}
