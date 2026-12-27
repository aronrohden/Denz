package dk.rohden.denz.exercises.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val TIMEOUT_MILLIS = 10_000L

// Sorts first, so that its row is on screen without scrolling.
private const val EXERCISE = "Aaa Press"

@RunWith(RobolectricTestRunner::class)
@Config(
    qualifiers = "h900dp",
    shadows = [ShadowShareProvider::class],
    instrumentedPackages = ["androidx.core.content"],
)
class ShareExerciseScreensTest {
    @get:Rule(order = 1)
    val rule = createComposeRule()

    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @Before
    fun seed() {
        data.seed()
        data.exerciseRepository.saveMovement(
            "press",
            EXERCISE,
            NewExercise(
                options =
                    listOf(
                        NewOption("press-bar", MasterDataFixture.equipmentId("barbell"), Known.TOTAL_INCL_BAR, 0),
                    ),
            ),
        )
        data.awaitWrites()
    }

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun click(label: Int) = click(hasText(string(label)))

    private fun offersShare() = rule.onAllNodes(hasText(string(R.string.action_share))).fetchSemanticsNodes().size

    private fun openPlan() {
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun openRowActions(name: String) = click(hasContentDescription(string(R.string.item_actions, name)))

    private fun openEditor(name: String) {
        click(hasContentDescription(name))
        await(hasText(string(R.string.exercise_movement)))
    }

    private fun openOverflow() = click(hasContentDescription(string(R.string.action_more_options)))

    private fun assertShareSheetOpensWith(fileName: String) {
        val application = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        var chooser: Intent? = null
        rule.waitUntil(TIMEOUT_MILLIS) {
            // The file is made on background threads, which answer on the main looper.
            shadowOf(Looper.getMainLooper()).idle()
            chooser = chooser ?: application.nextStartedActivity
            chooser != null
        }
        assertThat(chooser?.action).isEqualTo(Intent.ACTION_CHOOSER)
        val send = checkNotNull(chooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertThat(send.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(send.type).isEqualTo("application/json")
        val stream = checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertThat(stream.lastPathSegment).isEqualTo(fileName)
        assertThat(send.clipData?.getItemAt(0)?.uri).isEqualTo(stream)
        assertThat(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)
    }

    @Test
    fun shareInTheRowActionsOpensTheShareSheetWithTheFile() {
        openPlan()
        openRowActions(EXERCISE)

        click(R.string.action_share)

        assertShareSheetOpensWith("$EXERCISE.denz.json")
    }

    @Test
    fun shareInTheEditorMenuOpensTheShareSheetWithTheFile() {
        openPlan()
        openEditor(EXERCISE)
        openOverflow()

        click(R.string.action_share)

        assertShareSheetOpensWith("$EXERCISE.denz.json")
    }

    @Test
    fun anUnsupportedExerciseOffersNoShare() {
        data.update(checkNotNull(data.exerciseRow("press")).copy(trackingType = "telepathy"))
        openPlan()
        openRowActions(EXERCISE)
        await(hasText(string(R.string.action_archive)))
        assertThat(offersShare()).isEqualTo(0)
    }

    @Test
    fun anArchivedExerciseOffersNoShare() {
        data.update(checkNotNull(data.exerciseRow("press")).copy(archived = true))
        openPlan()
        click(R.string.exercise_filter_archived)
        openRowActions(EXERCISE)
        await(hasText(string(R.string.action_restore)))
        assertThat(offersShare()).isEqualTo(0)
        click(R.string.action_restore)
    }

    @Test
    fun theEditorOfAnArchivedExerciseHasNoShareMenu() {
        data.update(checkNotNull(data.exerciseRow("press")).copy(archived = true))
        openPlan()
        click(R.string.exercise_filter_archived)
        openEditor(EXERCISE)

        val menus = rule.onAllNodes(hasContentDescription(string(R.string.action_more_options)))
        assertThat(menus.fetchSemanticsNodes().size).isEqualTo(0)
    }

    @Test
    fun theMenuOfAManagementListOffersNoShare() {
        openPlan()
        openOverflow()
        click(R.string.plan_manage_muscle_groups)
        openRowActions("Abs")
        await(hasText(string(R.string.action_archive)))
        assertThat(offersShare()).isEqualTo(0)
    }
}
