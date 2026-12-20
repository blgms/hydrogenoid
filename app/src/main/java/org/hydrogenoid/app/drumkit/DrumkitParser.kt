package org.hydrogenoid.app.drumkit

import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lecteur de drumkit au format Hydrogen (drumkit.xml).
 *
 * Seuls les éléments utiles au moteur de lecture sont extraits : nom, auteur,
 * licence, et pour chaque instrument volume, panoramique (pan_L/pan_R), gain,
 * mute, sensibilité à la vélocité et couches de samples (layer) avec leurs
 * plages de vélocité.
 */
class DrumkitParser {

    fun parse(input: InputStream): Drumkit {
        val factory = DocumentBuilderFactory.newInstance()
        val document = factory.newDocumentBuilder().parse(input)
        val root = document.documentElement
        require(root.tagName == "drumkit_info") {
            "Racine inattendue : ${root.tagName} (drumkit_info attendu)"
        }

        val instruments = root.child("instrumentList")
            ?.children("instrument")
            ?.map { parseInstrument(it) }
            ?: emptyList()

        return Drumkit(
            name = root.childText("name", "Kit sans nom"),
            author = root.childText("author"),
            license = root.childText("license"),
            instruments = instruments,
        )
    }

    private fun parseInstrument(element: Element): DrumkitInstrument {
        val layers = element.children("instrumentComponent")
            .flatMap { component -> component.children("layer") }
            .map { layer ->
                DrumkitLayer(
                    filename = layer.childText("filename"),
                    minVelocity = layer.floatChild("min", 0f),
                    maxVelocity = layer.floatChild("max", 1f),
                    gain = layer.floatChild("gain", 1f),
                )
            }

        return DrumkitInstrument(
            id = element.childText("id", "0").toIntOrNull() ?: 0,
            name = element.childText("name", "Instrument"),
            volume = element.floatChild("volume", 1f),
            panL = element.floatChild("pan_L", 1f),
            panR = element.floatChild("pan_R", 1f),
            gain = element.floatChild("gain", 1f),
            isMuted = element.childText("isMuted", "false") == "true",
            applyVelocity = element.childText("applyVelocity", "true") != "false",
            layers = layers,
        )
    }

    /** Valeur flottante bornée aux nombres finis (NaN/Infinity remplacés). */
    private fun Element.floatChild(tag: String, default: Float): Float {
        val raw = childText(tag, default.toString()).toFloatOrNull() ?: default
        return if (raw.isFinite()) raw else default
    }

    private fun Element.child(tag: String): Element? =
        children(tag).firstOrNull()

    private fun Element.children(tag: String): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName == tag) result.add(node)
        }
        return result
    }

    private fun Element.childText(tag: String, default: String = ""): String =
        child(tag)?.textContent?.trim()?.ifEmpty { default } ?: default
}
