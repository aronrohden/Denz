package dk.rohden.denz.testing

/**
 * The active program "Strength": phase "Base" with the days "base-d1" (sessions "Push" and "Pull", "Push" with two
 * blocks of three sets of 8 at 60 kg) and "base-d2" (one session), and phase "Peak" with one day.
 */
fun MasterDataFixture.insertPlanned(lifecycle: String = "active") {
    insert(programRow("strength", "Strength", lifecycle).copy(creditName = "Coach Kim"))
    insertPhases(phaseRow("base", "strength", 0, "Base"), phaseRow("peak", "strength", 1, "Peak"))
    insertDays(
        dayRow("base-d1", "strength", "base", 0),
        dayRow("base-d2", "strength", "base", 1),
        dayRow("peak-d1", "strength", "peak", 0),
    )
    insertSessions(
        sessionRow("push", "strength", "base-d1", 0, "Push"),
        sessionRow("pull", "strength", "base-d1", 1, "Pull"),
        sessionRow("legs", "strength", "base-d2", 0, "Legs"),
        sessionRow("max", "strength", "peak-d1", 0, "Max"),
    )
    insertBlocks(
        blockRow("press", "strength", "push", "press-exercise", 0),
        blockRow("fly", "strength", "push", "fly-exercise", 1),
    )
    insertSets(
        *listOf("press", "fly")
            .flatMap { block -> List(3) { setRow("$block-$it", "strength", block, it) } }
            .toTypedArray(),
    )
}
