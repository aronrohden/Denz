package dk.rohden.denz.domain.exercise

/** How an entered weight is read. The [code] is what is stored and synced. */
sealed interface WeightConvention {
    val code: String

    enum class Known(
        override val code: String,
    ) : WeightConvention {
        TOTAL_INCL_BAR("total_incl_bar"),
        PER_HAND("per_hand"),
        SINGLE("single"),
        STACK("stack"),
        BODYWEIGHT("bodyweight"),
        WEIGHTED("weighted"),
        ASSISTED("assisted"),
    }

    /** A code from another app version, kept as it is so that its meaning never changes. */
    data class Unknown(
        override val code: String,
    ) : WeightConvention

    companion object {
        fun fromCode(code: String): WeightConvention = Known.entries.firstOrNull { it.code == code } ?: Unknown(code)
    }
}
