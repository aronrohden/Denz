package dk.rohden.denz.navigation

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.screenshot.Device
import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.sync.data.SyncStatusRepository
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.emptyCalendarViewModel
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.rememberProfileViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.RuntimeEnvironment
import java.time.Duration

private const val DOT = "Profile, sync needs attention"

/** The Profile navigation item, in the bar and in the rail, fed by the real status as `MainActivity` feeds it. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SyncAttentionDotTest(
    private val window: Device,
) {
    init {
        RuntimeEnvironment.setQualifiers("w${window.widthDp}dp-h${window.heightDp}dp")
    }

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private lateinit var device: SyncDevice
    private lateinit var statuses: SyncStatusRepository

    @Before
    fun open() {
        device = SyncDevice(folder.root, server)
        statuses = device.statuses()
    }

    @After
    fun close() = device.close()

    @Test
    fun anErrorShowsTheDotOnEveryTopLevelDestination() {
        signInAndSync()
        show()
        runBlocking { device.fixture.repository.sessionRefused(ACCOUNT_ID) }

        awaitDot()

        listOf(R.string.plan_title, R.string.profile_title, R.string.home_title).forEach { destination ->
            rule.navigationItem(destination).performClick()

            rule.navigationItem(R.string.profile_title).assert(hasContentDescription(DOT))
        }
        rule.onAllNodesWithContentDescription(DOT).assertCountEquals(1)
    }

    @Test
    fun moreThanADayWithoutASyncShowsTheDot() {
        signInAndSync()
        device.clock.advance(Duration.ofHours(25))

        show()

        awaitDot()
        rule.navigationItem(R.string.profile_title).assert(hasContentDescription(DOT))
    }

    @Test
    fun aSyncTwoHoursAgoWithoutAnErrorShowsNoDot() {
        signInAndSync()
        device.clock.advance(Duration.ofHours(2))

        show()

        runBlocking {
            assertThat(statuses.status.first { it != SyncStatus.Hidden })
                .isEqualTo(SyncStatus.Synced(Duration.ofHours(2)))
        }
        rule.waitForIdle()
        assertThat(statuses.attention.value).isFalse()
        rule.onAllNodesWithContentDescription(DOT).assertCountEquals(0)
    }

    @Test
    fun signedOutThereIsNoDot() {
        show()

        rule.waitForIdle()
        rule.onAllNodesWithContentDescription(DOT).assertCountEquals(0)
    }

    private fun signInAndSync() =
        runBlocking {
            device.signIn()
            device.sync()
        }

    private fun show() {
        rule.setContent {
            val attention by statuses.attention.collectAsStateWithLifecycle()
            val home = rememberHomeViewModel()
            val profile = rememberProfileViewModel()
            DenzTheme {
                ProvideRegionalSettings {
                    DenzApp(
                        syncNeedsAttention = attention,
                        homeViewModelProvider = { home },
                        profileViewModelProvider = { profile },
                        exercisesViewModelProvider = { emptyExercisesViewModel() },
                        gymsViewModelProvider = { emptyGymsViewModel() },
                        programsViewModelProvider = { emptyProgramsViewModel() },
                        calendarViewModelProvider = { emptyCalendarViewModel() },
                    )
                }
            }
        }
    }

    private fun awaitDot() {
        rule.waitUntil(timeoutMillis = 5_000) { statuses.attention.value }
        rule.waitForIdle()
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun windows(): List<Device> = Device.entries
    }
}
