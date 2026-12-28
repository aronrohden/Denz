package dk.rohden.denz.recovery.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.recovery.ConflictKind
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
    val conflicts: List<RecoveryConflictDetail> = emptyList(),
)

@Immutable
data class RecoveryConflictDetail(
    val muscleId: String,
    val muscleName: String,
    val earlierSessionId: String,
    val earlierSessionName: String?,
    val earlierSessionNumber: Int,
    val earlierDayNumber: Int,
    val earlierPhaseName: String?,
    val earlierPhaseNumber: Int,
    val laterSessionId: String,
    val laterSessionName: String?,
    val laterSessionNumber: Int,
    val laterDayId: String,
    val laterDayNumber: Int,
    val laterPhaseId: String,
    val laterPhaseName: String?,
    val laterPhaseNumber: Int,
    val laterPhaseDayCount: Int,
    val elapsedHours: Int,
    val requiredHours: Int,
    val previousRepetition: Boolean,
    val previousPhase: Boolean,
)

@Immutable
data class RecoveryWarningRow(
    val sessionId: String,
    val sessionName: String?,
    val sessionNumber: Int,
    val dayNumber: Int,
    val phaseId: String,
    val phaseName: String?,
    val phaseNumber: Int,
    val conflicts: List<RecoveryConflictDetail>,
)

@Immutable
data class RecoveryPresentation(
    val sessionPills: Map<String, RecoveryPillModel> = emptyMap(),
    val blockPills: Map<String, RecoveryPillModel> = emptyMap(),
    val warningCount: Int = 0,
    val warnings: List<RecoveryWarningRow> = emptyList(),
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
                locations = program.locations(),
                sessionPills = mutableMapOf(),
                blockPills = mutableMapOf(),
            )
        val sessions = program.phases.flatMap { phase -> phase.days }.flatMap { day -> day.sessions }
        sessions.forEach { session -> mapSession(session, context) }
        val warnings =
            sessions.mapNotNull { session ->
                val conflicts = report.conflictsByLaterSession[session.id].orEmpty()
                val location = context.locations[session.id] ?: return@mapNotNull null
                if (conflicts.isEmpty()) return@mapNotNull null
                RecoveryWarningRow(
                    sessionId = session.id,
                    sessionName = session.name,
                    sessionNumber = location.sessionNumber,
                    dayNumber = location.dayNumber,
                    phaseId = location.phaseId,
                    phaseName = location.phaseName,
                    phaseNumber = location.phaseNumber,
                    conflicts = details(conflicts, context),
                )
            }
        return RecoveryPresentation(context.sessionPills, context.blockPills, report.warningCount, warnings)
    }

    private fun mapSession(
        session: Session,
        context: MappingContext,
    ) {
        val conflicts = context.report.conflictsByLaterSession[session.id].orEmpty()
        if (conflicts.isEmpty()) return
        toPill(conflicts, context)?.let { context.sessionPills[session.id] = it }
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
        toPill(blockConflicts, context)?.let { context.blockPills[block.id] = it }
    }

    private fun toPill(
        conflicts: List<RecoveryConflict>,
        context: MappingContext,
    ): RecoveryPillModel? {
        val perMuscle = details(conflicts, context)
        val worst = perMuscle.firstOrNull() ?: return null
        return RecoveryPillModel(
            muscleName = worst.muscleName,
            elapsedHours = worst.elapsedHours,
            requiredHours = worst.requiredHours,
            furtherGroups = perMuscle.size - 1,
            conflicts = perMuscle,
        )
    }

    private fun details(
        conflicts: List<RecoveryConflict>,
        context: MappingContext,
    ): List<RecoveryConflictDetail> =
        conflicts
            .groupBy { it.muscleId }
            .mapNotNull { (muscleId, findings) ->
                val muscle = context.inputs.muscles.firstOrNull { it.id == muscleId } ?: return@mapNotNull null
                val conflict =
                    findings.minWithOrNull { left, right ->
                        compareSeverity(left, right, context.collator, context.inputs)
                    } ?: return@mapNotNull null
                val earlier = context.locations[conflict.earlierSessionId] ?: return@mapNotNull null
                val later = context.locations[conflict.laterSessionId] ?: return@mapNotNull null
                conflict to
                    RecoveryConflictDetail(
                        muscleId = muscleId,
                        muscleName = muscle.name,
                        earlierSessionId = conflict.earlierSessionId,
                        earlierSessionName = earlier.sessionName,
                        earlierSessionNumber = earlier.sessionNumber,
                        earlierDayNumber = earlier.dayNumber,
                        earlierPhaseName = earlier.phaseName,
                        earlierPhaseNumber = earlier.phaseNumber,
                        laterSessionId = conflict.laterSessionId,
                        laterSessionName = later.sessionName,
                        laterSessionNumber = later.sessionNumber,
                        laterDayId = later.dayId,
                        laterDayNumber = later.dayNumber,
                        laterPhaseId = later.phaseId,
                        laterPhaseName = later.phaseName,
                        laterPhaseNumber = later.phaseNumber,
                        laterPhaseDayCount = later.phaseDayCount,
                        elapsedHours = conflict.elapsedMinutes / 60,
                        requiredHours = conflict.requiredMinutes / 60,
                        previousRepetition = conflict.key.kind == ConflictKind.WRAP_AROUND,
                        previousPhase = earlier.phaseId != later.phaseId,
                    )
            }.sortedWith { left, right ->
                compareSeverity(left.first, right.first, context.collator, context.inputs)
            }.map { it.second }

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
        val locations: Map<String, SessionLocation>,
        val sessionPills: MutableMap<String, RecoveryPillModel>,
        val blockPills: MutableMap<String, RecoveryPillModel>,
    )

    private data class SessionLocation(
        val phaseId: String,
        val phaseName: String?,
        val phaseNumber: Int,
        val phaseDayCount: Int,
        val dayId: String,
        val dayNumber: Int,
        val sessionName: String?,
        val sessionNumber: Int,
    )

    private fun Program.locations(): Map<String, SessionLocation> =
        buildMap {
            phases.forEachIndexed { phaseIndex, phase ->
                phase.days.forEachIndexed { dayIndex, day ->
                    day.sessions.forEachIndexed { sessionIndex, session ->
                        put(
                            session.id,
                            SessionLocation(
                                phaseId = phase.id,
                                phaseName = phase.name,
                                phaseNumber = phaseIndex + 1,
                                phaseDayCount = phase.days.size,
                                dayId = day.id,
                                dayNumber = dayIndex + 1,
                                sessionName = session.name,
                                sessionNumber = sessionIndex + 1,
                            ),
                        )
                    }
                }
            }
        }
}
