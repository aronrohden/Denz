package dk.rohden.denz

import android.Manifest
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.rohden.denz.workout.ui.REST_PANEL_TAG
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

private const val TIMEOUT_MILLIS = 20_000L

/**
 * A seed and verify pair, run in order. Android Test Orchestrator ends the app process after the first, with a
 * workout running and a value just typed, and the second reads what the storage kept.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class WorkoutProcessKillOrchestratorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @get:Rule
    val composeRule = createEmptyComposeRule()

    // The first workout start asks for the notification permission, whose dialog would cover the workout.
    @Before
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry
                .getInstrumentation()
                .uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @Test
    fun test01_startAWorkoutAndType() {
        val activity = launch()
        val start = context.getString(R.string.workout_start_empty)
        awaitText(start)
        composeRule.onNodeWithText(start).performScrollTo().performClick()
        val add = context.getString(R.string.workout_add_exercise)
        awaitText(add)
        composeRule.onNodeWithText(add).performClick()
        awaitText(context.getString(R.string.exercise_picker_title))
        composeRule
            .onNode(hasSetTextAction() and hasText(context.getString(R.string.exercise_search_label)))
            .performTextReplacement(EXERCISE)
        val row = hasContentDescription(EXERCISE, substring = true) and hasClickAction() and hasAnyAncestor(isDialog())
        await(row)
        composeRule.onAllNodes(row)[0].performClick()
        val weight = hasSetTextAction() and hasText("Weight", substring = true)
        await(weight)
        enter(weight, FIRST_WEIGHT)
        val reps = hasSetTextAction() and hasText(context.getString(R.string.workout_field_reps))
        enter(reps, "8")
        composeRule.onNodeWithText(context.getString(R.string.workout_set_done)).performClick()
        val extend = context.getString(R.string.workout_rest_extend)
        awaitText(extend)
        // Long enough that the rest still runs when the next process has started.
        repeat(EXTENSIONS) { composeRule.onNodeWithText(extend).performClick() }
        // The panel names the next set once the fields are that set's.
        await(hasText(context.getString(R.string.workout_rest_next, "").trim(), substring = true))
        await(weight)
        enter(weight, TYPED)

        // Leaving the app stores what is still being typed.
        activity.moveToState(Lifecycle.State.CREATED)
        composeRule.waitUntil(TIMEOUT_MILLIS) { storedWeights() > 1 }
    }

    @Test
    fun test02_theWorkoutIsBackWithWhatWasTypedAndTheRunningRest() {
        try {
            launch()
            val resume = context.getString(R.string.workout_resume, "").trim()
            await(hasText(resume, substring = true) and hasClickAction())
            composeRule.onNode(hasText(resume, substring = true) and hasClickAction()).performClick()

            await(hasTestTag(REST_PANEL_TAG))
            await(hasSetTextAction() and hasText(TYPED))
            await(hasContentDescription(EXERCISE, substring = true))
        } finally {
            database().use { it.execSQL("UPDATE workout_log SET deleted_at = ?", arrayOf(System.currentTimeMillis())) }
        }
    }

    private fun launch(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClass(context, MainActivity::class.java),
        )

    // Without the focus that performTextReplacement takes: a keyboard that is still starting can write the field's old
    // text back over what was set.
    private fun enter(
        field: SemanticsMatcher,
        text: String,
    ) {
        composeRule.onNode(field).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        composeRule.waitForIdle()
    }

    private fun await(matcher: SemanticsMatcher) =
        composeRule.waitUntil(TIMEOUT_MILLIS) { composeRule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitText(text: String) =
        composeRule.waitUntil(TIMEOUT_MILLIS) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun storedWeights(): Int =
        database().use { database ->
            database.rawQuery("SELECT COUNT(DISTINCT weight_kg) FROM workout_set", null).use {
                it.moveToFirst()
                it.getInt(0)
            }
        }

    private fun database(): SQLiteDatabase =
        SQLiteDatabase.openDatabase(context.getDatabasePath("denz.db").path, null, SQLiteDatabase.OPEN_READWRITE)

    private companion object {
        const val EXERCISE = "Chest Press"
        const val TYPED = "62.5"
        const val FIRST_WEIGHT = "60"
        const val EXTENSIONS = 8
    }
}
