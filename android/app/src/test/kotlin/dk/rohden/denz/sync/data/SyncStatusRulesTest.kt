package dk.rohden.denz.sync.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

private val NOW: Instant = Instant.parse("2026-12-24T12:00:00Z")

private fun ago(duration: Duration): Instant = NOW - duration

private val FiveMinutes = Duration.ofMinutes(5)

class SyncStatusRulesTest {
    private val synced =
        SyncStatusInput(signedIn = true, lastSuccessAt = ago(FiveMinutes), signedInAt = ago(FiveMinutes))

    private fun status(input: SyncStatusInput) = SyncStatusRules.status(input, NOW)

    private fun attention(input: SyncStatusInput) = SyncStatusRules.needsAttention(input, NOW)

    @Test
    fun signedOutHidesTheStatusAndTheDotWhateverElseHolds() {
        val input =
            SyncStatusInput(
                signedIn = false,
                online = false,
                dirtyCount = 3,
                rejectionCount = 2,
                needsSignIn = true,
                consecutiveFailures = 5,
                lastSuccessAt = ago(Duration.ofDays(30)),
            )

        assertThat(status(input)).isEqualTo(SyncStatus.Hidden)
        assertThat(attention(input)).isFalse()
    }

    @Test
    fun aRecentSuccessWithNothingWaitingIsSynced() {
        assertThat(status(synced)).isEqualTo(SyncStatus.Synced(FiveMinutes))
        assertThat(attention(synced)).isFalse()
    }

    @Test
    fun aRunWithNothingDirtyKeepsShowingSynced() {
        assertThat(status(synced.copy(running = true))).isEqualTo(SyncStatus.Synced(FiveMinutes))
    }

    @Test
    fun aRunWithDirtyRowsShowsWhatIsLeft() {
        assertThat(status(synced.copy(running = true, dirtyCount = 120))).isEqualTo(SyncStatus.Syncing(120))
    }

    @Test
    fun dirtyRowsWithoutARunKeepTheLastSuccess() {
        assertThat(status(synced.copy(dirtyCount = 2))).isEqualTo(SyncStatus.Synced(FiveMinutes))
    }

    @Test
    fun offlineShowsTheWaitingChangesAndTheLastSuccess() {
        assertThat(status(synced.copy(online = false, dirtyCount = 3, running = true)))
            .isEqualTo(SyncStatus.Offline(3, FiveMinutes))
        assertThat(status(synced.copy(online = false))).isEqualTo(SyncStatus.Offline(0, FiveMinutes))
        assertThat(status(SyncStatusInput(signedIn = true, online = false, dirtyCount = 1)))
            .isEqualTo(SyncStatus.Offline(1, null))
    }

    @Test
    fun withoutASuccessAndNothingToSayItIsNotSyncedYet() {
        assertThat(status(SyncStatusInput(signedIn = true))).isEqualTo(SyncStatus.NotSyncedYet)
        assertThat(status(SyncStatusInput(signedIn = true, online = false))).isEqualTo(SyncStatus.NotSyncedYet)
        assertThat(status(SyncStatusInput(signedIn = true, running = true))).isEqualTo(SyncStatus.NotSyncedYet)
    }

    @Test
    fun needingSignInIsAnErrorOnlineAndOfflineAndWinsOverTheOtherReasons() {
        val input = synced.copy(needsSignIn = true, rejectionCount = 2, consecutiveFailures = 3)

        assertThat(status(input)).isEqualTo(SyncStatus.Error(SyncError.SessionEnded))
        assertThat(status(input.copy(online = false))).isEqualTo(SyncStatus.Error(SyncError.SessionEnded))
        assertThat(attention(input)).isTrue()
    }

    @Test
    fun refusedRowsAreAnErrorOnlineAndOfflineAndWinOverRepeatedFailures() {
        val input = synced.copy(rejectionCount = 2, consecutiveFailures = 3, running = true, dirtyCount = 2)

        assertThat(status(input)).isEqualTo(SyncStatus.Error(SyncError.Refused(2)))
        assertThat(status(input.copy(online = false))).isEqualTo(SyncStatus.Error(SyncError.Refused(2)))
        assertThat(attention(input)).isTrue()
    }

    @Test
    fun threeFailuresInARowWhileOnlineAreAnError() {
        val input = synced.copy(consecutiveFailures = 3)

        assertThat(status(input)).isEqualTo(SyncStatus.Error(SyncError.RepeatedFailures))
        assertThat(attention(input)).isTrue()
        assertThat(status(input.copy(online = false))).isEqualTo(SyncStatus.Offline(0, FiveMinutes))
        assertThat(attention(input.copy(online = false))).isFalse()
    }

    @Test
    fun oneOrTwoTemporaryFailuresAreNoError() {
        listOf(1, 2).forEach { failures ->
            val input = synced.copy(consecutiveFailures = failures)

            assertThat(status(input), name = "$failures").isEqualTo(SyncStatus.Synced(FiveMinutes))
            assertThat(attention(input), name = "$failures").isFalse()
        }
    }

    @Test
    fun moreThanADayWithoutSuccessNeedsAttention() {
        val day = Duration.ofHours(24)

        assertThat(attention(synced.copy(lastSuccessAt = ago(Duration.ofHours(2))))).isFalse()
        assertThat(attention(synced.copy(lastSuccessAt = ago(day)))).isFalse()
        assertThat(attention(synced.copy(lastSuccessAt = ago(day.plusSeconds(1))))).isTrue()
        assertThat(attention(synced.copy(lastSuccessAt = ago(Duration.ofHours(25)), online = false))).isTrue()
    }

    @Test
    fun beforeTheFirstSuccessTheDayIsCountedFromTheSignIn() {
        // No run has happened: the time of the sign-in is all there is.
        val input = SyncStatusInput(signedIn = true, signedInAt = NOW)

        assertThat(attention(input)).isFalse()
        assertThat(attention(input.copy(signedInAt = ago(Duration.ofHours(23))))).isFalse()
        assertThat(attention(input.copy(signedInAt = ago(Duration.ofHours(25))))).isTrue()
        assertThat(attention(input.copy(signedInAt = ago(Duration.ofHours(25)), online = false))).isTrue()
        // A later success counts, however long ago the sign-in was.
        assertThat(attention(synced.copy(signedInAt = ago(Duration.ofDays(9))))).isFalse()
    }
}
