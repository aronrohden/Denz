package dk.rohden.denz.settings.ui

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationChannels
import dk.rohden.denz.notifications.ReminderStyle
import dk.rohden.denz.testing.HomeStorage
import dk.rohden.denz.testing.string
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager

private const val TIMEOUT_MILLIS = 5_000L
private const val PERMISSION = Manifest.permission.POST_NOTIFICATIONS
private val APP_SETTINGS = ComponentName("com.android.settings", "com.android.settings.AppNotifications")

/** A device where the user allows Denz's Live Updates; Robolectric's never does. */
@Implements(NotificationManager::class)
class PromotingNotificationManager : ShadowNotificationManager() {
    // The shadow stands in for the platform method, whose answer here never changes.
    @Suppress("FunctionOnlyReturningConstant")
    @Implementation
    fun canPostPromotedNotifications(): Boolean = true
}

/** The Notifications section of Settings over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class NotificationsSettingsTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val storage by lazy { HomeStorage(folder.newFolder()) }
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private lateinit var activity: Activity

    @Before
    fun createChannels() {
        NotificationChannels(context).ensure()
    }

    @After
    fun close() {
        storage.close()
    }

    private fun show() {
        rule.setContent {
            activity = checkNotNull(LocalActivity.current)
            val viewModel = remember { storage.settingsViewModel() }
            DenzTheme { SettingsRoute(viewModel, onNavigateUp = {}, onOpenLicences = {}) }
        }
        rule.waitForIdle()
    }

    private fun scrollTo(tag: String) {
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(tag))
    }

    private fun row(category: NotificationCategory) = notificationRowTag(category)

    private fun switchOf(category: NotificationCategory) =
        rule.onNode(isToggleable() and hasAnyAncestor(hasTestTag(row(category))))

    private fun toggle(category: NotificationCategory) {
        scrollTo(row(category))
        switchOf(category).performClick()
        rule.waitForIdle()
    }

    private fun chooseStyle(label: String) {
        scrollTo(row(NotificationCategory.WORKOUT_REMINDERS))
        val description = string(R.string.preference_choice_accessibility_description, "Workout reminders", label)
        rule.onNode(hasContentDescription(description, substring = true) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun await(condition: () -> Boolean) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            condition()
        }

    private fun exists(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun requestedPermissions() = shadowOf(activity).lastRequestedPermission?.requestedPermissions?.toList()

    private fun answer(
        granted: Boolean,
        showRationale: Boolean = false,
    ) {
        shadowOf(context.packageManager).setShouldShowRequestPermissionRationale(PERMISSION, showRationale)
        shadowOf(manager).setNotificationsEnabled(granted)
        val request = shadowOf(activity).lastRequestedPermission
        val result = if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        rule.runOnIdle {
            activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(result))
        }
        rule.waitForIdle()
    }

    /** The permission dialog is shown as an activity too, which [requestedPermissions] covers. */
    private fun nextStarted(): Intent? =
        generateSequence { shadowOf(context).nextStartedActivity }
            .firstOrNull { it.action != "android.content.pm.action.REQUEST_PERMISSIONS" }

    private fun use24HourClock(use: Boolean = true) {
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, if (use) "24" else "12")
    }

    private fun turnOn() {
        scrollTo(SETTINGS_NOTIFICATIONS_OFF_ROW_TAG)
        rule.onNodeWithText(string(R.string.settings_notifications_turn_on)).performClick()
        rule.waitForIdle()
    }

    private fun assertAppNotificationSettings(intent: Intent?) {
        assertThat(intent?.action).isEqualTo(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        assertThat(intent?.getStringExtra(Settings.EXTRA_APP_PACKAGE)).isEqualTo(context.packageName)
    }

    @Test
    fun aNewInstallShowsTheDefaults() {
        use24HourClock()
        show()

        scrollTo(row(NotificationCategory.WORKOUT_REMINDERS))
        rule.onNode(hasContentDescription("Workout reminders, Gentle", substring = true)).assertExists()
        scrollTo(SETTINGS_REMINDER_TIME_ROW_TAG)
        rule.onNodeWithText("17:00", substring = true).assertExists()
        mapOf(
            NotificationCategory.PINNED_SESSION to true,
            NotificationCategory.PIN_BEFORE_START to false,
            NotificationCategory.COOLDOWN_FINISHED to true,
            NotificationCategory.MISSED_SESSIONS to false,
            NotificationCategory.BODY_METRICS to false,
        ).forEach { (category, on) ->
            scrollTo(row(category))
            if (on) switchOf(category).assertIsOn() else switchOf(category).assertIsOff()
        }
    }

    @Test
    fun openingTheSectionAsksForNothing() {
        shadowOf(manager).setNotificationsEnabled(false)

        show()
        scrollTo(row(NotificationCategory.BODY_METRICS))

        assertThat(requestedPermissions()).isNull()
        assertThat(nextStarted()).isNull()
    }

    @Test
    fun theSystemSettingsActionOpensTheChannelsSettings() {
        show()
        scrollTo(row(NotificationCategory.COOLDOWN_FINISHED))

        rule
            .onNodeWithContentDescription(string(R.string.settings_channel_system_settings, "Cooldown finished"))
            .performClick()

        val intent = nextStarted()
        assertThat(intent?.action).isEqualTo(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        assertThat(intent?.getStringExtra(Settings.EXTRA_CHANNEL_ID)).isEqualTo("cooldown_finished")
        assertThat(intent?.getStringExtra(Settings.EXTRA_APP_PACKAGE)).isEqualTo(context.packageName)
    }

    @Test
    fun aChannelTurnedOffInAndroidSaysSoOnItsRowAndKeepsTheLink() {
        manager.getNotificationChannel("missed_sessions").importance = NotificationManager.IMPORTANCE_NONE

        show()
        scrollTo(row(NotificationCategory.MISSED_SESSIONS))

        val off = string(R.string.settings_off_in_system_settings)
        rule
            .onNode(
                hasText(off) and hasAnyAncestor(hasTestTag(row(NotificationCategory.MISSED_SESSIONS))),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        assertThat(rule.onAllNodes(hasText(off), useUnmergedTree = true).fetchSemanticsNodes()).hasSize(1)
        rule
            .onNodeWithContentDescription(string(R.string.settings_channel_system_settings, "Missed sessions"))
            .performClick()
        assertThat(nextStarted()?.getStringExtra(Settings.EXTRA_CHANNEL_ID)).isEqualTo("missed_sessions")
    }

    @Test
    fun aReminderTimeSetInThePickerIsShownAndStored() {
        use24HourClock()
        show()
        scrollTo(SETTINGS_REMINDER_TIME_ROW_TAG)
        rule.onNodeWithTag(SETTINGS_REMINDER_TIME_ROW_TAG).performClick()

        rule.onNodeWithContentDescription("7 hours").performClick()
        await { rule.onAllNodes(hasContentDescription("30 minutes")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("30 minutes").performClick()
        rule.onNodeWithText(string(R.string.time_set)).performClick()

        await { storage.storedNotificationSettings().reminderMinutes == 450 }
        rule.onNodeWithText("07:30", substring = true).assertExists()
    }

    @Test
    fun theReminderTimeFollowsTheTwelveHourFormat() {
        use24HourClock(false)

        show()
        scrollTo(SETTINGS_REMINDER_TIME_ROW_TAG)

        rule.onNodeWithText("5:00", substring = true).assertExists()
        rule.onNodeWithTag(SETTINGS_REMINDER_TIME_ROW_TAG).performClick()
        rule.onNodeWithText("PM").assertExists()
    }

    @Test
    fun withNothingThatUsesItThereIsNoReminderTime() {
        show()

        chooseStyle("Off")

        await { !exists(SETTINGS_REMINDER_TIME_ROW_TAG) }
        toggle(NotificationCategory.MISSED_SESSIONS)
        scrollTo(SETTINGS_REMINDER_TIME_ROW_TAG)
    }

    @Test
    fun aChoiceStaysOnThisDeviceAndSurvivesARestart() {
        val otherDevice = HomeStorage(folder.newFolder())
        show()
        val synced = storage.storedRoomEdits()

        chooseStyle("Off")
        toggle(NotificationCategory.MISSED_SESSIONS)
        await {
            storage.storedNotificationSettings().style == ReminderStyle.OFF &&
                storage.storedNotificationSettings().isOn(NotificationCategory.MISSED_SESSIONS)
        }
        storage.drainEdits()

        assertThat(storage.storedRoomEdits()).isEqualTo(synced)
        assertThat(otherDevice.storedNotificationSettings().style).isEqualTo(ReminderStyle.GENTLE)
        otherDevice.close()
        storage.restart()
        assertThat(storage.storedNotificationSettings().style).isEqualTo(ReminderStyle.OFF)
        assertThat(storage.storedNotificationSettings().isOn(NotificationCategory.MISSED_SESSIONS)).isTrue()
    }

    @Test
    fun turningACategoryOnWhileDenzCannotPostShowsTheDialogAndKeepsTheChoice() {
        shadowOf(manager).setNotificationsEnabled(false)
        show()

        toggle(NotificationCategory.MISSED_SESSIONS)

        assertThat(checkNotNull(requestedPermissions())).containsExactly(PERMISSION)
        answer(granted = false, showRationale = true)
        switchOf(NotificationCategory.MISSED_SESSIONS).assertIsOn()
        await { storage.storedNotificationSettings().isOn(NotificationCategory.MISSED_SESSIONS) }
        await { storage.notificationPermissionRequested() }
    }

    @Test
    fun choosingOnScheduleWhileDenzCannotPostShowsTheDialog() {
        shadowOf(manager).setNotificationsEnabled(false)
        show()

        chooseStyle("On schedule")

        assertThat(checkNotNull(requestedPermissions())).containsExactly(PERMISSION)
    }

    @Test
    fun turningSomethingOffAsksForNothing() {
        shadowOf(manager).setNotificationsEnabled(false)
        show()

        toggle(NotificationCategory.PINNED_SESSION)
        chooseStyle("Off")

        assertThat(requestedPermissions()).isNull()
        assertThat(nextStarted()).isNull()
    }

    @Test
    fun whileDenzCanPostThereIsNoBannerAndNothingIsAsked() {
        show()

        toggle(NotificationCategory.MISSED_SESSIONS)

        assertThat(requestedPermissions()).isNull()
        assertThat(exists(SETTINGS_NOTIFICATIONS_OFF_ROW_TAG)).isFalse()
    }

    @Test
    fun grantingThePermissionRemovesTheBanner() {
        shadowOf(manager).setNotificationsEnabled(false)
        show()

        turnOn()
        answer(granted = true)

        await { !exists(SETTINGS_NOTIFICATIONS_OFF_ROW_TAG) }
    }

    @Test
    fun afterTwoDenialsTurnOnOpensDenzsNotificationSettings() {
        shadowOf(manager).setNotificationsEnabled(false)
        show()
        scrollTo(SETTINGS_NOTIFICATIONS_OFF_ROW_TAG)
        rule.onNodeWithText(string(R.string.settings_notifications_off)).assertIsDisplayed()
        turnOn()
        answer(granted = false, showRationale = true)
        await { storage.notificationPermissionRequested() }
        turnOn()
        val second = shadowOf(activity).lastRequestedPermission
        answer(granted = false, showRationale = false)
        assertThat(nextStarted()).isNull()

        turnOn()

        assertAppNotificationSettings(nextStarted())
        assertThat(shadowOf(activity).lastRequestedPermission === second).isTrue()
        scrollTo(row(NotificationCategory.COOLDOWN_FINISHED))
        switchOf(NotificationCategory.COOLDOWN_FINISHED).assertIsOn()
    }

    @Test
    @Config(sdk = [31])
    fun onAndroidTwelveTurnOnOpensDenzsNotificationSettings() {
        shadowOf(manager).setNotificationsEnabled(false)
        show()
        scrollTo(SETTINGS_NOTIFICATIONS_OFF_ROW_TAG)
        rule.onNodeWithText(string(R.string.settings_notifications_off)).assertIsDisplayed()

        turnOn()

        assertAppNotificationSettings(nextStarted())
        assertThat(requestedPermissions()).isNull()
    }

    @Test
    @Config(shadows = [PromotingNotificationManager::class])
    fun withLiveUpdatesAllowedThereIsNoRowAboutThem() {
        show()
        scrollTo(row(NotificationCategory.PINNED_SESSION))

        assertThat(exists(SETTINGS_LIVE_UPDATES_ROW_TAG)).isFalse()
        rule.onNodeWithText(string(R.string.settings_live_updates_off)).assertDoesNotExist()
    }

    @Test
    fun withoutTheLiveUpdateSettingsScreenTheNotificationSettingsOpen() {
        show()
        scrollTo(SETTINGS_LIVE_UPDATES_ROW_TAG)
        rule.onNodeWithText(string(R.string.settings_live_updates_off)).assertIsDisplayed()
        shadowOf(context).checkActivities(true)
        shadowOf(context.packageManager).addActivityIfNotPresent(APP_SETTINGS)
        shadowOf(context.packageManager).addIntentFilterForActivity(
            APP_SETTINGS,
            IntentFilter(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )

        rule.onNodeWithText(string(R.string.settings_open_system_settings)).performClick()

        assertAppNotificationSettings(nextStarted())
    }

    @Test
    fun liveUpdatesTurnedOffOpenTheirSettings() {
        show()
        scrollTo(SETTINGS_LIVE_UPDATES_ROW_TAG)

        rule.onNodeWithText(string(R.string.settings_open_system_settings)).performClick()

        assertThat(nextStarted()?.action).isEqualTo(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp", fontScale = 2f)
    fun atTwiceTheFontSizeWhatAStyleMeansIsShownInFull() {
        show()
        scrollTo(row(NotificationCategory.WORKOUT_REMINDERS))

        val layouts = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText(string(R.string.settings_reminder_style_on_schedule_supporting), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }

        val layout = layouts.single()
        assertThat(layout.isLineEllipsized(0)).isFalse()
        assertThat(layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
            .isEqualTo(layout.layoutInput.text.length)
    }
}
