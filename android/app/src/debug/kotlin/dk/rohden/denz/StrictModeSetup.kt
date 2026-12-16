package dk.rohden.denz

import android.app.Application
import android.os.StrictMode
import android.os.strictmode.DiskReadViolation
import android.os.strictmode.DiskWriteViolation
import android.os.strictmode.NetworkViolation
import android.os.strictmode.Violation
import android.util.Log
import java.util.concurrent.Executor

private const val LOG_TAG = "DenzStrictMode"

fun Application.installStrictMode() =
    installStrictMode(mainExecutor) { action ->
        when (action) {
            is ViolationAction.Crash -> throw IllegalStateException(action.message)
            is ViolationAction.Log -> Log.w(LOG_TAG, action.message)
        }
    }

fun installStrictMode(
    executor: Executor,
    onAction: (ViolationAction) -> Unit,
) {
    fun report(violation: Violation) = onAction(classifyViolation(violation.access(), violation.stackTrace.toList()))

    StrictMode.setThreadPolicy(
        StrictMode.ThreadPolicy
            .Builder()
            .detectDiskReads()
            .detectDiskWrites()
            .detectNetwork()
            .penaltyListener(executor, StrictMode.OnThreadViolationListener(::report))
            .build(),
    )
    StrictMode.setVmPolicy(
        StrictMode.VmPolicy
            .Builder()
            .detectLeakedClosableObjects()
            .detectUntaggedSockets()
            .penaltyListener(executor, StrictMode.OnVmViolationListener(::report))
            .build(),
    )
}

private fun Violation.access(): MainThreadAccess =
    when (this) {
        is DiskReadViolation -> MainThreadAccess.DiskRead
        is DiskWriteViolation -> MainThreadAccess.DiskWrite
        is NetworkViolation -> MainThreadAccess.Network
        else -> MainThreadAccess.Other
    }
