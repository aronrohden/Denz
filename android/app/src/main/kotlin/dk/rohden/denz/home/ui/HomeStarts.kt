package dk.rohden.denz.home.ui

import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.schedule.ui.StartActionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Starts the session of a card, asking first what to do with the sessions that a start ahead passes over. */
internal class HomeStarts(
    private val schedule: HomeSchedule,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<HomeUiState>,
    private val snapshot: () -> ScheduleSnapshot?,
) {
    /** The session whose start waits for the user's choice. */
    private var choosing: OccurrenceKey? = null

    fun start(occurrence: OccurrenceKey) = start(occurrence, null)

    fun confirm(choice: StartAheadChoice) {
        val occurrence = choosing ?: return
        dismiss()
        start(occurrence, choice)
    }

    fun dismiss() {
        choosing = null
        state.update { it.copy(startAheadSheet = null) }
    }

    private fun start(
        occurrence: OccurrenceKey,
        choice: StartAheadChoice?,
    ) {
        if (state.value.starting || state.value.workoutLive != false) return
        val latest = snapshot()
        val projection = latest?.projections?.firstOrNull { it.run.id == occurrence.runId } ?: return
        state.update { it.copy(starting = true) }
        scope.launch {
            when (val result = schedule.start(projection, occurrence, latest.today.date, choice)) {
                is StartActionResult.Started -> {
                    state.update { it.copy(startedWorkoutId = result.workoutId) }
                }

                is StartActionResult.NeedsChoice -> {
                    choosing = occurrence
                    state.update { it.copy(starting = false, startAheadSheet = result.sheet) }
                }

                StartActionResult.Unavailable -> {
                    state.update { it.copy(starting = false) }
                }
            }
        }
    }
}
