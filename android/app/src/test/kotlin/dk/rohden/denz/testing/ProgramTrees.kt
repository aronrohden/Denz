package dk.rohden.denz.testing

import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanOption
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind
import kotlin.random.Random

/** A phase with a day, a session, a block and a set, all named after [id]. */
fun plannedPhase(
    id: String,
    name: String? = id,
    length: PhaseLength = PhaseLength.Once,
    gapDays: Int = 0,
    days: Int = 1,
): Phase =
    Phase(
        id = id,
        name = name,
        length = length,
        gapDays = gapDays,
        days = (1..days).map { plannedDay("$id-d$it") },
    )

fun plannedDay(id: String): Day = Day(id, rest = false, sessions = listOf(plannedSession("$id-s")))

fun plannedSession(id: String) = Session(id, "Push", 420, listOf(plannedBlock("$id-b")))

private fun plannedBlock(id: String) =
    Block(
        id = id,
        exerciseId = "exercise",
        exercise = null,
        optionId = "option",
        effectiveOptionId = null,
        notes = "Slow",
        customised = true,
        sets =
            listOf(
                PlanSet("$id-w", SetKind.Known.WARMUP, 5, 20.0, null, null, null, null),
                PlanSet("$id-x", SetKind.Known.WORKING, 8, 60.0, 30.0, 100.0, 90.0, 90.0),
            ),
    )

fun plannedProgram(vararg phases: Phase): Program =
    Program("p", "Strength", Lifecycle.Known.DRAFT, null, null, phases.toList())

/** A program that keeps the invariants, with between one and five phases. */
fun generatedProgram(random: Random): Program {
    val count = random.nextInt(1, 6)
    val phases =
        (0 until count).map { index ->
            val forever = index == count - 1 && random.nextBoolean()
            plannedPhase(
                id = "phase$index",
                name = if (random.nextBoolean()) "Phase name $index" else null,
                length =
                    when {
                        forever -> PhaseLength.Forever
                        random.nextBoolean() -> PhaseLength.Repeat(random.nextInt(2, 100))
                        else -> PhaseLength.Once
                    },
                gapDays = if (forever) 0 else random.nextInt(0, 91),
                days = random.nextInt(1, 4),
            )
        }
    return plannedProgram(*phases.toTypedArray())
}

/** An exercise named [id] whose options are named after their ids. */
fun plannedExercise(
    id: String,
    cooldownSeconds: Double = 90.0,
    trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    options: List<String> = listOf("$id-option"),
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
): PlanExercise =
    PlanExercise(
        id = id,
        cooldownSeconds = cooldownSeconds,
        options = options.map { PlanOption(it, convention, ExerciseName("", it, it), incrementKg = 2.5) },
        trackingType = trackingType,
        name = ExerciseName("", id, id),
    )
