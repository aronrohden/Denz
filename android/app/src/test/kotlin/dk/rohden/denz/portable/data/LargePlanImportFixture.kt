package dk.rohden.denz.portable.data

import dk.rohden.denz.domain.portable.ProgramV3
import dk.rohden.denz.domain.portable.RoutineDayV3
import dk.rohden.denz.domain.portable.RoutineV3
import dk.rohden.denz.domain.portable.SessionV3
import dk.rohden.denz.domain.portable.formatReaders
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** The plan of the reference large program, 630 blocks, through the real handlers. */
internal fun MasterDataFixture.planLargeProgram(): ImportPlan {
    val shared = formatReaders.getValue(3)(portableResource("v3/program.denz.json"))
    val block = shared.exerciseBlocks[0]
    val sets = List(6) { block.sets.last() }
    val file =
        shared.copy(
            exercises = listOf(shared.exercises[0]),
            exerciseBlocks = List(630) { block.copy(ref = "b$it", sets = sets) },
            sessions = List(63) { s -> SessionV3("s$s", blocks = List(10) { "b${s * 10 + it}" }) },
            routines =
                List(3) { phase ->
                    RoutineV3(
                        "r$phase",
                        length = "once",
                        gapDays = 0,
                        days = List(7) { day -> RoutineDayV3(false, List(3) { "s${(phase * 7 + day) * 3 + it}" }) },
                    )
                },
            programs = listOf(ProgramV3("p1", "Large", listOf("r0", "r1", "r2"))),
        )
    return runBlocking(Dispatchers.IO) { importing.planner.plan(accepted(file)) }
}
