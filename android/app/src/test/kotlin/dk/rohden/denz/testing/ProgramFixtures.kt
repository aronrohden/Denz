package dk.rohden.denz.testing

/** A phase of [days] days, each with one empty session, in a stored program. */
fun MasterDataFixture.insertPhase(
    programId: String,
    id: String,
    position: Int,
    name: String?,
    days: Int = 1,
    lengthKind: String = "once",
    repeatCount: Int? = null,
    gapDays: Int = 0,
) {
    insertPhases(
        phaseRow(id, programId, position, name)
            .copy(lengthKind = lengthKind, repeatCount = repeatCount, gapDays = gapDays),
    )
    repeat(days) {
        insertDays(dayRow("$id-d$it", programId, id, it))
        insertSessions(sessionRow("$id-s$it", programId, "$id-d$it"))
    }
}

/** An active program with "Base" (7 days × 4, a week's break), "Build" (7 days × 3) and "Peak" (forever). */
fun MasterDataFixture.insertStrength() {
    insert(programRow("strength", "Strength", "active"))
    insertPhase("strength", "base", 0, "Base", days = 7, lengthKind = "repeat", repeatCount = 4, gapDays = 7)
    insertPhase("strength", "build", 1, "Build", days = 7, lengthKind = "repeat", repeatCount = 3)
    insertPhase("strength", "peak", 2, "Peak", days = 7, lengthKind = "forever")
}
