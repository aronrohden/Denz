package dk.rohden.denz.domain.program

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
        val room = maxCodePoints - COPY_SUFFIX.length
        val kept =
            if (name.codePointCount(0, name.length) <= room) {
                name
            } else {
                name.substring(0, name.offsetByCodePoints(0, room)).trimEnd()
            }
        return kept + COPY_SUFFIX
    }
}
