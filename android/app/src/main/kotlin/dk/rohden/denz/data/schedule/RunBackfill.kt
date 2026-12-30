package dk.rohden.denz.data.schedule

import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.sync.data.FirstFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Creates runs for active programs that predate run persistence, after local initialization and the first frame. */
@Singleton
class RunBackfill
    @Inject
    constructor(
        private val firstFrame: FirstFrame,
        private val editing: PlanEditing,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        @OptIn(ExperimentalCoroutinesApi::class)
        fun start() {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                firstFrame.await()
                editing.backfillRuns().await()
            }
        }
    }
