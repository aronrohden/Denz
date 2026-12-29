package dk.rohden.denz.data.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ScheduleDecisionEntityTest {
    private val day = LocalDate.of(2027, 1, 4)
    private val slot = SlotKey("phase", 2, "day")
    private val occurrence = OccurrenceKey("run", slot, "session")

    @Test
    fun everyDesignDecisionKindRoundTripsThroughTheSyncReadyEntity() {
        val decisions =
            listOf(
                Decision.MoveDay("move-day", Instant.EPOCH, slot, day.plusDays(3), day),
                Decision.MoveSession("move-session", Instant.EPOCH, occurrence, day.plusDays(2), day),
                Decision.SkipSession("skip-session", Instant.EPOCH, occurrence, day),
                Decision.EndPhase("end-phase", Instant.EPOCH, slot, day),
                Decision.SkipPhase("skip-phase", Instant.EPOCH, "phase", day),
                Decision.RepeatPhase("repeat-phase", Instant.EPOCH, "phase", day),
                Decision.StartAhead(
                    "start-ahead",
                    Instant.EPOCH,
                    slot,
                    slot.copy(dayId = "before"),
                    day.plusDays(1),
                    day,
                ),
            )

        assertThat(decisions.map { it.toEntity("program", "run").kind })
            .containsExactly(
                "move_day",
                "move_session",
                "skip_session",
                "end_phase",
                "skip_phase",
                "repeat_phase",
                "start_ahead",
            )
        decisions.forEach { decision ->
            assertThat(decision.toEntity("program", "run").toDecisionOrNull()).isEqualTo(decision)
        }
    }

    @Test
    fun unknownKindsAreKeptAsInertDecisionsAndOutOfRangeDatesAreIgnored() {
        val stored =
            Decision
                .MoveDay("decision", Instant.EPOCH, slot, day.plusDays(1), day)
                .toEntity("program", "run")
                .copy(kind = "future_kind")

        assertThat(stored.toDecisionOrNull()).isEqualTo(Decision.Unknown("decision", Instant.EPOCH, "future_kind", day))
        assertThat(stored.copy(decidedDay = 2_932_897).toDecisionOrNull()).isEqualTo(null)
    }
}
