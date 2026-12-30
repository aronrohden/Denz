package dk.rohden.denz.data.schedule

import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.MAX_SCHEDULE_ITERATION_INDEX
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import java.time.LocalDate

internal fun ScheduleDecisionEntity.toDecisionOrNull(): Decision? {
    val day = safeDate(decidedDay) ?: return null
    return when (kind) {
        "move_day" -> moveDay(day)
        "move_session" -> moveSession(day)
        "skip_session" -> skipSession(day)
        "end_phase" -> endPhase(day)
        "skip_phase" -> skipPhase(day)
        "repeat_phase" -> repeatPhase(day)
        "start_ahead" -> startAhead(day)
        else -> Decision.Unknown(id, createdAt, kind, day)
    }
}

private fun ScheduleDecisionEntity.moveDay(day: LocalDate): Decision =
    slotOrNull(phaseId, iteration, dayId)?.let { slot ->
        targetDay?.let(::safeDate)?.let { target -> Decision.MoveDay(id, createdAt, slot, target, day) }
    } ?: Decision.Unknown(id, createdAt, kind, day)

private fun ScheduleDecisionEntity.moveSession(day: LocalDate): Decision =
    occurrenceOrNull()?.let { occurrence ->
        targetDay?.let(::safeDate)?.let { target -> Decision.MoveSession(id, createdAt, occurrence, target, day) }
    } ?: Decision.Unknown(id, createdAt, kind, day)

private fun ScheduleDecisionEntity.skipSession(day: LocalDate): Decision {
    val occurrence = occurrenceOrNull()
    val target = targetDay?.let(::safeDate)
    return if (occurrence == null || (targetDay != null && target == null)) {
        Decision.Unknown(id, createdAt, kind, day)
    } else {
        Decision.SkipSession(id, createdAt, occurrence, day, target)
    }
}

private fun ScheduleDecisionEntity.endPhase(day: LocalDate): Decision =
    slotOrNull(phaseId, iteration, dayId)?.let { Decision.EndPhase(id, createdAt, it, day) }
        ?: Decision.Unknown(id, createdAt, kind, day)

private fun ScheduleDecisionEntity.skipPhase(day: LocalDate): Decision =
    phaseId?.let { Decision.SkipPhase(id, createdAt, it, day) } ?: Decision.Unknown(id, createdAt, kind, day)

private fun ScheduleDecisionEntity.repeatPhase(day: LocalDate): Decision =
    phaseId?.let { Decision.RepeatPhase(id, createdAt, it, day) } ?: Decision.Unknown(id, createdAt, kind, day)

private fun ScheduleDecisionEntity.startAhead(day: LocalDate): Decision =
    slotOrNull(beforePhaseId, beforeIteration, beforeDayId)?.let { before ->
        slotOrNull(phaseId, iteration, dayId)?.let { targetSlot ->
            targetDay?.let(::safeDate)?.let { target ->
                Decision.StartAhead(id, createdAt, targetSlot, before, target, day)
            }
        }
    } ?: Decision.Unknown(id, createdAt, kind, day)

private fun ScheduleDecisionEntity.slotOrNull(
    phase: String?,
    index: Int?,
    day: String?,
): SlotKey? =
    phase?.let { phaseId ->
        index?.takeIf { it in 0..MAX_SCHEDULE_ITERATION_INDEX }?.let { iteration ->
            day?.let { dayId -> SlotKey(phaseId, iteration, dayId) }
        }
    }

private fun ScheduleDecisionEntity.occurrenceOrNull(): OccurrenceKey? =
    slotOrNull(phaseId, iteration, dayId)?.let { slot ->
        sessionId?.let { OccurrenceKey(runId, slot, it) }
    }

private fun safeDate(epochDay: Long): LocalDate? =
    epochDay.takeIf { it in MIN_EPOCH_DAY..MAX_EPOCH_DAY }?.let { runCatching { LocalDate.ofEpochDay(it) }.getOrNull() }

private const val MIN_EPOCH_DAY = 0L
private const val MAX_EPOCH_DAY = 2_932_896L
