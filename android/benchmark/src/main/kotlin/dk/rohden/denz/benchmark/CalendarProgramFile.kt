package dk.rohden.denz.benchmark

private const val FILE_PREFIX = "calendar-program-"
private const val FILE_SUFFIX = ".denz.json"
private const val WEEK = 7
private const val SESSIONS_PER_WEEK = 3
private const val BLOCKS_PER_SESSION = 4

const val CALENDAR_PROGRAMS = 3

fun calendarProgram(number: Int) = "Calendar program $number"

fun calendarProgramFileName(number: Int) = "$FILE_PREFIX$number$FILE_SUFFIX"

/** The number of the calendar program that a file name asks for, or null when it asks for something else. */
fun calendarProgramNumber(fileName: String?): Int? =
    fileName
        ?.takeIf { it.startsWith(FILE_PREFIX) }
        ?.removeSurrounding(FILE_PREFIX, FILE_SUFFIX)
        ?.toIntOrNull()

/** A week with a session on every other of its first days, repeated forever so that every month has sessions. */
fun calendarProgramFile(number: Int): String {
    val days =
        (0 until WEEK).joinToString(",") { day ->
            val session = day / 2 + 1
            if (day % 2 == 0 && session <= SESSIONS_PER_WEEK) {
                """{"rest":false,"sessions":["s$session"]}"""
            } else {
                """{"rest":true,"sessions":[]}"""
            }
        }
    val sessions =
        (1..SESSIONS_PER_WEEK).joinToString(",") { session ->
            val blocks = (1..BLOCKS_PER_SESSION).joinToString(",") { "\"${blockRef(session, it)}\"" }
            """{"ref":"s$session","name":"Session $session","blocks":[$blocks]}"""
        }
    val blocks =
        (1..SESSIONS_PER_WEEK)
            .flatMap { session -> (1..BLOCKS_PER_SESSION).map { block(blockRef(session, it)) } }
            .joinToString(",")
    return """
        {"format":"denz.share","schemaVersion":3,"root":{"type":"program","ref":"p1"},
        $CHEST_PRESS,
        "exerciseBlocks":[$blocks],
        "programs":[{"ref":"p1","name":"${calendarProgram(number)}","phases":["r1"]}],
        "routines":[{"ref":"r1","length":"forever","gapDays":0,"days":[$days]}],
        "sessions":[$sessions]}
        """.trimIndent()
}

private fun blockRef(
    session: Int,
    block: Int,
) = "b$session-$block"
