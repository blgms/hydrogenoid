package org.hydrogenoid.core.format

/**
 * Lecteur JSON minimal et tolérant (index des kits en ligne d'Hydrogen).
 * Résultat : Map<String, Any?>, List<Any?>, String, Double, Boolean ou null.
 * Tolérances : échappements inconnus (« \& » présent dans l'index d'Hydrogen)
 * gardés tels quels, virgules finales acceptées.
 */
object Json {
    class JsonException(message: String) : IllegalArgumentException(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipSpace()
        val value = p.value()
        p.skipSpace()
        if (!p.atEnd()) throw JsonException("Texte inattendu après le JSON (position ${p.pos})")
        return value
    }

    private class Parser(val s: String) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun skipSpace() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\n' || s[pos] == '\r' || s[pos] == '\t' || s[pos] == '\uFEFF')) pos++
        }

        fun fail(what: String): Nothing = throw JsonException("$what (position $pos)")

        fun value(): Any? {
            if (atEnd()) fail("Fin du texte inattendue")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c in '0'..'9') number() else fail("Caractère inattendu « $c »")
            }
        }

        fun literal(word: String, result: Any?): Any? {
            if (!s.startsWith(word, pos)) fail("« $word » attendu")
            pos += word.length
            return result
        }

        fun obj(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            while (true) {
                skipSpace()
                if (atEnd()) fail("Objet non fermé")
                if (s[pos] == '}') {
                    pos++
                    return map
                }
                if (s[pos] != '"') fail("Nom de champ attendu")
                val key = string()
                skipSpace()
                if (atEnd() || s[pos] != ':') fail("« : » attendu")
                pos++
                skipSpace()
                map[key] = value()
                skipSpace()
                if (atEnd()) fail("Objet non fermé")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {}
                    else -> fail("« , » ou « } » attendu")
                }
            }
        }

        fun array(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            while (true) {
                skipSpace()
                if (atEnd()) fail("Tableau non fermé")
                if (s[pos] == ']') {
                    pos++
                    return list
                }
                list += value()
                skipSpace()
                if (atEnd()) fail("Tableau non fermé")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {}
                    else -> fail("« , » ou « ] » attendu")
                }
            }
        }

        fun string(): String {
            pos++
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) fail("Chaîne non fermée")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) fail("Chaîne non fermée")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) fail("Échappement \\u incomplet")
                                val code = s.substring(pos, pos + 4).toIntOrNull(16) ?: fail("Échappement \\u invalide")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> sb.append(e)   // échappement inconnu : caractère gardé
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun number(): Double {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' || s[pos] == '+' || s[pos] == '-')) pos++
            return s.substring(start, pos).toDoubleOrNull() ?: fail("Nombre invalide")
        }
    }
}
