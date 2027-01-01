package dk.rohden.denz.summary.ui

internal enum class SummarySection {
    REVIEW_NOTE,

    /** While records are worked out again and no new PB is listed to show it with. */
    UPDATING,
    VICTORIES,
    NOTHING_LOGGED,
    WORKOUT_DONE,
    STATS,
    VOLUME,
    BODY_CARD,
}

/** What the summary shows and in which order. The only place that keeps it from ever being empty. */
internal object SummarySections {
    fun order(state: SummaryUiState): List<SummarySection> =
        listOfNotNull(
            SummarySection.REVIEW_NOTE.takeIf { state.skippedByAutoFinish != null },
            SummarySection.UPDATING.takeIf { state.updatingRecords != null && state.victories.isEmpty() },
        ) +
            body(state) +
            listOfNotNull(SummarySection.BODY_CARD.takeIf { state.bodyCardDue })

    // Victories lead, goal progress among them. Without any it leads with the volume, and without that with a
    // headline over the stats.
    private fun body(state: SummaryUiState): List<SummarySection> {
        val victories =
            SummarySection.VICTORIES.takeIf {
                state.victories.isNotEmpty() || state.achievements.isNotEmpty() || state.goals.isNotEmpty()
            }
        val volume = SummarySection.VOLUME.takeIf { state.volume != null || state.distanceM != null }
        return when {
            !state.stats.anyCompleted -> {
                listOfNotNull(SummarySection.NOTHING_LOGGED, victories, SummarySection.STATS)
            }

            victories != null -> {
                listOfNotNull(victories, SummarySection.STATS, volume)
            }

            volume != null -> {
                listOf(volume, SummarySection.STATS)
            }

            else -> {
                listOf(SummarySection.WORKOUT_DONE, SummarySection.STATS)
            }
        }
    }
}
