package dk.rohden.denz.sync.data

import android.content.Context
import android.view.accessibility.AccessibilityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import javax.inject.Inject

/** `SnackbarDuration.Long` of the undo snackbar, in milliseconds. */
private const val UNDO_SNACKBAR_MILLIS = 10_000

/** The snackbar appears a moment after the deletion is stored. */
private val SnackbarLag = Duration.ofSeconds(1)

/** How long a deletion can still be undone, and so is not sent. */
class UndoWindow
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        // Extended by the user's accessibility settings exactly as Compose extends the snackbar.
        fun duration(): Duration {
            val millis =
                context
                    .getSystemService(AccessibilityManager::class.java)
                    .getRecommendedTimeoutMillis(
                        UNDO_SNACKBAR_MILLIS,
                        AccessibilityManager.FLAG_CONTENT_ICONS or
                            AccessibilityManager.FLAG_CONTENT_TEXT or
                            AccessibilityManager.FLAG_CONTENT_CONTROLS,
                    )
            return Duration.ofMillis(millis.toLong()) + SnackbarLag
        }
    }
