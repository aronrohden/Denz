package dk.rohden.denz.exercises.ui

import androidx.annotation.StringRes
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.WeightConvention.Known

@get:StringRes
internal val WeightConvention.labelResourceId: Int
    get() =
        when (this) {
            is WeightConvention.Unknown -> R.string.convention_unknown
            Known.TOTAL_INCL_BAR -> R.string.convention_total_incl_bar
            Known.PER_HAND -> R.string.convention_per_hand
            Known.SINGLE -> R.string.convention_single
            Known.STACK -> R.string.convention_stack
            Known.BODYWEIGHT -> R.string.convention_bodyweight
            Known.WEIGHTED -> R.string.convention_weighted
            Known.ASSISTED -> R.string.convention_assisted
        }

@get:StringRes
internal val Known.explanationResourceId: Int
    get() =
        when (this) {
            Known.TOTAL_INCL_BAR -> R.string.convention_total_incl_bar_explanation
            Known.PER_HAND -> R.string.convention_per_hand_explanation
            Known.SINGLE -> R.string.convention_single_explanation
            Known.STACK -> R.string.convention_stack_explanation
            Known.BODYWEIGHT -> R.string.convention_bodyweight_explanation
            Known.WEIGHTED -> R.string.convention_weighted_explanation
            Known.ASSISTED -> R.string.convention_assisted_explanation
        }
