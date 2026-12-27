package dk.rohden.denz.testing

import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId

/**
 * "My split": the phase "Base", four times with two days between, of the day "Push" at 07:00 and a rest day. "Push"
 * holds the default Chest Press with the dumbbells, a Plank and an archived exercise of the user's own.
 */
fun MasterDataFixture.insertSplit(creditName: String? = null) {
    addChestExercise("own", "Cable Squeeze", "cable")
    update(checkNotNull(exerciseRow("own")).copy(archived = true))
    insert(programRow("split", "My split", "active").copy(creditName = creditName))
    insertPhases(
        phaseRow("base", "split", name = "Base").copy(lengthKind = "repeat", repeatCount = 4, gapDays = 2),
    )
    insertDays(dayRow("monday", "split", "base"), dayRow("sunday", "split", "base", 1, rest = true))
    insertSessions(sessionRow("push", "split", "monday", name = "Push").copy(timeOfDayMinutes = 420))
    insertBlocks(
        blockRow("chest", "split", "push", exerciseId("chest_press"))
            .copy(optionId = optionId("chest_press", "dumbbell", "per_hand"), notes = "Slowly"),
        blockRow("plank", "split", "push", exerciseId("plank"), 1),
        blockRow("squeeze", "split", "push", "own", 2),
    )
    insertSets(
        setRow("warmup", "split", "chest").copy(kind = "warmup", reps = 12, weightKg = 10.0),
        setRow("first", "split", "chest", 1).copy(cooldownSeconds = 120.0),
        setRow("second", "split", "chest", 2),
        setRow("hold", "split", "plank").copy(reps = null, weightKg = null, durationSeconds = 45.0),
        setRow("third", "split", "squeeze"),
    )
}
