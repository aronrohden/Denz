package dk.rohden.denz.portable

import android.app.Instrumentation
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNotSameInstanceAs
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val TIMEOUT_MILLIS = 20_000L
private const val MOVEMENT = "Landmine Press"
private val FILE =
    """
    {"format": "denz.share", "schemaVersion": 1, "root": {"type": "exercise", "ref": "x1"},
     "exercises": [{"ref": "x1", "movement": "$MOVEMENT", "variations": [], "trackingType": "reps",
                    "muscles": [], "cooldownSeconds": 90, "options": []}]}
    """.trimIndent()

/** Another app asks Denz to open or take a file. The file is served by Denz's own provider, as any `content` URI. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class OpenFileTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val file =
        File(context.cacheDir, "share/opened.denz.json").apply {
            parentFile?.mkdirs()
            writeText(FILE)
        }
    private val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)

    @After
    fun removeFile() {
        file.delete()
    }

    private fun view() =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/json")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setPackage(context.packageName)

    private fun send() =
        Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setPackage(context.packageName)

    private fun string(id: Int) = context.getString(id)

    private fun waitForTheImport() {
        rule.waitUntilAtLeastOneExists(hasText(MOVEMENT), TIMEOUT_MILLIS)
        rule.onNode(isHeading() and hasText(string(R.string.import_title))).assertExists()
    }

    private fun close() = rule.onNodeWithContentDescription(string(R.string.import_close)).performClick()

    private fun resolved(intent: Intent) =
        context.packageManager
            .queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            ).map { it.activityInfo.name }

    @Test
    fun aFileOpenedFromAFileManagerShowsItsImport() {
        assertThat(resolved(view())).contains(MainActivity::class.java.name)

        ActivityScenario.launch<MainActivity>(view()).use { waitForTheImport() }
    }

    @Test
    fun aFileSharedToDenzShowsItsImport() {
        assertThat(resolved(send())).contains(MainActivity::class.java.name)

        ActivityScenario.launch<MainActivity>(send()).use { waitForTheImport() }
    }

    @Test
    fun aRecreatedImportIsNotOpenedASecondTime() {
        ActivityScenario.launch<MainActivity>(view()).use { scenario ->
            waitForTheImport()

            scenario.recreate()
            waitForTheImport()
            close()

            // Closing the one import leaves nothing of the instance.
            rule.waitUntil(TIMEOUT_MILLIS) { scenario.state == Lifecycle.State.DESTROYED }
        }
    }

    @Test
    fun anImportedAndOpenedExerciseIsNotImportedAgainAfterRecreation() {
        ActivityScenario.launch<MainActivity>(view()).use { scenario ->
            waitForTheImport()
            rule.onNode(hasText(string(R.string.import_action)) and hasClickAction()).performClick()
            rule.waitUntilAtLeastOneExists(hasText(string(R.string.action_open)), TIMEOUT_MILLIS)
            rule.onNodeWithText(string(R.string.action_open)).performClick()
            val editor = isHeading() and hasText(string(R.string.exercise_title))
            rule.waitUntilAtLeastOneExists(editor, TIMEOUT_MILLIS)

            scenario.recreate()

            rule.waitUntilAtLeastOneExists(editor, TIMEOUT_MILLIS)
            rule.onNode(isHeading() and hasText(string(R.string.import_title))).assertDoesNotExist()
        }
    }

    @Test
    fun aRunningDenzScreenIsLeftAsItIs() = openOnTopOfARunningScreen(view())

    // Some apps ask for a new task, which puts the import on top of the running Denz screen.
    @Test
    fun aRunningDenzScreenIsLeftAsItIsWhenANewTaskIsAskedFor() =
        openOnTopOfARunningScreen(view().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun openOnTopOfARunningScreen(intent: Intent) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val profile = string(R.string.profile_title)
            rule.waitUntilAtLeastOneExists(hasText(profile), TIMEOUT_MILLIS)
            rule.onNodeWithText(profile).performClick()
            rule.waitUntilAtLeastOneExists(hasText(string(R.string.profile_import_file)), TIMEOUT_MILLIS)
            lateinit var running: MainActivity
            scenario.onActivity { running = it }
            val monitor = Instrumentation.ActivityMonitor(MainActivity::class.java.name, null, false)
            instrumentation.addMonitor(monitor)

            scenario.onActivity { it.startActivity(intent) }
            val importing = instrumentation.waitForMonitorWithTimeout(monitor, TIMEOUT_MILLIS)
            instrumentation.removeMonitor(monitor)

            assertThat(importing).isNotNull().isNotSameInstanceAs(running)
            waitForTheImport()
            close()
            // Until the running screen is back, there can be no screen at all to search.
            rule.waitUntil(TIMEOUT_MILLIS) { scenario.state == Lifecycle.State.RESUMED }
            rule.waitUntilAtLeastOneExists(hasText(string(R.string.profile_import_file)), TIMEOUT_MILLIS)
            rule.onNode(hasContentDescription(string(R.string.action_settings))).assertExists()
            assertThat(running.isDestroyed).isFalse()
        }
    }
}
