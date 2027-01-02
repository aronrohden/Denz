package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.domain.bodymap.BodyMapLevels
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.program.Block

/** A muscle group that a session works: strong when it is some exercise's primary one, otherwise light. */
@Immutable
data class TargetMuscle(
    val groupId: String,
    val name: String,
    val defaultKey: String?,
    val emphasis: Emphasis,
)

/** What a session works, strong muscles first, for the body map and the chips. */
@Immutable
data class CardTargets(
    val muscles: List<TargetMuscle>,
) {
    val levels: BodyMapLevels =
        BodyMapLevels.from(
            muscles.mapNotNull { muscle -> muscle.defaultKey?.let { it to muscle.emphasis } }.toMap(),
        )
}

internal object TargetMuscles {
    /**
     * [exercises] holds the exercises of [blocks] by id, whose muscles are the live and archived groups of their tags
     * in role order. An exercise that is gone adds nothing.
     */
    fun of(
        blocks: List<Block>,
        exercises: Map<String, Exercise>,
    ): List<TargetMuscle> {
        val targets = linkedMapOf<String, Pair<MuscleGroup, Emphasis>>()
        blocks.forEach { block ->
            exercises[block.exerciseId]?.muscles?.forEachIndexed { role, group ->
                val emphasis = if (role == 0) Emphasis.STRONG else Emphasis.LIGHT
                targets[group.id] = group to maxOf(emphasis, targets[group.id]?.second ?: Emphasis.NONE)
            }
        }
        return targets.values
            .sortedByDescending { it.second }
            .map { (group, emphasis) -> TargetMuscle(group.id, group.name, group.defaultKey, emphasis) }
    }
}
