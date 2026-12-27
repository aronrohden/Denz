package dk.rohden.denz.domain.program

/** The equipment a program plans to use. */
object RequiredEquipment {
    /** The names by id of the equipment of every block's effective option. */
    fun of(program: Program): Map<String, String> =
        program.phases
            .flatMap { it.days }
            .flatMap { it.sessions }
            .flatMap { it.blocks }
            .mapNotNull { it.effectiveOption }
            .associate { it.equipmentId to it.equipment }
}
