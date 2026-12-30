package dk.rohden.denz.domain.schedule

import java.time.LocalDate

/** Selects the active phase from the projected schedule, not the editor's plan order. */
object CurrentPhaseRule {
    fun currentPhaseId(
        visiblePhases: List<SchedulePhase>,
        entries: List<ProjectionEntry>,
        today: LocalDate,
        hasPerformed: Boolean,
    ): String? {
        if (!hasPerformed) return visiblePhases.firstOrNull()?.id

        val sessions = entries.filterIsInstance<ProjectionEntry.Session>()
        val earliestMissed =
            sessions
                .filter { it.status == SessionStatus.MISSED }
                .minWithOrNull(compareBy({ it.date }, { it.planOrder }))
                ?.position
                ?.phaseId
        val currentGap =
            entries
                .filterIsInstance<ProjectionEntry.Rest>()
                .firstOrNull { it.date == today && it.key is GapKey }
                ?.key
                ?.let { (it as? GapKey)?.phaseId }
        val nextUnresolved =
            sessions
                .firstOrNull { it.status == SessionStatus.TODAY || it.status == SessionStatus.PLANNED }
                ?.position
                ?.phaseId
        val lastProjectedPhase =
            entries.asReversed().firstNotNullOfOrNull { entry ->
                when (entry) {
                    is ProjectionEntry.Session -> {
                        entry.position.phaseId
                    }

                    is ProjectionEntry.Rest -> {
                        when (val key = entry.key) {
                            is GapKey -> key.phaseId
                            is SlotKey -> key.phaseId
                            else -> null
                        }
                    }
                }
            }
        return earliestMissed ?: currentGap ?: nextUnresolved ?: lastProjectedPhase ?: visiblePhases.firstOrNull()?.id
    }
}
