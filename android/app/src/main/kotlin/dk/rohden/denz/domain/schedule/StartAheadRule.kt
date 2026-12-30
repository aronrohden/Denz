package dk.rohden.denz.domain.schedule

/** Decides whether starting a projected session needs a choice about earlier upcoming sessions. */
object StartAheadRule {
    sealed interface Result {
        data object Unavailable : Result

        data class Allowed(
            val target: ProjectionEntry.Session,
            /** The first upcoming slot the target is placed before, or null when it is already next. */
            val before: ProjectionEntry.Session?,
            /** Unresolved today/future sessions between the next session and the target. */
            val skippedOver: List<ProjectionEntry.Session>,
        ) : Result {
            val needsChoice: Boolean get() = before != null
        }
    }

    fun evaluate(
        projection: Projection,
        occurrence: OccurrenceKey,
    ): Result {
        val sessions = projection.sessions
        val targetIndex = sessions.indexOfFirst { it.occurrence == occurrence }
        val target = sessions.getOrNull(targetIndex)
        val nextIndex = sessions.indexOfFirst { it.status == SessionStatus.TODAY || it.status == SessionStatus.PLANNED }
        val candidate = target?.takeIf { it.isStartAheadCandidate(targetIndex, nextIndex) } ?: return Result.Unavailable
        val skippedOver =
            sessions
                .subList(nextIndex, targetIndex)
                .filter { it.status == SessionStatus.TODAY || it.status == SessionStatus.PLANNED }
        val before = skippedOver.firstOrNull { it.occurrence.slot != candidate.occurrence.slot }
        return Result.Allowed(candidate, before, if (before == null) emptyList() else skippedOver)
    }

    private fun ProjectionEntry.Session.isStartAheadCandidate(
        targetIndex: Int,
        nextIndex: Int,
    ) = (status == SessionStatus.TODAY || status == SessionStatus.PLANNED) && nextIndex >= 0 && targetIndex >= nextIndex
}
