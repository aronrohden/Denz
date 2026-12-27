package dk.rohden.denz.domain.program

/** One change a user makes to a plan, as the editor shows it before it is stored. */
sealed interface PlanEdit {
    fun apply(program: Program): Program

    data class SetProgramName(
        val name: String,
    ) : PlanEdit {
        override fun apply(program: Program) = program.copy(name = name)
    }
}
