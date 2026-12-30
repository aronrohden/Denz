package dk.rohden.denz.testing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.designsystem.UndoPrompt

/** The words the snackbar shows for this prompt. */
internal fun UndoPrompt.shownText(): String {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val added = suffix?.let { context.getString(it.text, *it.args.toTypedArray()) }
    return context.getString(message, subject) + added.orEmpty()
}
