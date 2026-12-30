package dk.rohden.denz.data.schedule

import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.sync.data.FirstFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Completes active fixed-length runs when the projection becomes resolved without a schedule decision. */
@Singleton
class RunCompletionWatcher
    @Inject
    constructor(
        private val firstFrame: FirstFrame,
        private val schedules: ScheduleSource,
        private val writer: ScheduleWriter,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        fun start() {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                firstFrame.await()
                schedules.observeProjections().collect { snapshot ->
                    snapshot.projections
                        .filter { it.isComplete }
                        .forEach { projection ->
                            val decisionIds = snapshot.decisionIdsByRun[projection.run.id].orEmpty()
                            writer
                                .completeFromProjection(projection.programId, projection.run.id, decisionIds)
                                .await()
                        }
                }
            }
        }
    }
