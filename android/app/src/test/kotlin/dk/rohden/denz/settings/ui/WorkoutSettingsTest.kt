package dk.rohden.denz.settings.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.workout.AutoFinishSettings
import dk.rohden.denz.testing.HomeStorage
import dk.rohden.denz.testing.string
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L

/** The Workout section of Settings over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutSettingsTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val storage by lazy { HomeStorage(folder.newFolder()) }

    @After
    fun close() {
        storage.close()
    }

    private fun show() {
        rule.setContent {
            val viewModel = remember { storage.settingsViewModel() }
            DenzTheme { SettingsRoute(viewModel, onNavigateUp = {}, onOpenLicences = {}) }
        }
    }

    private fun scrollTo(tag: String) {
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(tag))
    }

    private fun toggle(tag: String) {
        scrollTo(tag)
        rule.onNodeWithTag(tag).performClick()
    }

    private fun awaitStored(condition: () -> Boolean) =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            condition()
        }

    private val decrease get() =
        string(R.string.stepper_decrease, string(R.string.settings_auto_finish_timeout))

    @Test
    fun everyRuleAndBothDeviceSettingsAreOnWithAThreeHourTimeout() {
        show()

        listOf(
            SETTINGS_AFTER_INACTIVITY_ROW_TAG,
            SETTINGS_AT_MIDNIGHT_ROW_TAG,
            SETTINGS_NEW_START_ROW_TAG,
            SETTINGS_KEEP_SCREEN_ON_ROW_TAG,
            SETTINGS_HAPTICS_ROW_TAG,
        ).forEach {
            scrollTo(it)
            rule.onNodeWithTag(it).assertIsOn()
        }
        assertThat(storage.storedAutoFinish()).isEqualTo(AutoFinishSettings(timeout = Duration.ofHours(3)))
    }

    @Test
    fun theRestEndVibratesByDefaultAndPlaysNoSound() {
        show()

        scrollTo(SETTINGS_REST_VIBRATE_ROW_TAG)
        rule.onNodeWithTag(SETTINGS_REST_VIBRATE_ROW_TAG).assertIsOn()
        scrollTo(SETTINGS_REST_SOUND_ROW_TAG)
        rule.onNodeWithTag(SETTINGS_REST_SOUND_ROW_TAG).assertIsOff()
    }

    @Test
    fun theRestEndSettingsAreStoredOnThisDeviceOnlyAndChangeNoSyncedRow() {
        show()
        rule.waitForIdle()
        val synced = storage.storedRoomEdits()

        toggle(SETTINGS_REST_VIBRATE_ROW_TAG)
        rule.onNodeWithTag(SETTINGS_REST_VIBRATE_ROW_TAG).assertIsOff()
        toggle(SETTINGS_REST_SOUND_ROW_TAG)
        rule.onNodeWithTag(SETTINGS_REST_SOUND_ROW_TAG).assertIsOn()

        awaitStored {
            !storage.storedDevicePreferences().restEndVibrate && storage.storedDevicePreferences().restEndSound
        }
        storage.drainEdits()
        assertThat(storage.storedRoomEdits()).isEqualTo(synced)
    }

    @Test
    fun theTimeoutStepsByHalfAnHourAndIsStoredAtOnce() {
        show()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasContentDescription(decrease))

        repeat(3) { rule.onNodeWithContentDescription(decrease).performClick() }

        awaitStored { storage.storedAutoFinish().timeout == Duration.ofMinutes(90) }
    }

    @Test
    fun turningARuleOffStoresItAndATimeoutCannotBeChangedWhileItsRuleIsOff() {
        show()

        toggle(SETTINGS_AT_MIDNIGHT_ROW_TAG)
        toggle(SETTINGS_NEW_START_ROW_TAG)
        toggle(SETTINGS_AFTER_INACTIVITY_ROW_TAG)

        awaitStored {
            storage.storedAutoFinish() ==
                AutoFinishSettings(afterInactivity = false, atMidnight = false, onNewStart = false)
        }
        rule.onNodeWithTag(SETTINGS_AFTER_INACTIVITY_ROW_TAG).assertIsOff()
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasContentDescription(decrease))
        rule.onNodeWithContentDescription(decrease).assertIsNotEnabled()
    }

    @Test
    fun theDeviceSettingsAreStoredOnThisDevice() {
        show()

        toggle(SETTINGS_KEEP_SCREEN_ON_ROW_TAG)
        toggle(SETTINGS_HAPTICS_ROW_TAG)

        awaitStored {
            !storage.storedDevicePreferences().keepScreenOnDuringWorkouts &&
                !storage.storedDevicePreferences().setDoneHaptics
        }
        assertThat(storage.storedDevicePreferences().welcomeCardHandled).isFalse()
    }
}
