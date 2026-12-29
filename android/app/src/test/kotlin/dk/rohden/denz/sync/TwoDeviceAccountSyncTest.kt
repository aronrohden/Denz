package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.ACCOUNT_ID
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Unchanged syncs, untouched accounts and changing the account on a device. */
@RunWith(RobolectricTestRunner::class)
internal class TwoDeviceAccountSyncTest : TwoDeviceSyncFixture() {
    @Test
    fun aRunWithNothingToSyncSendsOneRequestAndChangesNothing() =
        runTest {
            signInBoth()
            later()
            phone.fixture.localUser.setDisplayName("Aron")
            sync(phone, phone)
            val before = phone.fixture.userData()
            val storedRows = server.rows()
            val requests = server.requests.size

            sync(phone)

            assertThat(server.requests.drop(requests).map { it.pushed }).isEqualTo(listOf(null))
            assertThat(phone.fixture.userData()).isEqualTo(before)
            assertThat(server.rows()).isEqualTo(storedRows)
        }

    @Test
    fun anUntouchedDeviceUploadsNothing() =
        runTest {
            phone.signIn()

            sync(phone)

            assertThat(server.pushes).isEmpty()
            assertThat(server.rows()).isEmpty()
        }

    @Test
    fun dataOfADeviceUsedWithAnotherAccountIsAllUploadedToIt() =
        runTest {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            sync(phone)
            val previous = server.rows(ACCOUNT_ID)
            phone.signOutKeepingData()

            later()
            phone.signIn("account-b")
            sync(phone)

            assertThat(
                server
                    .row("user_profile", accountId = "account-b")
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("Aron")
            assertThat(server.rows(ACCOUNT_ID)).isEqualTo(previous)
            assertThat(
                phone.fixture.database
                    .syncStateDao()
                    .find()
                    ?.accountId,
            ).isEqualTo("account-b")
        }
}
