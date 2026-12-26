package dk.rohden.denz.navigation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.app.ActivityOptionsCompat
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.portable.ui.ImportRequest
import dk.rohden.denz.profile.ui.PROFILE_CONTENT_TAG
import dk.rohden.denz.testing.StalledStream
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.portableResource
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// A space in the name checks that the URI survives the route.
private const val URI = "content://files/Landmine%20Press.denz.json"
private const val TIMEOUT_MILLIS = 10_000L

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ImportNavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** Stands for the system file picker: [picked] is what the user chooses in it. */
    private class Picker(
        private val picked: Uri?,
    ) : ActivityResultRegistryOwner {
        val asked = mutableListOf<List<String>>()

        override val activityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    asked += (input as Array<*>).map { it.toString() }
                    val result = if (picked == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
                    dispatchResult(requestCode, result, Intent().setData(picked))
                }
            }
    }

    private fun showAppWith(picker: Picker) =
        rule.showApp(
            setContent = { content ->
                rule.setContent {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { content() }
                }
            },
        )

    private fun openedElsewhere() = openedFile(URI, portableResource("v1/exercise.denz.json"))

    private fun waitForTheFile() = rule.waitUntilAtLeastOneExists(hasText("Chest Press"), TIMEOUT_MILLIS)

    private fun pickFromProfile() {
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithTag(PROFILE_CONTENT_TAG).performScrollToNode(hasText(string(R.string.profile_import_file)))
        rule.onNodeWithText(string(R.string.profile_import_file)).performClick()
    }

    @Test
    fun aFilePickedFromProfileOpensTheImportScreenAndBackReturns() {
        openedElsewhere()
        val picker = Picker(Uri.parse(URI))
        val app = showAppWith(picker)

        pickFromProfile()
        waitForTheFile()

        assertThat(picker.asked.single()).containsExactly("application/json", "application/octet-stream")
        rule.screenTitle(R.string.import_title).assertIsDisplayed()
        rule.navigationItems().assertCountEquals(0)

        rule.runOnIdle { app.backDispatcher.onBackPressed() }

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
        assertThat(rule.activity.isFinishing).isFalse()
    }

    @Test
    fun backWhileTheFileIsReadReturnsToProfileAtOnce() {
        val stalled = StalledStream()
        openedFile(URI) { stalled }
        val app = showAppWith(Picker(Uri.parse(URI)))
        pickFromProfile()
        rule.waitUntilAtLeastOneExists(hasText(string(R.string.import_reading)), TIMEOUT_MILLIS)

        rule.runOnIdle { app.backDispatcher.onBackPressed() }

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.runOnIdle { assertThat(app.navController.countInBackStack<ImportRoute>()).isEqualTo(0) }
        stalled.release()
    }

    @Test
    fun aCancelledPickerLeavesProfileAsItWas() {
        val app = showAppWith(Picker(picked = null))

        pickFromProfile()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.runOnIdle { assertThat(app.navController.countInBackStack<ImportRoute>()).isEqualTo(0) }
    }

    @Test
    fun closingAPickedFileReturnsToProfile() {
        openedElsewhere()
        showAppWith(Picker(Uri.parse(URI)))
        pickFromProfile()
        waitForTheFile()

        rule.onNodeWithContentDescription(string(R.string.import_close)).performClick()

        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        assertThat(rule.activity.isFinishing).isFalse()
    }

    @Test
    fun aFileFromAnotherAppIsAllThatTheScreenHoldsAndClosingFinishesIt() {
        openedElsewhere()
        val app = rule.showApp(importRequest = { ImportRequest(URI) })
        waitForTheFile()

        rule.navigationItems().assertCountEquals(0)
        rule.screenTitle(R.string.home_title).assertDoesNotExist()
        // Nothing takes the system's back, so it closes the activity.
        rule.runOnIdle { assertThat(app.backDispatcher.hasEnabledCallbacks()).isFalse() }

        rule.onNodeWithContentDescription(string(R.string.import_close)).performClick()

        assertThat(rule.activity.isFinishing).isTrue()
    }

    @Test
    fun aRestoredScreenShowsTheSameImportOnceWithoutBeingAskedAgain() {
        openedElsewhere()
        var request: ImportRequest? = ImportRequest(URI)
        val restoration = StateRestorationTester(rule)
        val app = rule.showApp(setContent = restoration::setContent, importRequest = { request })
        waitForTheFile()
        request = null

        restoration.emulateSavedInstanceStateRestore()
        waitForTheFile()

        rule.navigationItems().assertCountEquals(0)
        rule.runOnIdle { assertThat(app.navController.countInBackStack<ImportRoute>()).isEqualTo(1) }
    }

    @Test
    fun aRefusedFileIsShownWithItsReason() {
        openedFile(URI, portableResource("hostile/not-denz.json"))
        rule.showApp(importRequest = { ImportRequest(URI) })

        rule.waitUntilAtLeastOneExists(hasText(string(R.string.import_not_denz)), TIMEOUT_MILLIS)
    }

    @Test
    fun anIntentWithoutAUsableFileSaysThatItCannotBeOpened() {
        rule.showApp(importRequest = { ImportRequest(null) })

        rule.waitUntilAtLeastOneExists(hasText(string(R.string.import_cannot_open)), TIMEOUT_MILLIS)
    }
}
