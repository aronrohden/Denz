package dk.rohden.denz.data.recovery

import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.ProgramSummary
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.Moment
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMemo
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryReport
import dk.rohden.denz.domain.recovery.TimedRecoveryChecker
import dk.rohden.denz.domain.recovery.TimedRecoverySession
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.Optional

data class CrossProgramFindingsResult(
    val inputsVersion: Long,
    val report: RecoveryReport,
)

class CrossProgramFindings(
    private val programs: PlanSource,
    private val projectedSessionsSource: Optional<ProjectedSessionsSource>,
    private val clock: Clock,
    private val dispatcher: CoroutineDispatcher,
) {
    private val recoveryMemo = RecoveryMemo()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(
        programId: String,
        inputs: Flow<RecoveryInputs>,
    ): Flow<CrossProgramFindingsResult> =
        inputs
            .flatMapLatest { recoveryInputs ->
                val source = projectedSessionsSource.orElse(null)
                if (source == null || recoveryInputs.mode == RecoveryMode.OFF || !recoveryInputs.crossProgramRecovery) {
                    flowOf(RecoveryReport())
                } else {
                    observeUpcoming(programId, recoveryInputs, source)
                }.map { report -> CrossProgramFindingsResult(recoveryInputs.version, report) }
            }.distinctUntilChanged()
            .flowOn(dispatcher)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeUpcoming(
        programId: String,
        inputs: RecoveryInputs,
        source: ProjectedSessionsSource,
    ): Flow<RecoveryReport> {
        val from = LocalDate.now(clock)
        val endExclusive = from.plusDays(CROSS_PROGRAM_DAYS.toLong())
        return combine(
            programs.observeSummaries(),
            source.observeUpcoming(from, CROSS_PROGRAM_DAYS),
        ) { summaries, projections ->
            val active = summaries.filter { it.lifecycle == Lifecycle.Known.ACTIVE }
            val activeIds = active.mapTo(mutableSetOf()) { it.id }
            active to
                projections.filter { projection ->
                    projection.programId in activeIds && !projection.date.isBefore(from) &&
                        projection.date.isBefore(endExclusive)
                }
        }.flatMapLatest { (active, projections) ->
            recoveryMemo.retainSessions(projections.mapTo(mutableSetOf()) { it.sessionId })
            if (projections.isEmpty()) {
                flowOf(RecoveryReport())
            } else {
                activeTrees(active).map { trees ->
                    val activeTrees = trees.filter { it.lifecycle == Lifecycle.Known.ACTIVE }.associateBy { it.id }
                    val sessions =
                        projections.mapNotNull { projection ->
                            val tree = activeTrees[projection.programId] ?: return@mapNotNull null
                            val session = tree.session(projection.sessionId) ?: return@mapNotNull null
                            val minutes = projection.timeOfDayMinutes?.takeIf { it in VALID_SESSION_MINUTES }
                            TimedRecoverySession(
                                programId = projection.programId,
                                programName = projection.programName,
                                sessionId = projection.sessionId,
                                sessionName = session.name,
                                moment = projection.moment(minutes),
                                muscles = recoveryMemo.musclesFor(session, inputs),
                            )
                        }
                    TimedRecoveryChecker.check(sessions, inputs, laterProgramId = programId)
                }
            }
        }
    }

    private fun activeTrees(active: List<ProgramSummary>): Flow<List<Program>> =
        if (active.isEmpty()) {
            flowOf(emptyList())
        } else {
            combine(active.map { programs.observeTree(it.id) }) { trees ->
                trees.filterNotNull()
            }
        }

    private fun ProjectedSession.moment(minutes: Int?): Moment =
        if (minutes == null) {
            Moment.dateOnly(date)
        } else {
            Moment.at(date, LocalTime.of(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR), clock.zone)
        }
}

private const val CROSS_PROGRAM_DAYS = 28
private const val MINUTES_PER_HOUR = 60
private val VALID_SESSION_MINUTES = 0..(24 * MINUTES_PER_HOUR - 1)
