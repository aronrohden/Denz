package dk.rohden.denz.testing

import dk.rohden.denz.R
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.schedule.ui.ScheduleActionHandler
import dk.rohden.denz.schedule.ui.ScheduleActionReceipt
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate

/** Schedule actions that apply nothing and offer only what the test tells them to. */
internal class FakeScheduleActions : ScheduleActionHandler {
    override val undoPrompt = MutableStateFlow<UndoPrompt?>(null)
    private val programs = mutableMapOf<Long, String>()
    val dismissed = mutableListOf<Long>()
    val undone = mutableListOf<Long>()
    val intents = mutableListOf<ScheduleIntent>()
    var receipt: ScheduleActionReceipt? = null
    var undoWrite: Deferred<Boolean>? = null

    fun offer(
        id: Long,
        programId: String,
    ) {
        programs[id] = programId
        undoPrompt.value = UndoPrompt(id, R.string.schedule_applied_push, "")
    }

    override fun apply(
        projection: Projection,
        intent: ScheduleIntent,
        today: LocalDate,
    ): ScheduleActionReceipt? {
        intents += intent
        return receipt
    }

    override fun undo(promptId: Long): Deferred<Boolean>? {
        undone += promptId
        return undoWrite
    }

    override fun programOf(promptId: Long) = programs[promptId]

    override fun dismiss(promptId: Long) {
        dismissed += promptId
        if (undoPrompt.value?.id == promptId) undoPrompt.value = null
    }
}
