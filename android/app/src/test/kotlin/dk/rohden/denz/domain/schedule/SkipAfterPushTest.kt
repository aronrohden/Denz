package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class SkipAfterPushTest : ScheduleIntentsTestFixture() {
    @Test
    fun aSkippedPushedSessionIsShownSkippedOnItsPushedDateAndTheNextOneStays() {
        val today = LocalDate.of(2026, 12, 31)
        val schedule = skeleton(listOf(phase(days = listOf(training("Upper"), training("Lower")))))
        val original = project(schedule, today, startDay = today)
        val push = ScheduleIntent.Push(original.sessions.first().occurrence, ScheduleScope.SESSION)
        val pushPlan = requirePlan(original, push, today)
        val pushed = project(schedule, today, decisions = pushPlan.decisions, startDay = today)
        assertThat(pushed.sessions.map { it.name to it.date })
            .containsExactly("Upper" to LocalDate.of(2027, 1, 1), "Lower" to LocalDate.of(2027, 1, 2))

        val skipPlan = requirePlan(pushed, skipIntent(pushed, "Upper"), today, 2)
        val skipped =
            project(schedule, today, decisions = pushPlan.decisions + skipPlan.decisions, startDay = today)

        assertThat(skipped.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("Upper", LocalDate.of(2027, 1, 1), SessionStatus.SKIPPED),
                Triple("Lower", LocalDate.of(2027, 1, 2), SessionStatus.PLANNED),
            )
    }

    @Test
    fun skippingAfterAPushOfEitherScopeChangesNoDate() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Run", "Lift"), rest(), training("Swim")))))

        ScheduleScope.entries.forEach { pushScope ->
            ScheduleScope.entries.forEach { skipScope ->
                val pushed = push(schedule, start, "Run", pushScope)
                val skipped = skip(schedule, start, pushed, "Run", skipScope)

                assertThat(skipped.dates()).isEqualTo(pushed.dates())
                assertThat(skipped.sessions.first().status).isEqualTo(SessionStatus.SKIPPED)
            }
        }
    }

    @Test
    fun theSkipWritesTheShownDateAndAnOlderRowWithoutItShowsTheSlotDate() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Upper"), training("Lower")))))
        val pushed = push(schedule, start, "Upper", ScheduleScope.SESSION)
        val plan = requirePlan(pushed.projection, skipIntent(pushed.projection, "Upper"), start, 2)
        val skip = plan.decisions.single() as Decision.SkipSession

        assertThat(skip.targetDay).isEqualTo(start.plusDays(1))

        val older = project(schedule, start, decisions = pushed.decisions + skip.copy(targetDay = null))
        assertThat(older.sessions.map { it.name to it.date })
            .containsExactly("Upper" to start, "Lower" to start.plusDays(1))
    }

    @Test
    fun anOfflineSkipWinsOverAnUnseenPushOfOneSessionForLaterDatesToo() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Push"), training("Pull")))))

        assertUnseenPushHasNoEffect(schedule, ScheduleScope.SESSION, ScheduleScope.SESSION)
    }

    @Test
    fun anOfflineSkipOfTheWholeDayWinsOverAnUnseenPushOfTheWholeDayForLaterDatesToo() {
        val schedule =
            skeleton(listOf(phase(days = listOf(training("First"), training("Push", "Core"), training("Pull")))))

        assertUnseenPushHasNoEffect(schedule, ScheduleScope.DAY, ScheduleScope.DAY)
    }

    @Test
    fun aWholeDayPushStillMovesTheDaysOtherSessionWhenOnlyOneWasSkippedOffline() {
        val schedule =
            skeleton(listOf(phase(days = listOf(training("First"), training("Push", "Core"), training("Pull")))))
        val offline = offlinePushAndSkip(schedule, ScheduleScope.DAY, ScheduleScope.SESSION)

        assertThat(offline.dates())
            .containsExactly(
                "First" to start,
                "Push" to start.plusDays(1),
                "Core" to start.plusDays(2),
                "Pull" to start.plusDays(3),
            )
    }

    @Test
    fun theSessionsSkippedByStartingAheadKeepTheDatesTheyShowed() {
        val schedule =
            skeleton(
                listOf(
                    phase(days = listOf(training("Pull"), training("Row"), training("Legs"), training("Next"))),
                ),
            )
        val today = start.minusDays(1)
        val original = project(schedule, today)
        val target = original.sessions.single { it.name == "Legs" }
        val intent = ScheduleIntent.StartAhead(target.occurrence, StartAheadChoice.SKIP_SKIPPED_OVER)
        val plan = requirePlan(original, intent, today)
        val started = performed(run(schedule), schedule, "Legs", today)

        val after = project(schedule, today, performed = listOf(started), decisions = plan.decisions)

        assertThat(after.sessions.filter { it.status == SessionStatus.SKIPPED }.map { it.name to it.date })
            .containsExactly("Pull" to start, "Row" to start.plusDays(1))
    }

    @Test
    fun startingTheNextSessionEarlyAfterASkipStillPutsItOnToday() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Pull"), training("Legs"), training("Next")))))
        val today = start.minusDays(1)
        val original = project(schedule, today)
        val skipPlan = requirePlan(original, skipIntent(original, "Pull"), today)
        val skipped = project(schedule, today, decisions = skipPlan.decisions)
        val legs = skipped.sessions.single { it.name == "Legs" }
        val allowed = StartAheadRule.evaluate(skipped, legs.occurrence) as StartAheadRule.Result.Allowed

        val legsToday = listOf(performed(run(schedule), schedule, "Legs", today))
        val started = project(schedule, today, performed = legsToday, decisions = skipPlan.decisions)
        // A skip of a session nobody pushed holds nothing back, exactly like a row without a date.
        val olderRows = skipPlan.decisions.map { (it as Decision.SkipSession).copy(targetDay = null) }
        val startedAfterOlderSkip = project(schedule, today, performed = legsToday, decisions = olderRows)

        assertThat(allowed.needsChoice).isEqualTo(false)
        assertThat(started.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("Pull", start, SessionStatus.SKIPPED),
                Triple("Legs", today, SessionStatus.DONE),
                Triple("Next", start, SessionStatus.PLANNED),
            )
        assertThat(started.sessions.map { it.name to it.date })
            .isEqualTo(startedAfterOlderSkip.sessions.map { it.name to it.date })
    }

    private data class Changed(
        val projection: Projection,
        val decisions: List<Decision>,
    ) {
        val sessions get() = projection.sessions

        fun dates() = projection.sessions.map { it.name to it.date }
    }

    private fun push(
        schedule: ScheduleSkeleton,
        today: LocalDate,
        name: String,
        scope: ScheduleScope,
    ): Changed {
        val original = project(schedule, today)
        val target = original.sessions.single { it.name == name }
        val plan = requirePlan(original, ScheduleIntent.Push(target.occurrence, scope), today)
        return Changed(project(schedule, today, decisions = plan.decisions), plan.decisions)
    }

    private fun skip(
        schedule: ScheduleSkeleton,
        today: LocalDate,
        before: Changed,
        name: String,
        scope: ScheduleScope,
    ): Changed {
        val plan = requirePlan(before.projection, skipIntent(before.projection, name, scope), today, 2)
        val decisions = before.decisions + plan.decisions
        return Changed(project(schedule, today, decisions = decisions), decisions)
    }

    private fun skipIntent(
        projection: Projection,
        name: String,
        scope: ScheduleScope = ScheduleScope.SESSION,
    ) = ScheduleIntent.Skip(projection.sessions.single { it.name == name }.occurrence, scope)

    /** "Push" is missed from yesterday; one device pushes it and, without seeing that, another then skips it. */
    private fun offlinePushAndSkip(
        schedule: ScheduleSkeleton,
        pushScope: ScheduleScope,
        skipScope: ScheduleScope,
    ): Changed {
        val today = start.plusDays(2)
        val performed = listOf(performed(run(schedule), schedule, "First", start))
        val original = project(schedule, today, performed = performed)
        val target = original.sessions.single { it.name == "Push" }
        val push =
            checkNotNull(
                ScheduleIntents.plan(
                    original,
                    ScheduleIntent.Push(target.occurrence, pushScope),
                    today,
                    Instant.EPOCH.plusSeconds(8),
                ) { "push" },
            )
        var skipIds = 0
        val skip =
            checkNotNull(
                ScheduleIntents.plan(
                    original,
                    ScheduleIntent.Skip(target.occurrence, skipScope),
                    today,
                    Instant.EPOCH.plusSeconds(9),
                ) { "skip-${skipIds++}" },
            )
        val decisions = push.decisions + skip.decisions
        return Changed(project(schedule, today, performed = performed, decisions = decisions), decisions)
    }

    private fun assertUnseenPushHasNoEffect(
        schedule: ScheduleSkeleton,
        pushScope: ScheduleScope,
        skipScope: ScheduleScope,
    ) {
        val merged = offlinePushAndSkip(schedule, pushScope, skipScope)
        val today = start.plusDays(2)
        val performed = listOf(performed(run(schedule), schedule, "First", start))
        val skipOnly =
            project(
                schedule,
                today,
                performed = performed,
                decisions = merged.decisions.filterIsInstance<Decision.SkipSession>(),
            )

        assertThat(merged.projection).isEqualTo(skipOnly)
        val push = merged.sessions.single { it.name == "Push" }
        assertThat(push.date to push.status).isEqualTo(start.plusDays(1) to SessionStatus.SKIPPED)
        assertThat(merged.sessions.single { it.name == "Pull" }.date).isEqualTo(today)
    }
}
