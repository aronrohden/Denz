package dk.rohden.denz.portable.ui

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat

/** Another app asked Denz to import a file. A null [source] names no file that Denz may read. */
data class ImportRequest(
    val source: String?,
)

/**
 * What a new screen is to import for [intent], if anything. A screen that is recreated has [savedState] and has opened
 * it already. Nothing else of the intent is read.
 */
fun importRequest(
    intent: Intent,
    savedState: Bundle?,
): ImportRequest? =
    when (intent.action.takeIf { savedState == null }) {
        Intent.ACTION_VIEW -> {
            requestFor(intent.data)
        }

        // Another app's extras may not even be readable.
        Intent.ACTION_SEND -> {
            requestFor(
                runCatching {
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                }.getOrNull(),
            )
        }

        else -> {
            null
        }
    }

private fun requestFor(file: Uri?) =
    ImportRequest(file?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }?.toString())
