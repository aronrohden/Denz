package dk.rohden.denz.portable.ui

import dk.rohden.denz.R
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType

internal fun PortableError.message(): Int =
    when (this) {
        PortableError.CannotOpen -> R.string.import_cannot_open
        PortableError.TooLarge -> R.string.import_too_large
        PortableError.NotDenz -> R.string.import_not_denz
        PortableError.Damaged -> R.string.import_damaged
        PortableError.NewerVersion -> R.string.import_newer_version
        is PortableError.Invalid -> category.message()
        is PortableError.UnsupportedUnit -> if (atTarget) R.string.import_cannot_add_here else type.unsupportedMessage()
        PortableError.SaveFailed -> R.string.import_save_failed
        PortableError.ContentChanged -> R.string.import_content_changed
    }

private fun InvalidCategory.message(): Int =
    when (this) {
        InvalidCategory.STRUCTURE -> R.string.import_invalid_structure
        InvalidCategory.LIMIT -> R.string.import_too_large
        InvalidCategory.REFERENCE -> R.string.import_invalid_reference
        InvalidCategory.CODE -> R.string.import_invalid_code
        InvalidCategory.RANGE -> R.string.import_invalid_range
        InvalidCategory.TEXT -> R.string.import_invalid_text
    }

private fun UnitType.unsupportedMessage(): Int =
    when (this) {
        UnitType.EXERCISE -> R.string.import_unsupported_exercise
        UnitType.EXERCISE_BLOCK -> R.string.import_unsupported_exercise_block
        UnitType.SESSION -> R.string.import_unsupported_session
        UnitType.ROUTINE -> R.string.import_unsupported_routine
        UnitType.PROGRAM -> R.string.import_unsupported_program
        UnitType.GYM -> R.string.import_unsupported_gym
    }
