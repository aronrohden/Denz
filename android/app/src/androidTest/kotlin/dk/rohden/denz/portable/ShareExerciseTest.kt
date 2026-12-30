package dk.rohden.denz.portable

import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.domain.portable.PortableJson
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicReference

private const val TIMEOUT_MILLIS = 20_000L
private const val EXERCISE = "Back Squat"

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShareExerciseTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val chooser = AtomicReference<Intent>()

    // Catches the share sheet instead of showing it.
    private val monitor =
        object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                chooser.set(intent)
                return Instrumentation.ActivityResult(0, null)
            }
        }.also(instrumentation::addMonitor)

    @After
    fun removeMonitor() = instrumentation.removeMonitor(monitor)

    @Test
    fun shareHandsTheShareSheetAReadableStream() {
        val actions = context.getString(R.string.item_actions, EXERCISE)
        rule.onNodeWithText(context.getString(R.string.plan_title)).performClick()
        rule.onNodeWithText(context.getString(R.string.plan_tab_exercises)).performClick()
        val searchField = hasSetTextAction() and hasText(context.getString(R.string.exercise_search_label))
        rule.waitUntilAtLeastOneExists(searchField, TIMEOUT_MILLIS)
        rule.onNode(searchField).performTextReplacement(EXERCISE)
        rule.waitUntilAtLeastOneExists(hasContentDescription(actions), TIMEOUT_MILLIS)
        rule.onNodeWithContentDescription(actions).performClick()
        rule.waitUntilAtLeastOneExists(hasText(context.getString(R.string.action_share)), TIMEOUT_MILLIS)
        rule.onNodeWithText(context.getString(R.string.action_share)).performClick()

        rule.waitUntil(TIMEOUT_MILLIS) { chooser.get() != null }

        val send = checkNotNull(chooser.get().getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        val stream = checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertThat(send.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)
        assertThat(stream.scheme).isEqualTo("content")
        assertThat(stream.lastPathSegment).isEqualTo("$EXERCISE.denz.json")
        val bytes = checkNotNull(context.contentResolver.openInputStream(stream)).use { it.readBytes() }
        assertThat(
            PortableJson
                .decode(bytes)
                .exercises
                .single()
                .movement,
        ).isEqualTo(EXERCISE)
    }

    @Test
    fun theFileProviderGivesNothingOutsideTheShareFolder() {
        val elsewhere = File(context.cacheDir, "elsewhere.txt")

        assertThrows(IllegalArgumentException::class.java) {
            FileProvider.getUriForFile(context, "${context.packageName}.share", elsewhere)
        }
    }
}
