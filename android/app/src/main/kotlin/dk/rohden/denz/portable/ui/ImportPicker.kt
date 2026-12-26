package dk.rohden.denz.portable.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

// Some providers do not label a `.json` file as JSON, and the picker hides what it is not asked for.
private val pickableTypes = arrayOf("application/json", "application/octet-stream")

/** Opens the system file picker; [onPick] gets the file the user chose, and nothing when the user cancels. */
@Composable
fun rememberImportPicker(onPick: (String) -> Unit): () -> Unit {
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) onPick(uri.toString())
        }
    return remember(launcher) { { launcher.launch(pickableTypes) } }
}
