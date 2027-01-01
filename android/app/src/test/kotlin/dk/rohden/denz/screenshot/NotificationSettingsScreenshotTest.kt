package dk.rohden.denz.screenshot

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.settings.ui.NotificationsUi
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.settings.ui.SETTINGS_LIVE_UPDATES_ROW_TAG
import dk.rohden.denz.settings.ui.SETTINGS_NOTIFICATIONS_OFF_ROW_TAG
import dk.rohden.denz.settings.ui.SETTINGS_REMINDER_TIME_ROW_TAG
import dk.rohden.denz.settings.ui.SettingsScreen
import dk.rohden.denz.settings.ui.SettingsUiState
import dk.rohden.denz.settings.ui.notificationRowTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class NotificationSettingsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun notificationsMatchTheirGoldenAndAreAccessible() {
        show(NotificationsUi(), SETTINGS_REMINDER_TIME_ROW_TAG)

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*reminderStyleAtTheSmallFontSize(case)))
        rule.captureMatrixScreenshot("SettingsNotifications", case)
    }

    @Test
    fun theCategoriesMatchTheirGoldenAndAreAccessible() {
        show(NotificationsUi(), notificationRowTag(NotificationCategory.BODY_METRICS))

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*reminderStyleAtTheSmallFontSize(case)))
        rule.captureMatrixScreenshot("SettingsNotificationCategories", case)
    }

    @Test
    fun whatAndroidTurnedOffMatchesItsGoldenAndIsAccessible() {
        show(
            NotificationsUi(
                channelsOff = setOf(NotificationCategory.WORKOUT_REMINDERS, NotificationCategory.PINNED_SESSION),
                permitted = false,
                liveUpdatesOff = true,
            ),
            SETTINGS_NOTIFICATIONS_OFF_ROW_TAG,
        )

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*reminderStyleAtTheSmallFontSize(case)))
        rule.captureMatrixScreenshot("SettingsNotificationsOff", case)
    }

    @Test
    fun aChannelThatAndroidTurnedOffMatchesItsGoldenAndIsAccessible() {
        show(
            NotificationsUi(channelsOff = setOf(NotificationCategory.PINNED_SESSION)),
            notificationRowTag(NotificationCategory.PINNED_SESSION),
        )

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*reminderStyleAtTheSmallFontSize(case)))
        rule.captureMatrixScreenshot("SettingsNotificationChannelOff", case)
    }

    @Test
    fun liveUpdatesThatAreOffMatchTheirGoldenAndAreAccessible() {
        show(NotificationsUi(liveUpdatesOff = true), SETTINGS_LIVE_UPDATES_ROW_TAG)

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*reminderStyleAtTheSmallFontSize(case)))
        rule.captureMatrixScreenshot("SettingsLiveUpdatesOff", case)
    }

    private fun show(
        notifications: NotificationsUi,
        scrollTo: String,
    ) {
        rule.setContent {
            MatrixHost {
                SettingsScreen(
                    uiState = SettingsUiState(versionName = "0.1.0", versionCode = 1, notifications = notifications),
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = {},
                    onPbMinRepsSelect = {},
                )
            }
        }
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(scrollTo))
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
