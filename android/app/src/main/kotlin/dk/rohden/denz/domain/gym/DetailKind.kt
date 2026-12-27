package dk.rohden.denz.domain.gym

import dk.rohden.denz.domain.exercise.WeightConvention

/** What a gym can say about an equipment type besides whether it has it. */
enum class DetailKind { BAR, RANGE, AVAILABILITY_ONLY }

fun detailKindOf(convention: WeightConvention): DetailKind =
    when (convention) {
        WeightConvention.Known.TOTAL_INCL_BAR -> {
            DetailKind.BAR
        }

        WeightConvention.Known.PER_HAND, WeightConvention.Known.SINGLE, WeightConvention.Known.STACK -> {
            DetailKind.RANGE
        }

        else -> {
            DetailKind.AVAILABILITY_ONLY
        }
    }
