package dk.rohden.denz.testing

import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.portable.CreditV1
import dk.rohden.denz.domain.portable.ExerciseBlockV1
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.ProgramV3
import dk.rohden.denz.domain.portable.RoutineDayV3
import dk.rohden.denz.domain.portable.RoutineV3
import dk.rohden.denz.domain.portable.SessionV3
import dk.rohden.denz.domain.portable.SetV1
import dk.rohden.denz.portable.data.DEFAULT_CONTENT_VERSION
import dk.rohden.denz.portable.data.DefaultBundle

const val DEMO_PROGRAM = "Demo"
const val DEMO_CREDIT = "Denz team"
val DEMO_PROGRAM_ID = DefaultIds.of("program", "program.demo")

/**
 * The committed bundle with the program "Demo": the phase "Base", four times with two days between, of the day "Push"
 * at 07:00 and a rest day, and then the phase "Peak" of one day. "Push" holds a Chest Press with the dumbbells.
 */
fun PortableFileV3.withDemoProgram(): PortableFileV3 {
    fun exercise(slug: String) = exercises.single { it.defaultKey == "exercise.$slug" }

    val chest = exercise("chest_press")
    val perHand = chest.options.indexOfFirst { it.defaultKey == "option.chest_press.dumbbell.per_hand" }
    val working = SetV1("working", reps = 8, weightKg = 20.0)
    return copy(
        credit = CreditV1(DEMO_CREDIT),
        programs = listOf(ProgramV3("demo", DEMO_PROGRAM, listOf("base", "peak"), "program.demo")),
        routines =
            listOf(
                RoutineV3(
                    ref = "base",
                    name = "Base",
                    length = "repeat",
                    repeatCount = 4,
                    gapDays = 2,
                    days = listOf(RoutineDayV3(rest = false, listOf("push")), RoutineDayV3(rest = true)),
                ),
                RoutineV3("peak", "Peak", "once", null, 0, listOf(RoutineDayV3(rest = false, listOf("core")))),
            ),
        sessions =
            listOf(
                SessionV3("push", "Push", 420, listOf("press")),
                SessionV3("core", blocks = listOf("hold")),
            ),
        exerciseBlocks =
            listOf(
                ExerciseBlockV1(
                    ref = "press",
                    exercise = chest.ref,
                    option = perHand,
                    notes = "Slowly",
                    sets =
                        listOf(
                            SetV1("warmup", reps = 12, weightKg = 10.0),
                            working.copy(cooldownSeconds = 120),
                            working,
                        ),
                ),
                ExerciseBlockV1("hold", exercise("plank").ref, sets = listOf(SetV1("working", durationSeconds = 45))),
            ),
    )
}

fun demoBundle(
    version: Int = DEFAULT_CONTENT_VERSION,
    change: PortableFileV3.() -> PortableFileV3 = { this },
): DefaultBundle = defaultBundle(version) { withDemoProgram().change() }
