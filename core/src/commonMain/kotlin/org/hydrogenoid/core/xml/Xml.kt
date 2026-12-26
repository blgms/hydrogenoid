package org.hydrogenoid.core.xml

/**
 * Arbre XML minimal (éléments, attributs, texte) suffisant pour les fichiers
 * d'Hydrogen (.h2song, drumkit.xml, .h2pattern), avec un lecteur tolérant et
 * un écrivain qui reproduit la mise en forme d'Hydrogen (indentation d'un espace).
 */
class XmlElement(
    val name: String,
    val attributes: MutableMap<String, String> = linkedMapOf(),
    val children: MutableList<XmlElement> = mutableListOf(),
    var text: String = "",
) {
    /** Nom sans préfixe d'espace de noms (« h2:song » → « song »). */
    val localName: String get() = name.substringAfter(':')

    fun child(name: String): XmlElement? = children.firstOrNull { it.localName == name }

    fun childrenNamed(name: String): List<XmlElement> = children.filter { it.localName == name }

    fun has(name: String): Boolean = child(name) != null

    fun string(name: String, default: String = ""): String = child(name)?.text ?: default

    fun int(name: String, default: Int): Int =
        child(name)?.text?.trim()?.let { it.toIntOrNull() ?: it.toFloatOrNull()?.toInt() } ?: default

    fun float(name: String, default: Float): Float {
        val value = child(name)?.text?.trim()?.toFloatOrNull() ?: return default
        return if (value.isFinite()) value else default
    }

    fun bool(name: String, default: Boolean): Boolean = when (child(name)?.text?.trim()?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> default
    }

    // ---- Construction ----

    fun add(name: String, value: String): XmlElement = XmlElement(name, text = value).also { children += it }

    fun add(name: String, value: Int): XmlElement = add(name, value.toString())

    fun add(name: String, value: Float): XmlElement = add(name, formatFloat(value))

    fun add(name: String, value: Boolean): XmlElement = add(name, if (value) "true" else "false")

    fun node(name: String, block: XmlElement.() -> Unit = {}): XmlElement =
        XmlElement(name).also { children += it; it.block() }

    fun toXmlString(declaration: Boolean = true): String = XmlWriter.write(this, declaration)

    companion object {
        /**
         * Formatage des flottants proche de Qt (%g, 6 chiffres significatifs),
         * comme Hydrogen : 1 → « 1 », 0.5 → « 0.5 », 0.202899 → « 0.202899 ».
         */
        fun formatFloat(value: Float): String {
            if (!value.isFinite()) return "0"
            if (value == 0f) return "0"
            val v = value.toDouble()
            val abs = kotlin.math.abs(v)
            val exponent = kotlin.math.floor(kotlin.math.log10(abs)).toInt()
            if (exponent < -5 || exponent >= 6) {
                // Rare in Hydrogen files: keep full precision.
                return value.toString()
            }
            val decimals = (5 - exponent).coerceIn(0, 12)
            var s = roundTo(v, decimals)
            if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
            if (s == "-0") s = "0"
            return s
        }

        private fun roundTo(v: Double, decimals: Int): String {
            var factor = 1.0
            repeat(decimals) { factor *= 10.0 }
            val rounded = kotlin.math.round(v * factor) / factor
            val negative = rounded < 0
            val absValue = kotlin.math.abs(rounded)
            val intPart = kotlin.math.floor(absValue).toLong()
            var frac = kotlin.math.round((absValue - intPart) * factor).toLong()
            var whole = intPart
            if (frac >= factor.toLong() && decimals > 0) {
                whole += 1
                frac -= factor.toLong()
            }
            val sign = if (negative) "-" else ""
            if (decimals == 0) return sign + whole.toString()
            return sign + whole.toString() + "." + frac.toString().padStart(decimals, '0')
        }
    }
}

class XmlParseException(message: String) : Exception(message)

object XmlParser {

    fun parse(input: String): XmlElement {
        val p = Cursor(input.removePrefix("\uFEFF"))
        var root: XmlElement? = null
        while (true) {
            p.skipWhitespace()
            if (p.eof()) break
            when {
                p.startsWith("<?") -> p.skipPast("?>")
                p.startsWith("<!--") -> p.skipPast("-->")
                p.startsWith("<!DOCTYPE") || p.startsWith("<!doctype") -> skipDoctype(p)
                p.startsWith("<") -> {
                    if (root != null) break   // ignore trailing garbage after the root element
                    root = parseElement(p)
                }
                else -> p.advance(1)   // stray text outside the root
            }
        }
        return root ?: throw XmlParseException("Document XML vide")
    }

    private fun skipDoctype(p: Cursor) {
        var depth = 0
        while (!p.eof()) {
            val c = p.peek()
            p.advance(1)
            if (c == '[') depth++
            if (c == ']') depth--
            if (c == '>' && depth <= 0) return
        }
    }

    private fun parseElement(p: Cursor): XmlElement {
        p.expect('<')
        val name = p.readName()
        val element = XmlElement(name)
        while (true) {
            p.skipWhitespace()
            if (p.startsWith("/>")) {
                p.advance(2)
                return element
            }
            if (p.startsWith(">")) {
                p.advance(1)
                break
            }
            if (p.eof()) throw XmlParseException("Balise <$name> non terminée")
            val attrName = p.readName()
            p.skipWhitespace()
            if (p.peek() == '=') {
                p.advance(1)
                p.skipWhitespace()
                element.attributes[attrName] = decodeEntities(p.readQuoted())
            } else {
                element.attributes[attrName] = ""
            }
        }
        val text = StringBuilder()
        while (true) {
            if (p.eof()) throw XmlParseException("Balise <$name> non fermée")
            when {
                p.startsWith("</") -> {
                    p.advance(2)
                    p.readName()
                    p.skipWhitespace()
                    p.expect('>')
                    element.text = if (element.children.isEmpty()) text.toString() else text.toString().trim()
                    return element
                }
                p.startsWith("<!--") -> p.skipPast("-->")
                p.startsWith("<![CDATA[") -> {
                    p.advance(9)
                    text.append(p.readUntil("]]>"))
                }
                p.startsWith("<?") -> p.skipPast("?>")
                p.startsWith("<") -> element.children += parseElement(p)
                else -> text.append(decodeEntities(p.readText()))
            }
        }
    }

    fun decodeEntities(s: String): String {
        if (!s.contains('&')) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val end = s.indexOf(';', i)
                if (end > i && end - i <= 12) {
                    val entity = s.substring(i + 1, end)
                    val decoded = when {
                        entity == "lt" -> "<"
                        entity == "gt" -> ">"
                        entity == "amp" -> "&"
                        entity == "quot" -> "\""
                        entity == "apos" -> "'"
                        entity.startsWith("#x") || entity.startsWith("#X") ->
                            entity.substring(2).toIntOrNull(16)?.let { codePointToString(it) }
                        entity.startsWith("#") -> entity.substring(1).toIntOrNull()?.let { codePointToString(it) }
                        else -> null
                    }
                    if (decoded != null) {
                        out.append(decoded)
                        i = end + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun codePointToString(cp: Int): String = when {
        cp < 0 -> ""
        cp < 0x10000 -> cp.toChar().toString()
        else -> {
            val v = cp - 0x10000
            charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
        }
    }

    private class Cursor(val s: String) {
        var pos = 0
        fun eof() = pos >= s.length
        fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'
        fun advance(n: Int) { pos = minOf(s.length, pos + n) }
        fun startsWith(prefix: String) = s.startsWith(prefix, pos)
        fun skipWhitespace() { while (pos < s.length && s[pos].isWhitespace()) pos++ }
        fun expect(c: Char) {
            if (peek() != c) throw XmlParseException("'$c' attendu à la position $pos")
            pos++
        }
        fun skipPast(marker: String) {
            val idx = s.indexOf(marker, pos)
            pos = if (idx < 0) s.length else idx + marker.length
        }
        fun readUntil(marker: String): String {
            val idx = s.indexOf(marker, pos)
            val end = if (idx < 0) s.length else idx
            val result = s.substring(pos, end)
            pos = if (idx < 0) s.length else idx + marker.length
            return result
        }
        fun readName(): String {
            val start = pos
            while (pos < s.length) {
                val c = s[pos]
                if (c.isWhitespace() || c == '>' || c == '/' || c == '=' || c == '<') break
                pos++
            }
            if (pos == start) throw XmlParseException("Nom attendu à la position $pos")
            return s.substring(start, pos)
        }
        fun readQuoted(): String {
            val quote = peek()
            if (quote != '"' && quote != '\'') {
                // Attribute without quotes: read until whitespace or end of tag.
                val start = pos
                while (pos < s.length && !s[pos].isWhitespace() && s[pos] != '>' && s[pos] != '/') pos++
                return s.substring(start, pos)
            }
            pos++
            val end = s.indexOf(quote, pos)
            if (end < 0) throw XmlParseException("Attribut non terminé")
            val v = s.substring(pos, end)
            pos = end + 1
            return v
        }
        fun readText(): String {
            val start = pos
            while (pos < s.length && s[pos] != '<') pos++
            return s.substring(start, pos)
        }
    }
}

object XmlWriter {

    fun write(root: XmlElement, declaration: Boolean = true): String {
        val sb = StringBuilder()
        if (declaration) sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        writeElement(sb, root, 0)
        return sb.toString()
    }

    private fun writeElement(sb: StringBuilder, e: XmlElement, depth: Int) {
        repeat(depth) { sb.append(' ') }
        sb.append('<').append(e.name)
        for ((k, v) in e.attributes) sb.append(' ').append(k).append("=\"").append(escape(v, true)).append('"')
        if (e.children.isEmpty()) {
            if (e.text.isEmpty()) {
                sb.append("/>\n")
            } else {
                sb.append('>').append(escape(e.text, false)).append("</").append(e.name).append(">\n")
            }
            return
        }
        sb.append(">\n")
        for (c in e.children) writeElement(sb, c, depth + 1)
        repeat(depth) { sb.append(' ') }
        sb.append("</").append(e.name).append(">\n")
    }

    /** Interdits par XML 1.0, même échappés : Hydrogen (Qt) refuserait tout le fichier. */
    private fun forbidden(c: Char) = (c < ' ' && c != '\t' && c != '\n' && c != '\r') || c == '\uFFFE' || c == '\uFFFF'

    fun escape(s: String, attribute: Boolean): String {
        if (s.none { it == '&' || it == '<' || it == '>' || (attribute && it == '"') || forbidden(it) }) return s
        val out = StringBuilder(s.length + 8)
        for (c in s) {
            when {
                forbidden(c) -> {}
                c == '&' -> out.append("&amp;")
                c == '<' -> out.append("&lt;")
                c == '>' -> out.append("&gt;")
                c == '"' && attribute -> out.append("&quot;")
                else -> out.append(c)
            }
        }
        return out.toString()
    }
}
