package dk.rohden.denz.programs.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.insertSplit
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.portableResource
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val URI = "content://files/plan.denz.json"

/** Sharing a plan and adding a file to it, from the screens of the app over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(
    qualifiers = "w411dp-h891dp",
    shadows = [ShadowShareProvider::class],
    instrumentedPackages = ["androidx.core.content"],
)
class PlanFileScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun seed() = data.seed()

    /** Stands for the system file picker, in which the user chooses the one file. */
    private val picker =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) {
                        dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(Uri.parse(URI)))
                    }
                }
        }

    // As openProgram does, with the picker in the place of the system's.
    private fun open(name: String) {
        rule.showApp(
            masterData = data,
            setContent = { content ->
                rule.setContent {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { content() }
                }
            },
        )
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_programs).performClick()
        rule.await(hasText(name))
        rule.onNodeWithText(name).performClick()
        rule.await(isHeading() and hasText(name))
        rule.await(hasText(string(R.string.program_day, 1)))
    }

    private fun picks(file: String) = openedFile(URI, portableResource("v3/$file.denz.json"))

    private fun sharedRoot(): String {
        var chooser: Intent? = null
        rule.waitUntil(10_000L) {
            rule.waitForIdle()
            chooser = shadowOf(rule.activity).nextStartedActivity ?: chooser
            chooser != null
        }
        assertThat(chooser?.action).isEqualTo(Intent.ACTION_CHOOSER)
        val send = checkNotNull(IntentCompat.getParcelableExtra(chooser!!, Intent.EXTRA_INTENT, Intent::class.java))
        val uri = checkNotNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        val bytes = ShadowShareProvider.bytes(rule.activity, uri.toString())
        return checkNotNull(PortableJson.decode(bytes).root).type
    }

    private fun overflow(action: Int) {
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.await(hasText(string(action)))
        rule.onNodeWithText(string(action)).performClick()
        rule.waitForIdle()
    }

    private fun openSession() {
        rule.showItem(hasText("Push", substring = true))
        rule.onNode(hasText("Push", substring = true)).performSemanticsAction(SemanticsActions.OnClick)
        rule.await(hasText(string(R.string.program_add_from_file)))
    }

    private fun importThePickedFile() {
        val button = hasText(string(R.string.import_action)) and hasClickAction()
        rule.await(button)
        rule.onNode(button).performClick()
        rule.await(hasText(string(R.string.action_undo)))
    }

    private fun blocks() =
        data
            .storedPlan()
            .phases
            .first()
            .days
            .first()
            .sessions
            .map { it.blocks.size }

    @Test
    fun aProgramShowsWhoItIsByAndIsSharedAsAFile() {
        data.insertSplit(creditName = "Alice")

        open("My split")

        rule.await(hasText("By Alice"))
        overflow(R.string.action_share)
        assertThat(sharedRoot()).isEqualTo("program")
    }

    @Test
    fun aProgramOfTheUsersOwnHasNoCreditLine() {
        data.insertSplit()

        open("My split")

        assertThat(rule.onAllNodes(hasText("By ", substring = true)).fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun aPhaseAndASessionAreSharedFromTheirRows() {
        data.insertSplit()
        data.insertPhases(phaseRow("peak", "split", 1, "Peak"))
        open("My split")

        rule.choose("Base", R.string.action_share)
        assertThat(sharedRoot()).isEqualTo("routine")
        rule.choose(
            ApplicationProvider.getApplicationContext<Context>().getString(
                R.string.program_session_of_day,
                "Push",
                string(R.string.program_day, 1),
            ),
            R.string.action_share,
        )
        assertThat(sharedRoot()).isEqualTo("session")
    }

    @Test
    fun aBlockIsSharedFromItsRow() {
        data.insertSplit()
        open("My split")
        openSession()

        val actions =
            hasContentDescription("Actions for", substring = true) and
                hasContentDescription("Chest Press", substring = true)
        rule.await(actions)
        rule.onAllNodes(actions)[0].performSemanticsAction(SemanticsActions.OnClick)
        rule.await(hasText(string(R.string.action_share)))
        rule.onNodeWithText(string(R.string.action_share)).performClick()

        assertThat(sharedRoot()).isEqualTo("exercise_block")
    }

    @Test
    fun addFromFileOnASessionAddsTheBlockAtItsEnd() {
        data.insertSplit()
        picks("exercise-block")
        open("My split")
        openSession()

        rule.onNodeWithText(string(R.string.program_add_from_file)).performScrollTo().performClick()
        importThePickedFile()

        assertThat(blocks()).containsExactly(4)
    }

    @Test
    fun addFromFileOnADayAddsTheSessionToIt() {
        data.insertSplit()
        picks("session")
        open("My split")

        rule.choose(string(R.string.program_day, 1), R.string.program_add_from_file)
        importThePickedFile()

        assertThat(blocks()).containsExactly(3, 3)
    }

    @Test
    fun addFromFileOnTheProgramAddsThePhaseToIt() {
        data.insertSplit()
        picks("routine")
        open("My split")

        overflow(R.string.program_add_from_file)
        importThePickedFile()

        assertThat(data.storedPlan().phases.size).isEqualTo(2)
    }

    @Test
    fun aProgramFileCannotBeAddedToASessionAndNothingIsSaved() {
        data.insertSplit()
        picks("program")
        open("My split")
        openSession()

        rule.onNodeWithText(string(R.string.program_add_from_file)).performScrollTo().performClick()

        rule.await(hasText(string(R.string.import_cannot_add_here)))
        assertThat(data.storedPrograms().map { it.id }).containsExactly("split")
        assertThat(blocks()).containsExactly(3)
    }
}
