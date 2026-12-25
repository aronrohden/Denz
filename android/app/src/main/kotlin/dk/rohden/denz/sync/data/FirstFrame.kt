package dk.rohden.denz.sync.data

import android.view.View
import android.view.ViewTreeObserver
import kotlinx.coroutines.CompletableDeferred
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds back what sync does at app start until the app has drawn. A process without an activity never draws; sync work
 * that WorkManager runs there does not wait for this.
 */
@Singleton
class FirstFrame
    @Inject
    constructor() {
        private val drawn = CompletableDeferred<Unit>()

        fun reportAfterFirstDrawOf(view: View) {
            view.viewTreeObserver.addOnPreDrawListener(
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        view.viewTreeObserver.removeOnPreDrawListener(this)
                        // Posted while the frame is prepared, so it runs after that frame is drawn.
                        view.post { report() }
                        return true
                    }
                },
            )
        }

        internal fun report() {
            drawn.complete(Unit)
        }

        suspend fun await() = drawn.await()
    }
