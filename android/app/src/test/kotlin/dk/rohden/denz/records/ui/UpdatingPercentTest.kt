package dk.rohden.denz.records.ui

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.records.RecomputeStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpdatingPercentTest {
    private val status = MutableStateFlow<RecomputeStatus>(RecomputeStatus.Idle)

    @Test
    fun theProgressShowsOnlyOnceARecalculationRunsLong() =
        runTest {
            status.updatingPercent().test {
                assertThat(awaitItem()).isNull()

                status.value = RecomputeStatus.Running(0, 4)
                advanceTimeBy(300)
                expectNoEvents()
                runCurrent()
                assertThat(awaitItem()).isEqualTo(0)

                // Once shown, further progress does not wait again.
                status.value = RecomputeStatus.Running(2, 5)
                runCurrent()
                assertThat(awaitItem()).isEqualTo(40)

                status.value = RecomputeStatus.Idle
                assertThat(awaitItem()).isNull()
            }
        }

    @Test
    fun aShortRecalculationIsNeverShown() =
        runTest {
            status.updatingPercent().test {
                assertThat(awaitItem()).isNull()

                status.value = RecomputeStatus.Running(0, 4)
                advanceTimeBy(200)
                status.value = RecomputeStatus.Idle
                advanceTimeBy(1_000)

                expectNoEvents()
            }
        }
}
