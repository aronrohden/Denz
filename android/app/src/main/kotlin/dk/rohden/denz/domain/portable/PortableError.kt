package dk.rohden.denz.domain.portable

/** Which rule of the format a file breaks. */
enum class InvalidCategory {
    STRUCTURE,
    LIMIT,
    REFERENCE,
    CODE,
    RANGE,
    TEXT,
}

/** Why a file is refused. Nothing in it comes from the file. */
sealed interface PortableError {
    data object CannotOpen : PortableError

    data object TooLarge : PortableError

    data object NotDenz : PortableError

    data object Damaged : PortableError

    data class Invalid(
        val category: InvalidCategory,
    ) : PortableError

    data object NewerVersion : PortableError

    data class UnsupportedUnit(
        val type: UnitType,
        /** The app imports the unit, but not to the place the user chose. */
        val atTarget: Boolean = false,
    ) : PortableError

    data object SaveFailed : PortableError

    /** An item the import was to reuse is gone since the preview. */
    data object ContentChanged : PortableError
}
