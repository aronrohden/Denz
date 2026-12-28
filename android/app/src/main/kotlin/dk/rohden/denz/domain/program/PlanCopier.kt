package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.ignoringCase

private const val COPY_SUFFIX = " (copy)"

/** Copies a part of a plan with everything in it under new ids. */
object PlanCopier {
    fun copy(
        phase: Phase,
        newId: () -> String,
    ): Phase = phase.copy(id = newId(), days = phase.days.map { copy(it, newId) })

    fun copy(
        day: Day,
        newId: () -> String,
    ): Day = day.copy(id = newId(), sessions = day.sessions.map { copy(it, newId) })

    fun copy(
        session: Session,
        newId: () -> String,
    ): Session = session.copy(id = newId(), blocks = session.blocks.map { copy(it, newId) })

    fun copy(
        block: Block,
        newId: () -> String,
    ): Block = block.copy(id = newId(), sets = block.sets.map { it.copy(id = newId()) })

    /** The name of a copied phase or program. Null stays null, which shows the copy's own number. */
    fun copyName(
        name: String?,
        maxCodePoints: Int,
    ): String? {
        if (name == null) return null
        return name.cut(maxCodePoints - COPY_SUFFIX.length).trimEnd() + COPY_SUFFIX
    }

    /** The name of a copy of a default program: [name] with the first number from 2 that no [taken] name has. */
    fun numberedName(
        name: String,
        maxCodePoints: Int,
        taken: Collection<String>,
    ): String {
        val used = taken.mapTo(mutableSetOf()) { it.trim().ignoringCase() }
        return generateSequence(2) { it + 1 }
            .map {
                val suffix = " ($it)"
                name.cut(maxCodePoints - suffix.length).trim() + suffix
            }.first { it.ignoringCase() !in used }
    }

    private fun String.cut(codePoints: Int): String =
        if (codePointCount(0, length) <= codePoints) this else substring(0, offsetByCodePoints(0, codePoints))
}
