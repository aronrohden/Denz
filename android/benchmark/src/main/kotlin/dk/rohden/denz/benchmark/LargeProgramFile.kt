package dk.rohden.denz.benchmark

private const val PHASES = 3
private const val DAYS = 7
private const val SESSIONS = 3
private const val BLOCKS = 10
private const val SETS = 6

const val LARGE_PROGRAM = "Large program"

/** The default chest press on a barbell, as "x1", in the form both seeded kinds of program use it. */
internal const val CHEST_PRESS =
    """"muscleGroups":[{"ref":"m1","defaultKey":"muscle.chest","name":"Chest","recoverySeconds":172800}],
        "equipment":[{"ref":"q1","defaultKey":"equipment.barbell","name":"Barbell",
          "defaultConvention":"total_incl_bar","defaultIncrementKg":2.5,"showInName":true}],
        "exercises":[{"ref":"x1","defaultKey":"exercise.chest_press","movement":"Chest Press","variations":[],
          "trackingType":"reps_weight","muscles":["m1"],"cooldownSeconds":90,"options":[{"equipment":"q1",
          "convention":"total_incl_bar","defaultKey":"option.chest_press.barbell.total_incl_bar"}]}]"""

/**
 * The reference large program of the program editor's design as a Denz file: 3 phases of 7 days with 3 sessions of
 * 10 blocks of 6 sets, all of one default exercise. The sessions are named after their place, as in "P1 D1 S1".
 */
fun largeProgramFile(): String {
    val blocks = mutableListOf<String>()
    val sessions = mutableListOf<String>()
    val routines =
        (1..PHASES).map { phase ->
            val days =
                (1..DAYS).map { day ->
                    val daySessions =
                        (1..SESSIONS).map { session ->
                            val sessionBlocks =
                                List(BLOCKS) {
                                    val ref = "b${blocks.size}"
                                    blocks += block(ref)
                                    ref
                                }
                            val ref = "s${sessions.size}"
                            sessions +=
                                """{"ref":"$ref","name":"P$phase D$day S$session","blocks":${refs(sessionBlocks)}}"""
                            ref
                        }
                    """{"rest":false,"sessions":${refs(daySessions)}}"""
                }
            """{"ref":"r$phase","length":"once","gapDays":0,"days":[${days.joinToString(",")}]}"""
        }
    return """
        {"format":"denz.share","schemaVersion":3,"root":{"type":"program","ref":"p1"},
        $CHEST_PRESS,
        "exerciseBlocks":[${blocks.joinToString(",")}],
        "programs":[{"ref":"p1","name":"$LARGE_PROGRAM","phases":${refs((1..PHASES).map { "r$it" })}}],
        "routines":[${routines.joinToString(",")}],
        "sessions":[${sessions.joinToString(",")}]}
        """.trimIndent()
}

internal fun block(ref: String): String {
    val sets = List(SETS) { """{"kind":"working","reps":8,"weightKg":60.0}""" }.joinToString(",")
    return """{"ref":"$ref","exercise":"x1","option":0,"sets":[$sets]}"""
}

private fun refs(refs: List<String>): String = refs.joinToString(",", "[", "]") { "\"$it\"" }
