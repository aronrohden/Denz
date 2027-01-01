package dk.rohden.denz.notifications.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import dk.rohden.denz.notifications.NotificationPermission
import dk.rohden.denz.notifications.PermissionState
import dk.rohden.denz.notifications.permissionState

/** The only place that shows Android's notification permission dialog. */
@Stable
class NotificationPermissionRequester(
    private val context: Context,
    private val activity: Activity?,
    private val launcher: ActivityResultLauncher<String>,
) {
    /**
     * For something the user turned on while Denz cannot post: Android's dialog while it still shows one, and Denz's
     * notification settings otherwise. [onRequest] runs before the dialog.
     */
    fun turnOn(
        permitted: Boolean,
        requested: Boolean,
        onRequest: () -> Unit,
    ) {
        when (state(permitted, requested)) {
            PermissionState.GRANTED -> {
                Unit
            }

            PermissionState.REQUESTABLE -> {
                onRequest()
                request()
            }

            PermissionState.BLOCKED -> {
                openAppNotificationSettings(context)
            }
        }
    }

    fun request() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun state(
        permitted: Boolean,
        requested: Boolean,
    ): PermissionState {
        var granted = false
        var rationale = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            rationale = activity?.shouldShowRequestPermissionRationale(permission) == true
        }
        return permissionState(Build.VERSION.SDK_INT, permitted, granted, requested, rationale)
    }
}

/** [onResult] runs when Android has answered a request. */
@Composable
fun rememberNotificationPermissionRequester(onResult: () -> Unit): NotificationPermissionRequester {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onResult() }
    return remember(context, activity, launcher) { NotificationPermissionRequester(context, activity, launcher) }
}

/** The one request Denz makes on its own, over the first workout on this device, which runs whatever the answer. */
@Composable
fun AskOnFirstWorkoutStart(permission: NotificationPermission) {
    val requester = rememberNotificationPermissionRequester(onResult = permission::refresh)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (permission.claimFirstStart()) requester.request()
    }
}
