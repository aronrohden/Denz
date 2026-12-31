package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.workout.AutoFinishReason.Known.INACTIVITY
import dk.rohden.denz.domain.workout.AutoFinishReason.Known.MIDNIGHT
import dk.rohden.denz.domain.workout.AutoFinishReason.Known.NEW_START
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private val COPENHAGEN = ZoneId.of("Europe/Copenhagen")
private val NEW_YORK = ZoneId.of("America/New_York")
private val OFF = AutoFinishSettings(afterInactivity = false, atMidnight = false, onNewStart = false)

private fun at(text: String) = Instant.parse(text)

class AutoFinishRulesTest {
    private fun running(
        started: String,
        lastActivity: String = started,
    ) = Workout(
        id = "workout",
        occurrence = null,
        programId = null,
        name = "Push",
        programName = null,
        phaseName = null,
        dayLabel = null,
        startedAt = at(started),
        zoneId = "UTC",
        state = WorkoutState.Known.ACTIVE,
        lastActivityAt = at(lastActivity),
        ownerInstallId = "phone",
    )

    private fun due(
        workout: Workout,
        settings: AutoFinishSettings = AutoFinishSettings(),
        laterStarts: List<String> = emptyList(),
        zone: ZoneId = ZoneOffset.UTC,
    ) = AutoFinishRules.due(workout, settings, laterStarts.map(::at), zone)

    @Test
    fun inactivityAppliesTheTimeoutAfterTheLastAction() {
        val workout = running("2026-03-02T17:00:00Z", lastActivity = "2026-03-02T18:10:00Z")

        assertThat(due(workout)).isEqualTo(AutoFinishDue(at("2026-03-02T21:10:00Z"), INACTIVITY))
        assertThat(due(workout, AutoFinishSettings(timeout = Duration.ofMinutes(90))))
            .isEqualTo(AutoFinishDue(at("2026-03-02T19:40:00Z"), INACTIVITY))
    }

    @Test
    fun midnightIsTheFirstOneInTheZoneTheWorkoutStartedIn() {
        // 23:00 in Copenhagen, which is 22:00 UTC.
        val workout = running("2026-01-04T22:00:00Z", lastActivity = "2026-01-04T22:40:00Z")
        val midnightOnly = AutoFinishSettings(afterInactivity = false)

        assertThat(due(workout, midnightOnly, zone = COPENHAGEN))
            .isEqualTo(AutoFinishDue(at("2026-01-04T23:00:00Z"), MIDNIGHT))
        assertThat(due(workout, midnightOnly, zone = NEW_YORK))
            .isEqualTo(AutoFinishDue(at("2026-01-05T05:00:00Z"), MIDNIGHT))
    }

    @Test
    fun midnightFollowsTheClockChangesOfTheZone() {
        val midnightOnly = AutoFinishSettings(afterInactivity = false)

        // The night the Danish clocks go forward, and the one they go back.
        assertThat(due(running("2026-03-28T22:30:00Z"), midnightOnly, zone = COPENHAGEN)?.at)
            .isEqualTo(at("2026-03-28T23:00:00Z"))
        assertThat(due(running("2026-03-29T10:00:00Z"), midnightOnly, zone = COPENHAGEN)?.at)
            .isEqualTo(at("2026-03-29T22:00:00Z"))
        assertThat(due(running("2026-10-24T23:00:00Z"), midnightOnly, zone = COPENHAGEN)?.at)
            .isEqualTo(at("2026-10-25T23:00:00Z"))
        // New York on the day its clocks go back: 25 hours from midnight to midnight.
        assertThat(due(running("2026-11-01T04:30:00Z"), midnightOnly, zone = NEW_YORK)?.at)
            .isEqualTo(at("2026-11-02T05:00:00Z"))
        // Santiago skips midnight, so the day starts at 01:00.
        assertThat(due(running("2026-09-05T20:00:00Z"), midnightOnly, zone = ZoneId.of("America/Santiago"))?.at)
            .isEqualTo(at("2026-09-06T04:00:00Z"))
    }

    @Test
    fun anotherStartAfterThisOneFinishesItAtTheEarliestSuchStart() {
        val workout = running("2026-03-02T17:00:00Z")
        val newStartOnly = AutoFinishSettings(afterInactivity = false, atMidnight = false)
        val starts = listOf("2026-03-04T08:00:00Z", "2026-03-03T08:00:00Z", "2026-03-01T08:00:00Z")

        assertThat(due(workout, newStartOnly, starts))
            .isEqualTo(AutoFinishDue(at("2026-03-03T08:00:00Z"), NEW_START))
        assertThat(due(workout, newStartOnly, listOf("2026-03-01T08:00:00Z"))).isNull()
    }

    @Test
    fun aContinuedWorkoutCountsMidnightAndNewStartsFromTheTakeover() {
        val workout =
            running("2026-03-02T20:00:00Z", lastActivity = "2026-03-03T08:00:00Z")
                .copy(continuedAt = at("2026-03-03T08:00:00Z"))
        val starts = listOf("2026-03-03T07:00:00Z")

        assertThat(due(workout, AutoFinishSettings(afterInactivity = false), starts))
            .isEqualTo(AutoFinishDue(at("2026-03-04T00:00:00Z"), MIDNIGHT))
        assertThat(due(workout, laterStarts = starts + "2026-03-03T09:00:00Z"))
            .isEqualTo(AutoFinishDue(at("2026-03-03T09:00:00Z"), NEW_START))
    }

    @Test
    fun theEarliestEnabledRuleWins() {
        val workout = running("2026-03-02T22:00:00Z")
        val later = listOf("2026-03-02T23:00:00Z")

        assertThat(due(workout, laterStarts = later)?.reason).isEqualTo(NEW_START)
        assertThat(due(workout, AutoFinishSettings(onNewStart = false), later)?.reason).isEqualTo(MIDNIGHT)
        assertThat(due(workout, AutoFinishSettings(onNewStart = false, atMidnight = false), later)?.reason)
            .isEqualTo(INACTIVITY)
    }

    @Test
    fun withEveryRuleOffNothingIsDue() {
        assertThat(due(running("2026-03-02T17:00:00Z"), OFF, listOf("2026-03-03T08:00:00Z"))).isNull()
    }
}
