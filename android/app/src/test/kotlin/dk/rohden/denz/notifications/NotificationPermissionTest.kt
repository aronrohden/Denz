package dk.rohden.denz.notifications

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.TestProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class NotificationPermissionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefs = NotificationPrefs(MemoryDataStore())
    private val deviceState = MemoryDataStore()
    private val gate = NotificationGate(context, prefs, TestProcess().lifecycle, Dispatchers.IO)
    private val permission = NotificationPermission(deviceState, prefs, gate, Dispatchers.IO)

    private fun mayNotPost() = shadowOf(manager).setNotificationsEnabled(false)

    private fun claim() = runBlocking { permission.claimFirstStart() }

    private fun requested() = runBlocking { permission.observeRequested().first() }

    private fun switch(
        category: NotificationCategory,
        on: Boolean,
    ) = runBlocking { prefs.setSwitchedOn(category, on) }

    @Test
    fun theStateFollowsAndroidAndWhetherDenzAsked() {
        fun state(
            sdk: Int = 36,
            permitted: Boolean = false,
            granted: Boolean = false,
            requested: Boolean = false,
            rationale: Boolean = false,
        ) = permissionState(sdk, permitted, granted, requested, rationale)

        assertThat(state(permitted = true)).isEqualTo(PermissionState.GRANTED)
        assertThat(state()).isEqualTo(PermissionState.REQUESTABLE)
        assertThat(state(requested = true, rationale = true)).isEqualTo(PermissionState.REQUESTABLE)
        assertThat(state(requested = true)).isEqualTo(PermissionState.BLOCKED)
        assertThat(state(granted = true)).isEqualTo(PermissionState.BLOCKED)
        assertThat(state(sdk = 31)).isEqualTo(PermissionState.BLOCKED)
        assertThat(state(sdk = 32, permitted = true)).isEqualTo(PermissionState.GRANTED)
    }

    @Test
    fun theRequestOfTheFirstWorkoutIsClaimedOnce() {
        mayNotPost()

        assertThat(claim()).isTrue()
        assertThat(requested()).isTrue()
        assertThat(claim()).isFalse()
    }

    @Test
    fun oneOfPinnedSessionAndCooldownFinishedIsEnoughToAsk() {
        mayNotPost()
        switch(NotificationCategory.PINNED_SESSION, false)

        assertThat(claim()).isTrue()
    }

    @Test
    fun withBothOffNothingIsClaimed() {
        mayNotPost()
        switch(NotificationCategory.PINNED_SESSION, false)
        switch(NotificationCategory.COOLDOWN_FINISHED, false)

        assertThat(claim()).isFalse()
        assertThat(requested()).isFalse()
    }

    @Test
    fun whileDenzCanPostNothingIsClaimed() {
        assertThat(claim()).isFalse()
        assertThat(requested()).isFalse()
    }

    @Test
    fun afterARequestFromSettingsTheFirstWorkoutAsksNothing() {
        mayNotPost()
        runBlocking { permission.markRequested() }

        assertThat(claim()).isFalse()
    }

    @Test
    @Config(sdk = [31])
    fun androidTwelveHasNoDialogToAskFor() {
        mayNotPost()

        assertThat(claim()).isFalse()
    }
}
