package dk.rohden.denz.gyms.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.portable.ui.ImportRequest
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.openedFile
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

private const val TIMEOUT_MILLIS = 10_000L
private const val URI = "content://files/Home.denz.json"

/** Gyms as files, from the screens. */
@RunWith(RobolectricTestRunner::class)
@Config(
    qualifiers = "w411dp-h891dp",
    shadows = [ShadowShareProvider::class],
    instrumentedPackages = ["androidx.core.content"],
)
class GymFileScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun seed() = data.seed()

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        rule.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun sharedGymOfTheRow(name: String): String {
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performSemanticsAction(SemanticsActions.OnClick)
        rule.showPlanTab(R.string.plan_tab_gyms).performSemanticsAction(SemanticsActions.OnClick)
        click(hasContentDescription(string(R.string.item_actions, name)))
        click(hasText(string(R.string.gym_export)))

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
        assertThat(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION).isNotEqualTo(0)
        return checkNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)).toString()
    }

    private fun gymNames(uri: String) =
        PortableJson.decode(ShadowShareProvider.bytes(context, uri)).gyms.map { it.name }

    @Test
    fun exportInTheRowActionsOpensTheShareSheetWithTheGym() {
        data.insert(gymRow("home", "Home", everythingAvailable = false))

        assertThat(gymNames(sharedGymOfTheRow("Home"))).containsExactly("Home")
    }

    @Test
    fun theDefaultGymCanBeExportedToo() {
        assertThat(gymNames(sharedGymOfTheRow("My gym"))).containsExactly("My gym")
    }

    @Test
    fun anOpenedGymFileIsPreviewedImportedAndOpened() {
        openedFile(URI, portableResource("v2/gym-configured.denz.json"))
        rule.showApp(masterData = data, importRequest = { ImportRequest(URI) })

        await(hasText("adds gym 'Home' with 2 equipment types"))
        assertThat(data.storedGyms().map { it.name }).containsExactly("My gym")

        click(hasText(string(R.string.import_action)) and hasClickAction())
        click(hasText(string(R.string.action_open)))

        await(hasText(string(R.string.gym_default_switch)))
        rule.onNode(hasText("Home") and hasSetTextAction()).assertExists()
        assertThat(data.storedGyms().map { it.name }.sorted()).containsExactly("Home", "My gym")
    }
}
