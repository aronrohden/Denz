package dk.rohden.denz.notifications

import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.sync.data.FirstFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What notifications do once the app has drawn. */
@Singleton
class NotificationStartup
    @Inject
    constructor(
        private val firstFrame: FirstFrame,
        private val channels: NotificationChannels,
        private val poster: NotificationPoster,
        @ApplicationScope private val scope: CoroutineScope,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        fun start() {
            scope.launch {
                firstFrame.await()
                withContext(dispatcher) { channels.ensure() }
                poster.cancelWhenTurnedOff()
            }
        }
    }
