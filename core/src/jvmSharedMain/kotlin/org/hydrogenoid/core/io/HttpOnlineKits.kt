package org.hydrogenoid.core.io

import org.hydrogenoid.core.app.ImportSource
import org.hydrogenoid.core.app.OnlineKit
import org.hydrogenoid.core.app.OnlineKitIndex
import org.hydrogenoid.core.app.OnlineKitIndexParser
import org.hydrogenoid.core.app.OnlineKitService
import org.hydrogenoid.core.log.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.SSLException

/**
 * Kits en ligne d'Hydrogen par HTTP (java.net, disponible sur Android et sur PC).
 *
 * - Liste : `http://hydrogen-music.org/feeds/index.json` (format d'Hydrogen 2.0),
 *   sinon l'ancien `feeds/drumkit_list.php`. Le site d'Hydrogen n'a pas de
 *   certificat HTTPS valide : la liste est lue en HTTP, comme le fait Hydrogen.
 * - Archives : passage en HTTPS quand l'hôte le permet (SourceForge…), retour
 *   en HTTP sinon ; redirections suivies (miroirs SourceForge), jamais de
 *   HTTPS vers HTTP sauf pour les hôtes connus sans HTTPS ; taille et
 *   empreinte SHA-256 de l'index vérifiées.
 */
class HttpOnlineKitService(
    private val cacheDir: File,
    private val tempDir: File,
    private val userAgent: String,
    private val indexUrls: List<String> = INDEX_URLS,
) : OnlineKitService {

    @Volatile
    private var cancelled = false

    private val cacheFile get() = File(cacheDir, "kits-en-ligne.cache")

    override fun fetchIndex(): OnlineKitIndex {
        var lastError: Exception? = null
        for (url in indexUrls) {
            try {
                val started = System.currentTimeMillis()
                val text = get(url).use { it.readBytes().toString(Charsets.UTF_8) }
                val kits = OnlineKitIndexParser.parse(text)
                if (kits.isEmpty()) throw IOException("aucun kit dans la liste")
                Log.i("kits-en-ligne", "Liste téléchargée : ${kits.size} kits depuis $url (${text.length / 1024} Kio, ${System.currentTimeMillis() - started} ms)")
                runCatching {
                    cacheDir.mkdirs()
                    cacheFile.writeText("$url\n$text", Charsets.UTF_8)
                }
                return OnlineKitIndex(kits, url, System.currentTimeMillis(), fromCache = false)
            } catch (e: Exception) {
                Log.w("kits-en-ligne", "Liste indisponible à $url : ${describe(e)}")
                lastError = e
            }
        }
        throw IOException(describe(lastError ?: IOException("aucune adresse")), lastError)
    }

    override fun cachedIndex(): OnlineKitIndex? = runCatching {
        val file = cacheFile
        if (!file.isFile) return null
        val content = file.readText(Charsets.UTF_8)
        val source = content.substringBefore('\n')
        val kits = OnlineKitIndexParser.parse(content.substringAfter('\n'))
        OnlineKitIndex(kits, source, file.lastModified(), fromCache = true)
    }.getOrNull()

    override fun download(kit: OnlineKit, progress: (Long, Long) -> Unit): ImportSource {
        cancelled = false
        val dir = File(tempDir, "kit-${System.currentTimeMillis()}").apply { mkdirs() }
        val baseName = kit.folderName.ifBlank { kit.url.substringAfterLast('/').substringBefore('?').removeSuffix(".h2drumkit") }
        val file = File(dir, FileKitRepository.safeName(java.net.URLDecoder.decode(baseName, "UTF-8")) + ".h2drumkit")
        val started = System.currentTimeMillis()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            get(kit.url, upgradeToHttps = true) { connection ->
                val length = connection.contentLengthLong.takeIf { it > 0 } ?: kit.sizeBytes
                val type = connection.contentType.orEmpty()
                if (type.startsWith("text/html")) throw IOException("le serveur a renvoyé une page web au lieu du kit")
                Log.i("kits-en-ligne", "Téléchargement de « ${kit.name} » depuis ${connection.url} (${length / 1024} Kio annoncés)")
                progress(0, length)
                connection.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var lastReport = 0L
                        while (true) {
                            if (cancelled) throw IOException("téléchargement annulé")
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            received += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 100) {
                                lastReport = now
                                progress(received, length)
                            }
                        }
                    }
                }
                progress(received, length)
            }
            if (kit.sizeBytes > 0 && received != kit.sizeBytes) {
                throw IOException("taille inattendue : $received octets reçus, ${kit.sizeBytes} annoncés (téléchargement incomplet ?)")
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (kit.sha256.isNotEmpty() && hash != kit.sha256) {
                throw IOException("empreinte SHA-256 différente de celle publiée : fichier abîmé ou modifié")
            }
            Log.i(
                "kits-en-ligne",
                "« ${kit.name} » reçu : ${received / 1024} Kio en ${System.currentTimeMillis() - started} ms" +
                    if (kit.sha256.isNotEmpty()) ", empreinte vérifiée" else ", pas d'empreinte publiée",
            )
            return LocalFileSource(file)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    override fun cancel() {
        cancelled = true
    }

    override fun cleanup(source: ImportSource) {
        if (source is LocalFileSource && source.file.parentFile?.parentFile?.canonicalPath == tempDir.canonicalPath) {
            source.file.parentFile?.deleteRecursively()
        }
    }

    // ----------------------------------------------------------------------- HTTP

    private fun get(url: String): InputStream {
        var stream: InputStream? = null
        get(url, upgradeToHttps = false) { c ->
            // Lu en entier : la connexion se ferme à la sortie du bloc.
            stream = c.inputStream.use { it.readBytes() }.inputStream()
        }
        return stream ?: throw IOException("réponse vide")
    }

    /**
     * Requête GET avec redirections ; [body] lit la réponse 200. Pour une
     * adresse http:// d'un hôte qui accepte HTTPS, HTTPS est essayé d'abord.
     */
    private fun get(url: String, upgradeToHttps: Boolean, body: (HttpURLConnection) -> Unit) {
        val original = toUrl(url)
        if (upgradeToHttps && original.protocol == "http" && original.host.lowercase() !in HTTP_ONLY_HOSTS) {
            val secure = "https" + url.removePrefix("http")
            var started = false
            try {
                follow(secure) { c ->
                    started = true
                    body(c)
                }
                return
            } catch (e: IOException) {
                // Échec pendant le transfert (annulation, coupure) : on ne recommence pas en HTTP.
                if (started) throw e
                Log.w("kits-en-ligne", "HTTPS indisponible chez ${original.host} (${describe(e)}) : nouvel essai en HTTP")
            }
        }
        follow(url, body)
    }

    private fun follow(start: String, body: (HttpURLConnection) -> Unit) {
        var current = toUrl(start)
        repeat(MAX_REDIRECTS) {
            val c = current.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", userAgent)
                c.setRequestProperty("Accept", "*/*")
                when (val code = c.responseCode) {
                    in 200..299 -> {
                        body(c)
                        return
                    }
                    301, 302, 303, 307, 308 -> {
                        val location = c.getHeaderField("Location") ?: throw IOException("redirection sans destination ($code)")
                        val next = current.toURI().resolve(encodeUrl(location)).toURL()
                        if (current.protocol == "https" && next.protocol == "http" && next.host.lowercase() !in HTTP_ONLY_HOSTS) {
                            throw IOException("redirection non sécurisée refusée vers ${next.host}")
                        }
                        Log.d("kits-en-ligne") { "Redirection $code vers ${next.protocol}://${next.host}${next.path}" }
                        current = next
                    }
                    404 -> throw IOException("fichier introuvable sur le serveur (404) : ${current.host}${current.path}")
                    else -> throw IOException("le serveur ${current.host} a répondu $code ${c.responseMessage.orEmpty()}")
                }
            } finally {
                c.disconnect()
            }
        }
        throw IOException("trop de redirections")
    }

    companion object {
        val INDEX_URLS = listOf(
            "http://hydrogen-music.org/feeds/index.json",
            "http://hydrogen-music.org/feeds/drumkit_list.php",
        )

        /** Hôtes de l'index sans certificat HTTPS valide (vérifié en décembre 2026). */
        val HTTP_ONLY_HOSTS = setOf("hydrogen-music.org", "www.hydrogen-music.org", "hydro.smoors.de")

        private const val MAX_REDIRECTS = 10

        /**
         * Adresses de l'index telles quelles : certaines contiennent des espaces
         * (« Denon CRB-90.h2drumkit ») ; on les encode comme le fait Hydrogen (Qt).
         * Les « %xx » déjà présents sont gardés.
         */
        fun encodeUrl(url: String): String {
            val sb = StringBuilder()
            for (b in url.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                if (c <= 0x20 || c >= 0x7F || c.toChar() in "\"<>\\^`{|}") sb.append('%').append("%02X".format(c))
                else sb.append(c.toChar())
            }
            return sb.toString()
        }

        fun toUrl(url: String): URL = java.net.URI(encodeUrl(url.trim())).toURL()

        /** Message lisible pour l'utilisateur. */
        fun describe(e: Throwable): String = when (e) {
            is java.net.UnknownHostException -> "pas de connexion Internet (serveur ${e.message} introuvable)"
            is java.net.SocketTimeoutException -> "le serveur ne répond pas (délai dépassé)"
            is java.net.ConnectException -> "connexion refusée (${e.message})"
            is SSLException -> "connexion sécurisée impossible (${e.message})"
            is java.net.UnknownServiceException -> "ce site n'accepte que le HTTP non chiffré, refusé par le système (${e.message})"
            else -> e.message ?: e.toString()
        }
    }
}
