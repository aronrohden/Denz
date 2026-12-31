package dk.rohden.denz.schedule.ui

import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.domain.schedule.StartAheadRule
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import javax.inject.Inject

data class StartAheadSessionModel(
    val name: String?,
    val date: LocalDate,
    val number: Int = 1,
)

data class StartAheadSheetModel(
    val targetName: String?,
    val skippedOver: List<StartAheadSessionModel>,
    val targetNumber: Int = 1,
)

sealed interface StartActionResult {
    data class Started(
        val workoutId: String,
    ) : StartActionResult

    data object Unavailable : StartActionResult

    data class NeedsChoice(
        val sheet: StartAheadSheetModel,
    ) : StartActionResult
}

/** Shared entry point for starting a projected occurrence, with schedule choices stored before the workout begins. */
class StartActions
    @Inject
    constructor(
        private val workoutLogging: WorkoutLoggingBridge,
        private val scheduleActions: ScheduleActions,
    ) {
        suspend fun start(
            projection: Projection,
            occurrence: OccurrenceKey,
            today: LocalDate,
            choice: StartAheadChoice? = null,
        ): StartActionResult =
            if (!workoutLogging.canStart || workoutLogging.activeWorkout.first()) {
                StartActionResult.Unavailable
            } else {
                startEligible(projection, occurrence, today, choice)
            }

        private suspend fun startEligible(
            projection: Projection,
            occurrence: OccurrenceKey,
            today: LocalDate,
            choice: StartAheadChoice?,
        ): StartActionResult {
            val rule = StartAheadRule.evaluate(projection, occurrence) as? StartAheadRule.Result.Allowed
            return when {
                rule == null -> {
                    StartActionResult.Unavailable
                }

                rule.needsChoice && choice == null -> {
                    rule.choiceSheet()
                }

                !storeChoiceIfNeeded(projection, occurrence, today, rule, choice) -> {
                    StartActionResult.Unavailable
                }

                else -> {
                    workoutLogging.start(occurrence)?.let(StartActionResult::Started) ?: StartActionResult.Unavailable
                }
            }
        }

        private suspend fun storeChoiceIfNeeded(
            projection: Projection,
            occurrence: OccurrenceKey,
            today: LocalDate,
            rule: StartAheadRule.Result.Allowed,
            choice: StartAheadChoice?,
        ): Boolean =
            if (!rule.needsChoice) {
                true
            } else {
                choice?.let { selected ->
                    scheduleActions
                        .apply(projection, ScheduleIntent.StartAhead(occurrence, selected), today)
                        ?.completion
                        ?.await()
                } ?: false
            }

        private fun StartAheadRule.Result.Allowed.choiceSheet() =
            StartActionResult.NeedsChoice(
                StartAheadSheetModel(
                    targetName = target.name,
                    skippedOver = skippedOver.map { StartAheadSessionModel(it.name, it.date, it.sessionNumber) },
                    targetNumber = target.sessionNumber,
                ),
            )
    }
