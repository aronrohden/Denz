package dk.rohden.denz.domain.portable

/** What a file may hold. The rules for single values are those of `domain.exercise`. */
object Limits {
    const val FILE_BYTES = 1_048_576
    const val DEPTH = 16
    const val TOKEN_CHARS = 10_000
    const val AUTHOR_NAME_CODE_POINTS = 40
    const val ITEMS = 5_000
    const val MUSCLE_GROUPS = 200
    const val EQUIPMENT = 200
    const val VARIATIONS = 200
    const val EXERCISES = 1_000
    const val GYMS = 20
    const val VARIATIONS_PER_EXERCISE = 2
    const val MUSCLES_PER_EXERCISE = 3
    const val OPTIONS_PER_EXERCISE = 20
    const val SETS_PER_BLOCK = 50
    const val NOTES_CODE_POINTS = 1_000
    const val DEFAULT_KEY_LENGTH = 100
    val SET_REPS = 1..1_000
    val SET_DURATION_SECONDS = 1..86_400
    const val SET_MAX_WEIGHT_KG = 1_000.0
    const val MAX_RECOVERY_SECONDS = 604_800
    const val RECOVERY_STEP_SECONDS = 3_600
}
