package dk.rohden.denz.domain.units

/** What a charted value measures, in its canonical unit. */
enum class ValueKind {
    /** Kilograms. */
    WEIGHT,

    /** Kilograms, read with fewer decimals as it was never entered. */
    ESTIMATED_WEIGHT,
    REPS,

    /** Seconds. */
    DURATION,

    /** Metres. */
    DISTANCE,

    /** Seconds per metre, where lower is faster. */
    PACE,
}
