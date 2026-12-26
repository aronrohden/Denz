package dk.rohden.denz.domain.exercise

/** Why a movement is likely misnamed. It is stored all the same. */
sealed interface NamingHint {
    /** Another exercise has the same movement and variations. */
    data object SameName : NamingHint

    /** The movement is an alternate name of [exercise], which has the same variations. */
    data class KnownAs(
        val exercise: String,
        val alternateName: String,
    ) : NamingHint

    data class StartsWithVariation(
        val variation: String,
    ) : NamingHint

    data class StartsWithEquipment(
        val equipment: String,
    ) : NamingHint
}

/** Another exercise, as far as the hints are concerned. */
data class HintedExercise(
    val name: String,
    val movement: String,
    val variationIds: Set<String>,
    val alternateNames: List<String>,
)

/** [variations] and [equipment] are the names of every variation and equipment type that is not deleted. */
fun namingHints(
    movement: String,
    variationIds: Set<String>,
    others: List<HintedExercise>,
    variations: List<String>,
    equipment: List<String>,
): List<NamingHint> {
    val compared = movement.compared()
    if (compared.isEmpty()) return emptyList()

    val alike = others.filter { it.variationIds == variationIds }
    val knownAs =
        alike.firstNotNullOfOrNull { other ->
            other.alternateNames
                .firstOrNull { it.compared() == compared }
                ?.let { NamingHint.KnownAs(other.name, it) }
        }
    return listOfNotNull(
        NamingHint.SameName.takeIf { alike.any { it.movement.compared() == compared } },
        knownAs,
        variations.startOf(movement)?.let(NamingHint::StartsWithVariation),
        equipment.startOf(movement)?.let(NamingHint::StartsWithEquipment),
    )
}

// Folded as for search, with spaces and hyphens making no difference.
private fun String.compared(): String = folded().replace(wordBreaks, "")

private fun String.words(hyphenAs: String): List<String> =
    folded().replace(hyphens, hyphenAs).split(wordBreaks).filter { it.isNotEmpty() }

/** The longest of these names that the movement starts with, in whole words. */
private fun List<String>.startOf(movement: String): String? {
    val forms = listOf(movement.words(" "), movement.words(""))
    return filter { name ->
        listOf(name.words(" "), name.words("")).any { words ->
            words.isNotEmpty() && forms.any { it.size >= words.size && it.subList(0, words.size) == words }
        }
    }.maxByOrNull { it.length }
}
