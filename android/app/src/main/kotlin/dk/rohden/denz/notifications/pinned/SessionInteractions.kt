package dk.rohden.denz.notifications.pinned

import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** What the user does with the session on this device, which brings a swiped away card back. */
@Singleton
class SessionInteractions
    @Inject
    constructor(
        private val dismissal: PinnedDismissal,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /** For the workout screen being opened and for an edit the user made. Never for one made in the background. */
        fun signal() {
            scope.launch { dismissal.clear() }
        }
    }
