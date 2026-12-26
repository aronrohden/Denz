package dk.rohden.denz.portable.ui

import android.content.ClipData
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri

/** Opens the Android share sheet for a finished Denz file. */
@Composable
fun rememberShareSheet(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { file -> context.startActivity(shareChooser(file)) } }
}

internal fun shareChooser(file: String): Intent {
    val uri = file.toUri()
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    return Intent.createChooser(send, null)
}
