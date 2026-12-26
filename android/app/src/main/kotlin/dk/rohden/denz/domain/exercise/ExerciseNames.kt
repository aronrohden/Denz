package dk.rohden.denz.domain.exercise

import dk.rohden.denz.domain.exercise.WeightConvention.Known

/** The words a name can add, from the string resources. */
data class NameWords(
    val weighted: String,
    val assisted: String,
    /** In brackets, to tell apart two options that would otherwise get the same name. */
    val conventions: Map<Known, String>,
)

/** An equipment option as far as names are concerned. */
data class NamedOption(
    val id: String,
    val equipment: String,
    val showInName: Boolean,
    val convention: WeightConvention,
)

/**
 * A generated name: [setup] above [movement], or [full] on one line. A convention in brackets is part of [movement],
 * so that both forms end with it.
 */
data class ExerciseName(
    val setup: String,
    val movement: String,
    val full: String,
)

/** The only place that puts exercise names together. */
object ExerciseNames {
    /**
     * The name with [option] chosen, or of the exercise itself without one. [options] are the exercise's live options,
     * which decide whether the convention has to be named.
     */
    fun name(
        variations: List<String>,
        movement: String,
        trackingType: TrackingType,
        words: NameWords,
        option: NamedOption? = null,
        options: List<NamedOption> = emptyList(),
    ): ExerciseName {
        if (option == null) return exerciseName(variations, emptyList(), movement, emptyList())

        val before = beforeEquipment(option, trackingType, words)
        val named = before + listOfNotNull(option.equipment.takeIf { option.showInName })
        val setup = if (option.showInName || before.isNotEmpty()) named else listOf(option.equipment)
        val name = exerciseName(variations, setup, movement, named)
        val repeated =
            trackingType.recordsWeight &&
                options.any {
                    it.id != option.id &&
                        joined(variations + qualified(it, trackingType, words) + movement) == name.full
                }
        val label = words.conventions[option.convention]
        return if (repeated && label != null) {
            name.copy(movement = "${name.movement} ($label)", full = "${name.full} ($label)")
        } else {
            name
        }
    }

    private fun exerciseName(
        variations: List<String>,
        setup: List<String>,
        movement: String,
        named: List<String>,
    ) = ExerciseName(
        setup = joined(variations + setup),
        movement = movement.trim(),
        full = joined(variations + named + movement),
    )

    private fun beforeEquipment(
        option: NamedOption,
        trackingType: TrackingType,
        words: NameWords,
    ): List<String> =
        listOfNotNull(
            when (option.convention.takeIf { trackingType.recordsWeight }) {
                Known.WEIGHTED -> words.weighted
                Known.ASSISTED -> words.assisted
                else -> null
            },
        )

    private fun qualified(
        option: NamedOption,
        trackingType: TrackingType,
        words: NameWords,
    ) = beforeEquipment(option, trackingType, words) + listOfNotNull(option.equipment.takeIf { option.showInName })

    private fun joined(parts: List<String>) = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
}
