package dk.rohden.denz.home.ui

import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntents
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.schedule.ui.ScheduleActionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Resolves the missed sessions of a program, and takes back what was applied to the schedule. */
internal class HomeMissed(
    private val actions: ScheduleActionHandler,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<HomeUiState>,
    private val snapshot: () -> ScheduleSnapshot?,
) {
    /** The program and session whose push waits for the user's choice of scope. */
    private var pushing: Pair<String, OccurrenceKey>? = null

    fun push(
        programId: String,
        occurrence: OccurrenceKey,
    ) {
        val latest = snapshot() ?: return
        val projection = projection(programId) ?: return
        val scopes = ScheduleIntents.pushScopes(projection, occurrence, latest.today.date)
        if (scopes.size > 1) {
            pushing = programId to occurrence
            state.update { it.copy(pushScopes = scopes) }
        } else {
            scopes.singleOrNull()?.let { apply(programId, ScheduleIntent.Push(occurrence, it)) }
        }
    }

    fun pushWith(chosen: ScheduleScope) {
        val (programId, occurrence) = pushing ?: return
        dismissScopes()
        apply(programId, ScheduleIntent.Push(occurrence, chosen))
    }

    fun dismissScopes() {
        pushing = null
        state.update { it.copy(pushScopes = emptyList()) }
    }

    fun skip(programId: String) = apply(programId, ScheduleIntent.SkipPendingMissed)

    fun pickUpTheSlack(programId: String) = apply(programId, ScheduleIntent.PickUpTheSlack)

    fun undo(promptId: Long) {
        actions.undo(promptId)?.let(::reportFailure)
    }

    fun dismissUndo(promptId: Long) = actions.dismiss(promptId)

    private fun projection(programId: String): Projection? =
        snapshot()?.projections?.firstOrNull { it.programId == programId }

    private fun apply(
        programId: String,
        intent: ScheduleIntent,
    ) {
        val today = snapshot()?.today?.date ?: return
        val projection = projection(programId) ?: return
        actions.apply(projection, intent, today)?.let { reportFailure(it.completion) }
    }

    private fun reportFailure(write: Deferred<Boolean>) {
        scope.launch {
            if (!write.await()) state.update { it.copy(scheduleWriteFailed = true) }
        }
    }
}
