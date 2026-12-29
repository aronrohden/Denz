package dk.rohden.denz.domain.schedule

import java.time.Instant
import java.time.LocalDate

/** Turns an available user action into immutable decisions and their exact inverse. */
object ScheduleIntents {
    fun pushScopes(
        projection: Projection,
        occurrence: OccurrenceKey,
        today: LocalDate,
    ): List<ScheduleScope> =
        projection.sessions
            .firstOrNull { it.occurrence == occurrence }
            ?.takeIf { ScheduleIntentRules.canPush(it, projection, today) }
            ?.let { it.availableScopes(projection) }
            .orEmpty()

    fun skipScopes(
        projection: Projection,
        occurrence: OccurrenceKey,
    ): List<ScheduleScope> =
        projection.sessions
            .firstOrNull { it.occurrence == occurrence }
            ?.takeIf { ScheduleIntentRules.isUnresolved(it) }
            ?.let { it.availableScopes(projection) }
            .orEmpty()

    fun plan(
        projection: Projection,
        intent: ScheduleIntent,
        today: LocalDate,
        createdAt: Instant,
        newId: () -> String,
    ): ScheduleIntentPlan? {
        val decisions = intent.decisions(projection, today, createdAt, newId) ?: return null
        val inverseIds = decisions.mapTo(mutableSetOf(), Decision::id)
        val completesRun = projection.completesRun(decisions)
        return ScheduleIntentPlan(
            decisions = decisions,
            inverse = ScheduleInverse(inverseIds, restoreActiveProgram = completesRun),
            completesRun = completesRun,
        )
    }

    private fun ScheduleIntent.decisions(
        projection: Projection,
        today: LocalDate,
        createdAt: Instant,
        newId: () -> String,
    ): List<Decision>? =
        when (this) {
            is ScheduleIntent.Push -> projection.pushDecisions(this, today, createdAt, newId)
            is ScheduleIntent.Skip -> projection.skipDecisions(this, today, createdAt, newId)
            ScheduleIntent.SkipPendingMissed -> projection.skipPendingMissed(createdAt, today, newId)
            ScheduleIntent.PickUpTheSlack -> projection.pickUpSlack(today, createdAt, newId)
        }

    private fun Projection.pushDecisions(
        intent: ScheduleIntent.Push,
        today: LocalDate,
        createdAt: Instant,
        newId: () -> String,
    ): List<Decision>? =
        sessions
            .firstOrNull { it.occurrence == intent.occurrence }
            ?.takeIf { ScheduleIntentRules.canPush(it, this, today) }
            ?.let { target ->
                val targetDay = target.date.plusDays(1)
                listOf(
                    when (intent.scope) {
                        ScheduleScope.SESSION -> {
                            Decision.MoveSession(newId(), createdAt, target.occurrence, targetDay, today)
                        }

                        ScheduleScope.DAY -> {
                            Decision.MoveDay(newId(), createdAt, target.occurrence.slot, targetDay, today)
                        }
                    },
                )
            }

    private fun Projection.skipDecisions(
        intent: ScheduleIntent.Skip,
        today: LocalDate,
        createdAt: Instant,
        newId: () -> String,
    ): List<Decision>? =
        sessions
            .firstOrNull { it.occurrence == intent.occurrence }
            ?.takeIf { ScheduleIntentRules.isUnresolved(it) }
            ?.let { target ->
                val occurrences =
                    when (intent.scope) {
                        ScheduleScope.SESSION -> {
                            listOf(target.occurrence)
                        }

                        ScheduleScope.DAY -> {
                            sessions
                                .filter {
                                    it.occurrence.slot == target.occurrence.slot &&
                                        ScheduleIntentRules.isUnresolved(it)
                                }.map { it.occurrence }
                        }
                    }
                occurrences.map { ScheduleIntentRules.skipDecision(it, createdAt, today, newId) }
            }

    private fun Projection.skipPendingMissed(
        createdAt: Instant,
        today: LocalDate,
        newId: () -> String,
    ): List<Decision>? =
        pendingMissed
            .map { ScheduleIntentRules.skipDecision(it.occurrence, createdAt, today, newId) }
            .takeIf { it.isNotEmpty() }

    private fun Projection.pickUpSlack(
        today: LocalDate,
        createdAt: Instant,
        newId: () -> String,
    ): List<Decision>? =
        pendingMissed.firstOrNull()?.let { earliest ->
            listOf(Decision.MoveDay(newId(), createdAt, earliest.occurrence.slot, today, today))
        }

    private fun Projection.completesRun(decisions: List<Decision>): Boolean =
        endDate != null &&
            sessions.all { session ->
                session.status == SessionStatus.DONE || session.status == SessionStatus.SKIPPED ||
                    decisions.any { it is Decision.SkipSession && it.occurrence == session.occurrence }
            }

    private fun ProjectionEntry.Session.availableScopes(projection: Projection): List<ScheduleScope> =
        if (projection.sessions.count { it.occurrence.slot == occurrence.slot } > 1) {
            listOf(ScheduleScope.SESSION, ScheduleScope.DAY)
        } else {
            listOf(ScheduleScope.SESSION)
        }
}
