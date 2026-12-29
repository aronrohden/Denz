package dk.rohden.denz.domain.recovery

/** The within-program conflict keys present after an edit but not before it. */
object NewConflicts {
    fun between(
        before: RecoveryReport,
        after: RecoveryReport,
    ): List<RecoveryConflict> {
        val existing =
            before.conflicts
                .asSequence()
                .filterNot { it.key.kind == ConflictKind.CROSS_PROGRAM }
                .map { it.key }
                .toHashSet()
        return after.conflicts
            .asSequence()
            .filterNot { it.key.kind == ConflictKind.CROSS_PROGRAM }
            .filterNot { it.key in existing }
            .distinctBy { it.key }
            .toList()
    }
}
