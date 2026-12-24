package dk.rohden.denz.sync.data

import java.time.Duration
import java.time.Instant

private const val FAILURES_BEFORE_ERROR = 3
private val AttentionAfter = Duration.ofHours(24)

/** What the sync status is derived from. */
data class SyncStatusInput(
    val signedIn: Boolean,
    val online: Boolean = true,
    val running: Boolean = false,
    val dirtyCount: Int = 0,
    val rejectionCount: Int = 0,
    val needsSignIn: Boolean = false,
    val consecutiveFailures: Int = 0,
    val lastSuccessAt: Instant? = null,
    val signedInAt: Instant? = null,
)

/** Why sync needs the user or cannot recover by itself. */
sealed interface SyncError {
    data object SessionEnded : SyncError

    data class Refused(
        val count: Int,
    ) : SyncError

    data object RepeatedFailures : SyncError
}

sealed interface SyncStatus {
    /** Signed out: there is nothing to report. */
    data object Hidden : SyncStatus

    data class Error(
        val reason: SyncError,
    ) : SyncStatus

    data class Offline(
        val waiting: Int,
        val sinceSuccess: Duration?,
    ) : SyncStatus

    data class Syncing(
        val remaining: Int,
    ) : SyncStatus

    data object NotSyncedYet : SyncStatus

    data class Synced(
        val sinceSuccess: Duration,
    ) : SyncStatus
}

object SyncStatusRules {
    /** The first that applies wins: signed out, error, offline, syncing, then how long ago the last success was. */
    fun status(
        input: SyncStatusInput,
        now: Instant,
    ): SyncStatus {
        if (!input.signedIn) return SyncStatus.Hidden
        val error = error(input)
        val since = input.lastSuccessAt?.let { Duration.between(it, now) }
        return when {
            error != null -> SyncStatus.Error(error)
            !input.online && (input.dirtyCount > 0 || since != null) -> SyncStatus.Offline(input.dirtyCount, since)
            input.running && input.dirtyCount > 0 -> SyncStatus.Syncing(input.dirtyCount)
            since == null -> SyncStatus.NotSyncedYet
            else -> SyncStatus.Synced(since)
        }
    }

    /** True on an error, and when nothing has synced for more than a day, counted from the sign-in at first. */
    fun needsAttention(
        input: SyncStatusInput,
        now: Instant,
    ): Boolean {
        if (!input.signedIn) return false
        val since = input.lastSuccessAt ?: input.signedInAt
        return error(input) != null || (since != null && Duration.between(since, now) > AttentionAfter)
    }

    private fun error(input: SyncStatusInput): SyncError? =
        when {
            input.needsSignIn -> SyncError.SessionEnded
            input.rejectionCount > 0 -> SyncError.Refused(input.rejectionCount)
            input.online && input.consecutiveFailures >= FAILURES_BEFORE_ERROR -> SyncError.RepeatedFailures
            else -> null
        }
}
