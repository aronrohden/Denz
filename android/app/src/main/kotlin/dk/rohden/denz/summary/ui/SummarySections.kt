package dk.rohden.denz.summary.ui

internal enum class SummarySection { REVIEW_NOTE, VICTORIES, NOTHING_LOGGED, WORKOUT_DONE, STATS, VOLUME }

/** What the summary shows and in which order. The only place that keeps it from ever being empty. */
internal object SummarySections {
    fun order(state: SummaryUiState): List<SummarySection> =
        listOfNotNull(SummarySection.REVIEW_NOTE.takeIf { state.skippedByAutoFinish != null }) + body(state)

    // Without victories it leads with the volume, and without that with a headline over the stats.
    private fun body(state: SummaryUiState): List<SummarySection> {
        val volume = SummarySection.VOLUME.takeIf { state.volume != null || state.distanceM != null }
        return when {
            state.victories.isNotEmpty() -> {
                listOfNotNull(SummarySection.VICTORIES, SummarySection.STATS, volume)
            }

            !state.stats.anyCompleted -> {
                listOf(SummarySection.NOTHING_LOGGED, SummarySection.STATS)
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
