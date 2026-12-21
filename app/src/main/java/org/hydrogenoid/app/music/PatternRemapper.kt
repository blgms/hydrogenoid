package org.hydrogenoid.app.music

/** Remappage des patterns lors d'un changement de kit. */
object PatternRemapper {

    /**
     * Recrée les patterns pour une nouvelle liste d'instruments en conservant
     * signature, longueur et notes. Les notes sont remappées par NOM
     * d'instrument : réimporter le même kit (ou une variante) retrouve ses
     * patterns ; les instruments sans correspondant perdent leurs notes.
     *
     * Les listes d'instruments sont des paires (id, nom).
     */
    fun remap(
        oldPatterns: Array<Pattern>,
        oldInstruments: List<Pair<Int, String>>,
        newInstruments: List<Pair<Int, String>>,
    ): Array<Pattern> {
        val newIndexByName = HashMap<String, Int>()
        newInstruments.forEachIndexed { index, (_, name) -> newIndexByName[name] = index }

        return Array(oldPatterns.size) { patternIndex ->
            val old = oldPatterns[patternIndex]
            val new = Pattern(newInstruments.map { it.first })
            new.setTimeSignature(old.numerator, old.denominator, old.bars)
            old.forEachNote { step, oldIndex, velocity ->
                val oldName = oldInstruments.getOrNull(oldIndex)?.second
                    ?: return@forEachNote
                val newIndex = newIndexByName[oldName] ?: return@forEachNote
                if (step < new.totalSteps) {
                    new.setVelocity(step, newIndex, velocity)
                }
            }
            new
        }
    }
}
