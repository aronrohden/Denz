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

/**
 * The names that a movement is compared with, folded once. [variations] and [equipment] are the names of every
 * variation and equipment type that is not deleted.
 */
class HintCandidates(
    others: List<HintedExercise>,
    variations: List<String>,
    equipment: List<String>,
) {
    private val others = others.map(::Compared)
    private val variations = variations.map(::Start)
    private val equipment = equipment.map(::Start)

    fun hints(
        movement: String,
        variationIds: Set<String>,
    ): List<NamingHint> {
        val compared = movement.compared()
        if (compared.isEmpty()) return emptyList()

        val alike = others.filter { it.variationIds == variationIds }
        val knownAs =
            alike.firstNotNullOfOrNull { other ->
                other.alternateNames
                    .firstOrNull { it.second == compared }
                    ?.let { NamingHint.KnownAs(other.name, it.first) }
            }
        val forms = listOf(movement.words(" "), movement.words(""))
        return listOfNotNull(
            NamingHint.SameName.takeIf { alike.any { it.movement == compared } },
            knownAs,
            variations.startOf(forms)?.let(NamingHint::StartsWithVariation),
            equipment.startOf(forms)?.let(NamingHint::StartsWithEquipment),
        )
    }

    private class Compared(
        exercise: HintedExercise,
    ) {
        val name = exercise.name
        val variationIds = exercise.variationIds
        val movement = exercise.movement.compared()
        val alternateNames = exercise.alternateNames.map { it to it.compared() }
    }

    private class Start(
        val name: String,
    ) {
        val forms = listOf(name.words(" "), name.words(""))
    }

    // The longest of these names that the movement starts with, in whole words.
    private fun List<Start>.startOf(movement: List<List<String>>): String? =
        filter { start ->
            start.forms.any { words ->
                words.isNotEmpty() && movement.any { it.size >= words.size && it.subList(0, words.size) == words }
            }
        }.maxByOrNull { it.name.length }
            ?.name
            ?.cutForDisplay(NAME_MAX_CODE_POINTS)
}

// Folded as for search, with spaces and hyphens making no difference.
private fun String.compared(): String = folded().replace(wordBreaks, "")

private fun String.words(hyphenAs: String): List<String> =
    folded().replace(hyphens, hyphenAs).split(wordBreaks).filter { it.isNotEmpty() }
