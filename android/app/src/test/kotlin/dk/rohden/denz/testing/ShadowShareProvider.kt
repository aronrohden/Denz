package dk.rohden.denz.testing

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

/**
 * `FileProvider` compares paths with `/` and so refuses every file on Windows. This gives the URI it would give for a
 * file in `cache/share`; the instrumented `ShareExerciseTest` covers the real provider. Use it with
 * `@Config(shadows = [ShadowShareProvider::class], instrumentedPackages = ["androidx.core.content"])`.
 */
@Implements(FileProvider::class)
object ShadowShareProvider {
    @JvmStatic
    @Implementation
    fun getUriForFile(
        context: Context,
        authority: String,
        file: File,
    ): Uri {
        check(file.parentFile == File(context.cacheDir, "share")) { "Only cache/share is shared: $file" }
        return Uri
            .Builder()
            .scheme("content")
            .authority(authority)
            .appendPath("share")
            .appendPath(file.name)
            .build()
    }

    /** The bytes of the file behind a shared URI. */
    fun bytes(
        context: Context,
        uri: String,
    ): ByteArray = File(context.cacheDir, "share/${checkNotNull(Uri.parse(uri).lastPathSegment)}").readBytes()
}
