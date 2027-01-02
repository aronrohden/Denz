package dk.rohden.denz.home.ui

import androidx.lifecycle.SavedStateHandle
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.sync.TwoDeviceSyncFixture
import dk.rohden.denz.testing.FakeHomeSchedule
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.newTestScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
internal class HomeViewSyncTest : TwoDeviceSyncFixture() {
    private val scope = newTestScope()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun progressChosenOnThePhoneLeavesTheOtherPhoneOnCurrent() =
        runTest {
            signInBoth()
            val phoneHome = home(phone)
            val tabletHome = home(tablet)
            val uploaded = server.rows()
            later()

            phoneHome.selectView(HomeView.PROGRESS)
            sync(phone, tablet)

            assertThat(server.rows()).isEqualTo(uploaded)
            assertThat(tabletHome.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
        }

    private fun home(device: SyncDevice) =
        HomeViewModel(
            RepositoryHomeStores(device.fixture.localUser, device.fixture.preferences, device.fixture.device),
            scope,
            FakeHomeWorkouts(),
            FakeHomeSchedule(),
            SavedStateHandle(),
            observationScope = scope,
        )
}
