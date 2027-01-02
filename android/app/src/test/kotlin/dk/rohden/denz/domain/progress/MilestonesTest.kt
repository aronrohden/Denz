package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.progress.MilestoneKind.DISTANCE
import dk.rohden.denz.domain.progress.MilestoneKind.VOLUME
import org.junit.Test

class MilestonesTest {
    private fun ladder(
        kind: MilestoneKind,
        steps: Int,
    ) = (0 until steps).map { Milestones.threshold(kind, it) / 1_000 }

    @Test
    fun theLaddersGoOnInThousandsOfTonnesAndKilometres() {
        assertThat(ladder(VOLUME, 12))
            .containsExactly(1.0, 5.0, 10.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1_000.0, 2_000.0, 3_000.0, 4_000.0)
        assertThat(ladder(DISTANCE, 8))
            .containsExactly(10.0, 50.0, 100.0, 250.0, 500.0, 1_000.0, 2_000.0, 3_000.0)
    }

    @Test
    fun aMilestoneIsReachedAtItsTotal() {
        assertThat(Milestones.reached(VOLUME, 999.9)).isEqualTo(-1)
        assertThat(Milestones.reached(VOLUME, 1_000.0)).isEqualTo(0)
        assertThat(Milestones.reached(VOLUME, 101_000.0)).isEqualTo(5)
        assertThat(Milestones.reached(VOLUME, 1_999_999.0)).isEqualTo(8)
        assertThat(Milestones.reached(VOLUME, 2_000_000.0)).isEqualTo(9)
        assertThat(Milestones.reached(DISTANCE, 3_500_000.0)).isEqualTo(7)
        assertThat(Milestones.reached(DISTANCE, Double.NaN)).isEqualTo(-1)
    }

    @Test
    fun theLastReachedAndTheNextOneTellWhatIsLeft() {
        val progress = Milestones.progress(VOLUME, 300_000.0)

        assertThat(progress.last).isEqualTo(250_000.0)
        assertThat(progress.next).isEqualTo(500_000.0)
        assertThat(progress.remaining).isEqualTo(200_000.0)
        assertThat(Milestones.progress(DISTANCE, 0.0).last).isNull()
        assertThat(Milestones.progress(DISTANCE, 0.0).next).isEqualTo(10_000.0)
    }
}
