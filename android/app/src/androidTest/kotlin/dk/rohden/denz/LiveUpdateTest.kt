package dk.rohden.denz

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

private const val TIMEOUT_MILLIS = 20_000L
private const val PINNED_ID = 1
private const val EXERCISE = "Chest Press"
private const val WEIGHT_LABEL = "Weight"
private const val POLL_MILLIS = 100L

/** The pinned card as a real Android 16 or later takes it. */
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
@RunWith(AndroidJUnit4::class)
class LiveUpdateTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun allowNotifications() {
        InstrumentationRegistry
            .getInstrumentation()
            .uiAutomation
            .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun theCardOfARunningWorkoutIsPromotedCountsTimeAndOpensTheWorkoutWhenTapped() {
        val scenario = launch()
        startWorkoutWithAnExercise()
        try {
            composeRule.waitUntil(TIMEOUT_MILLIS) { card()?.text()?.contains("Set 1 of") == true }
            val card = checkNotNull(card())

            assertThat(card.hasPromotableCharacteristics()).isTrue()
            assertThat(card.flags and Notification.FLAG_PROMOTED_ONGOING != 0)
                .isEqualTo(manager.canPostPromotedNotifications())
            assertThat(card.extras.getString(Notification.EXTRA_TEMPLATE))
                .isEqualTo(Notification.ProgressStyle::class.java.name)
            assertThat(card.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)).isTrue()
            assertThat(card.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)).isFalse()

            scenario.close()
            card.contentIntent.send()

            await(hasText(context.getString(R.string.workout_set_done)))
        } finally {
            discard()
        }
        composeRule.waitUntil(TIMEOUT_MILLIS) { card() == null }
    }

    @Test
    fun setDoneAndSkipRestFromTheShadeChangeTheLogAndTheCardAndSetDoneCanBeUndoneInDenz() {
        val scenario = launch()
        startWorkoutWithAnExercise()
        try {
            enter(context.getString(R.string.workout_field_reps), "8")
            enter(WEIGHT_LABEL, "60")
            composeRule.waitForIdle()
            device.pressHome()

            tapInShade(context.getString(R.string.notification_pinned_set_done))
            awaitCardText { it.startsWith(context.getString(R.string.notification_pinned_rest)) && "Set 2 of" in it }

            tapInShade(context.getString(R.string.notification_pinned_skip_rest))
            awaitCardText { it.startsWith("Barbell") && "Set 2 of" in it }

            device.pressBack()
            checkNotNull(card()).contentIntent.send()
            val undo = hasText(context.getString(R.string.action_undo)) and hasClickAction()
            await(undo)
            await(hasContentDescription(context.getString(R.string.workout_status_completed)))
            composeRule.onNode(undo).performClick()

            awaitCardText { "Set 1 of" in it }
        } finally {
            device.pressBack()
            checkNotNull(card()).contentIntent.send()
            await(hasText(context.getString(R.string.workout_set_done)))
            discard()
            scenario.close()
        }
    }

    private fun enter(
        label: String,
        value: String,
    ) {
        val field = hasSetTextAction() and hasText(label, substring = true)
        await(field)
        composeRule.onNode(field).performScrollTo().performTextReplacement(value)
    }

    private fun tapInShade(label: String) {
        device.openNotification()
        val button = By.text(Pattern.compile(Pattern.quote(label), Pattern.CASE_INSENSITIVE))
        checkNotNull(device.wait(Until.findObject(button), TIMEOUT_MILLIS)) { "No $label in the shade" }.click()
    }

    private fun awaitCardText(condition: (String) -> Boolean) {
        val until = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
        while (card()?.text()?.let(condition) != true) {
            check(SystemClock.uptimeMillis() < until) { "The card reads ${card()?.text()}" }
            SystemClock.sleep(POLL_MILLIS)
        }
    }

    private fun card(): Notification? = manager.activeNotifications.firstOrNull { it.id == PINNED_ID }?.notification

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun launch(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(context, MainActivity::class.java),
        )

    private fun startWorkoutWithAnExercise() {
        val start = hasText(context.getString(R.string.workout_start_empty))
        await(start)
        composeRule.onNode(start).performScrollTo().performClick()
        val add = context.getString(R.string.workout_add_exercise)
        await(hasText(add))
        composeRule.onNodeWithText(add).performClick()
        await(hasText(context.getString(R.string.exercise_picker_title)))
        composeRule
            .onNode(hasSetTextAction() and hasText(context.getString(R.string.exercise_search_label)))
            .performTextReplacement(EXERCISE)
        val row = hasContentDescription(EXERCISE, substring = true) and hasClickAction() and hasAnyAncestor(isDialog())
        await(row)
        composeRule.onAllNodes(row)[0].performClick()
        await(hasText(context.getString(R.string.workout_set_done)))
    }

    private fun discard() {
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_more_options)).performClick()
        val discard = context.getString(R.string.workout_discard)
        await(hasText(discard))
        composeRule.onNodeWithText(discard).performClick()
    }

    private fun await(matcher: SemanticsMatcher) =
        composeRule.waitUntil(TIMEOUT_MILLIS) { composeRule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
}
