package dk.rohden.denz.recovery.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.recovery.RecoveryConflict
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryReport
import java.text.Collator
import java.util.Locale

@Immutable
data class RecoveryPillModel(
    val muscleName: String,
    val elapsedHours: Int,
    val requiredHours: Int,
    val furtherGroups: Int,
)

@Immutable
data class RecoveryPresentation(
    val sessionPills: Map<String, RecoveryPillModel> = emptyMap(),
    val blockPills: Map<String, RecoveryPillModel> = emptyMap(),
    val warningCount: Int = 0,
)

object RecoveryPillMapper {
    fun map(
        program: Program?,
        report: RecoveryReport,
        inputs: RecoveryInputs,
        locale: Locale,
    ): RecoveryPresentation {
        if (program == null || report.conflicts.isEmpty()) return RecoveryPresentation()
        val collator = Collator.getInstance(locale)
        val context =
            MappingContext(
                report = report,
                inputs = inputs,
                collator = collator,
                sessionPills = mutableMapOf(),
                blockPills = mutableMapOf(),
            )
        val sessions = program.phases.flatMap { phase -> phase.days }.flatMap { day -> day.sessions }
        sessions.forEach { session -> mapSession(session, context) }
        return RecoveryPresentation(context.sessionPills, context.blockPills, report.warningCount)
    }

    private fun mapSession(
        session: Session,
        context: MappingContext,
    ) {
        val conflicts = context.report.conflictsByLaterSession[session.id].orEmpty()
        if (conflicts.isEmpty()) return
        toPill(conflicts, context.inputs, context.collator)?.let { context.sessionPills[session.id] = it }
        session.blocks.filter { it.exercise != null }.forEach { block ->
            mapBlock(block, conflicts, context)
        }
    }

    private fun mapBlock(
        block: Block,
        conflicts: List<RecoveryConflict>,
        context: MappingContext,
    ) {
        val blockConflicts = conflicts.filter { context.inputs.exerciseWorks(block.exerciseId, it.muscleId) }
        toPill(blockConflicts, context.inputs, context.collator)?.let { context.blockPills[block.id] = it }
    }

    private fun toPill(
        conflicts: List<RecoveryConflict>,
        inputs: RecoveryInputs,
        collator: Collator,
    ): RecoveryPillModel? {
        val perMuscle =
            conflicts
                .groupBy { it.muscleId }
                .mapNotNull { (muscleId, findings) ->
                    val muscle = inputs.muscles.firstOrNull { it.id == muscleId } ?: return@mapNotNull null
                    findings
                        .minWithOrNull { left, right -> compareSeverity(left, right, collator, inputs) }
                        ?.let { muscle to it }
                }.sortedWith { left, right -> compareSeverity(left.second, right.second, collator, inputs) }
        val worst = perMuscle.firstOrNull() ?: return null
        return RecoveryPillModel(
            muscleName = worst.first.name,
            elapsedHours = worst.second.elapsedMinutes / 60,
            requiredHours = worst.second.requiredMinutes / 60,
            furtherGroups = perMuscle.size - 1,
        )
    }

    private fun compareSeverity(
        left: RecoveryConflict,
        right: RecoveryConflict,
        collator: Collator,
        inputs: RecoveryInputs,
    ): Int {
        val ratioOrder =
            (left.elapsedMinutes.toLong() * right.requiredMinutes)
                .compareTo(right.elapsedMinutes.toLong() * left.requiredMinutes)
        if (ratioOrder != 0) return ratioOrder
        val leftName =
            inputs.muscles
                .firstOrNull { it.id == left.muscleId }
                ?.name
                .orEmpty()
        val rightName =
            inputs.muscles
                .firstOrNull { it.id == right.muscleId }
                ?.name
                .orEmpty()
        return collator.compare(leftName, rightName)
    }

    private data class MappingContext(
        val report: RecoveryReport,
        val inputs: RecoveryInputs,
        val collator: Collator,
        val sessionPills: MutableMap<String, RecoveryPillModel>,
        val blockPills: MutableMap<String, RecoveryPillModel>,
    )
}
