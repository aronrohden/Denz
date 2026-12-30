package dk.rohden.denz.domain.schedule

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import org.junit.Test
import java.time.Instant

class ScheduleMovementIntentsTest : ScheduleIntentsTestFixture() {
    @Test
    fun pushingTodaysSessionMovesItAndEveryLaterSlotOneDay() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push"), training("Pull")))))
        val original = project(schedule, start)
        val target = original.sessions.first()
        val plan = requirePlan(original, ScheduleIntent.Push(target.occurrence, ScheduleScope.SESSION), start)

        val pushed = project(schedule, start, decisions = plan.decisions)

        assertThat(pushed.sessions.map { it.name to it.date })
            .containsExactly("Push" to start.plusDays(1), "Pull" to start.plusDays(2))
    }

    @Test
    fun pushingOneSessionKeepsItsSiblingAndMovesLaterSlots() {
        val firstDay = training("Run", "Lift")
        val schedule = skeleton(listOf(phase(days = listOf(firstDay, training("Swim")))))
        val original = project(schedule, start)
        val target = original.sessions.first { it.name == "Run" }

        assertThat(ScheduleIntents.pushScopes(original, target.occurrence, start))
            .containsExactly(ScheduleScope.SESSION, ScheduleScope.DAY)
        val plan = requirePlan(original, ScheduleIntent.Push(target.occurrence, ScheduleScope.SESSION), start)
        val pushed = project(schedule, start, decisions = plan.decisions)

        assertThat(pushed.sessions.map { it.name to it.date })
            .containsExactly("Run" to start.plusDays(1), "Lift" to start, "Swim" to start.plusDays(2))
    }

    @Test
    fun pushingTheWholeDayMovesAllSessionsAndLaterSlots() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Run", "Lift"), training("Swim")))))
        val original = project(schedule, start)
        val target = original.sessions.first { it.name == "Run" }
        val plan = requirePlan(original, ScheduleIntent.Push(target.occurrence, ScheduleScope.DAY), start)

        val pushed = project(schedule, start, decisions = plan.decisions)

        assertThat(pushed.sessions.map { it.name to it.date })
            .containsExactly(
                "Run" to start.plusDays(1),
                "Lift" to start.plusDays(1),
                "Swim" to start.plusDays(2),
            )
    }

    @Test
    fun aSingleSessionOffersNoScopeChoiceAndPushesItsDay() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push"), training("Pull")))))
        val original = project(schedule, start)
        val target = original.sessions.first()

        assertThat(
            ScheduleIntents.pushScopes(original, target.occurrence, start),
        ).containsExactly(ScheduleScope.SESSION)
        val plan = requirePlan(original, ScheduleIntent.Push(target.occurrence, ScheduleScope.SESSION), start)
        val pushed = project(schedule, start, decisions = plan.decisions)

        assertThat(pushed.sessions.map { it.date }).containsExactly(start.plusDays(1), start.plusDays(2))
    }

    @Test
    fun pushingYesterdaysEarliestMissPlacesItTodayAndMovesLaterSlots() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Push"), training("Pull")))))
        val run = run(schedule)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(2)
        val original = project(schedule, today, performed = listOf(performed))
        val target = original.pendingMissed.single()

        val plan = requirePlan(original, ScheduleIntent.Push(target.occurrence, ScheduleScope.SESSION), today)
        val pushed = project(schedule, today, performed = listOf(performed), decisions = plan.decisions)

        assertThat(pushed.sessions.map { it.name to it.date })
            .containsExactly("First" to start, "Push" to today, "Pull" to today.plusDays(1))
        assertThat(pushed.pendingMissed).isEqualTo(emptyList())
    }

    @Test
    fun pushIsUnavailableForOlderMisses() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Push")))))
        val run = run(schedule)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(3)
        val original = project(schedule, today, performed = listOf(performed))
        val target = original.pendingMissed.single()

        assertThat(ScheduleIntents.pushScopes(original, target.occurrence, today)).isEqualTo(emptyList())
        assertThat(
            ScheduleIntents.plan(
                original,
                ScheduleIntent.Push(target.occurrence, ScheduleScope.SESSION),
                today,
                Instant.EPOCH,
            ) { "decision" },
        ).isNull()
    }

    @Test
    fun pushingTheLastSessionOfAPhaseMovesTheNextPhaseToo() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("Push"))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val original = project(schedule, start)
        val plan =
            requirePlan(
                original,
                ScheduleIntent.Push(original.sessions.first().occurrence, ScheduleScope.SESSION),
                start,
            )

        val pushed = project(schedule, start, decisions = plan.decisions)

        assertThat(pushed.sessions.map { it.name to it.date })
            .containsExactly("Push" to start.plusDays(1), "Peak" to start.plusDays(2))
    }

    @Test
    fun skippingAllPendingMissesKeepsTheirDatesAndLeavesTodayUntouched() {
        val schedule =
            skeleton(
                listOf(phase(days = listOf(training("First"), training("Push"), training("Pull"), training("Legs")))),
            )
        val run = run(schedule)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(3)
        val original = project(schedule, today, performed = listOf(performed))

        val plan = requirePlan(original, ScheduleIntent.SkipPendingMissed, today)
        val skipped = project(schedule, today, performed = listOf(performed), decisions = plan.decisions)

        assertThat(plan.decisions.filterIsInstance<Decision.SkipSession>().map { it.occurrence.sessionId })
            .containsExactly("Push", "Pull")
        assertThat(skipped.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("First", start, SessionStatus.DONE),
                Triple("Push", start.plusDays(1), SessionStatus.SKIPPED),
                Triple("Pull", start.plusDays(2), SessionStatus.SKIPPED),
                Triple("Legs", today, SessionStatus.TODAY),
            )
    }

    @Test
    fun skippingOneFutureSessionDoesNotMoveAnyOtherDate() {
        val schedule = skeleton(listOf(phase(days = listOf(rest(), training("Pull"), rest(), training("Legs")))))
        val original = project(schedule, start)
        val target = original.sessions.first()
        assertThat(ScheduleIntents.skipScopes(original, target.occurrence)).containsExactly(ScheduleScope.SESSION)
        val plan = requirePlan(original, ScheduleIntent.Skip(target.occurrence, ScheduleScope.SESSION), start)

        val skipped = project(schedule, start, decisions = plan.decisions)

        assertThat(skipped.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("Pull", start.plusDays(1), SessionStatus.SKIPPED),
                Triple("Legs", start.plusDays(3), SessionStatus.PLANNED),
            )
    }

    @Test
    fun skippingTheWholeDaySkipsEachUnresolvedSessionWithoutMovingTheNextDay() {
        val schedule = skeleton(listOf(phase(days = listOf(rest(), training("Run", "Lift"), training("Swim")))))
        val original = project(schedule, start)
        val target = original.sessions.first()
        assertThat(ScheduleIntents.skipScopes(original, target.occurrence))
            .containsExactly(ScheduleScope.SESSION, ScheduleScope.DAY)
        val plan = requirePlan(original, ScheduleIntent.Skip(target.occurrence, ScheduleScope.DAY), start)

        val skipped = project(schedule, start, decisions = plan.decisions)

        assertThat(skipped.sessions.map { Triple(it.name, it.date, it.status) })
            .containsExactly(
                Triple("Run", start.plusDays(1), SessionStatus.SKIPPED),
                Triple("Lift", start.plusDays(1), SessionStatus.SKIPPED),
                Triple("Swim", start.plusDays(2), SessionStatus.PLANNED),
            )
    }

    @Test
    fun startingTheNextPlannedSessionNeedsNoStartAheadChoice() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Pull"), training("Legs")))))
        val today = start.minusDays(1)
        val projection = project(schedule, today)

        val result = StartAheadRule.evaluate(projection, projection.sessions.first().occurrence)

        assertThat(result is StartAheadRule.Result.Allowed).isEqualTo(true)
        assertThat((result as StartAheadRule.Result.Allowed).needsChoice).isEqualTo(false)
        assertThat(result.skippedOver).isEqualTo(emptyList())
    }

    @Test
    fun movingAheadPlacesTheStartedSlotBeforeSkippedOverSessionsAndPreservesSpacing() {
        val schedule =
            skeleton(
                listOf(
                    phase(days = listOf(training("Pull"), rest(), training("Legs"), rest(), training("Next"))),
                ),
            )
        val today = start.minusDays(1)
        val original = project(schedule, today)
        val target = original.sessions.single { it.name == "Legs" }
        val rule = StartAheadRule.evaluate(original, target.occurrence) as StartAheadRule.Result.Allowed
        val intent = ScheduleIntent.StartAhead(target.occurrence, StartAheadChoice.MOVE_SKIPPED_OVER)
        val plan = requirePlan(original, intent, today)
        val started = performed(run(schedule, today), schedule, "Legs", today)

        val moved = project(schedule, today, performed = listOf(started), decisions = plan.decisions)

        assertThat(rule.skippedOver.map { it.name }).containsExactly("Pull")
        assertThat(plan.decisions.filterIsInstance<Decision.StartAhead>()).hasSize(1)
        assertThat(moved.sessions.map { it.name to it.date })
            .containsExactly("Legs" to today, "Pull" to today.plusDays(2), "Next" to today.plusDays(4))
    }

    @Test
    fun skippingAheadMovesTargetFirstAndMarksOnlyTheInterveningSessionSkipped() {
        val schedule =
            skeleton(
                listOf(
                    phase(days = listOf(training("Pull"), rest(), training("Legs"), rest(), training("Next"))),
                ),
            )
        val today = start.minusDays(1)
        val original = project(schedule, today)
        val target = original.sessions.single { it.name == "Legs" }
        val intent = ScheduleIntent.StartAhead(target.occurrence, StartAheadChoice.SKIP_SKIPPED_OVER)
        val plan = requirePlan(original, intent, today)
        val started = performed(run(schedule, today), schedule, "Legs", today)

        val skipped = project(schedule, today, performed = listOf(started), decisions = plan.decisions)

        assertThat(plan.decisions.filterIsInstance<Decision.SkipSession>().map { it.occurrence.sessionId })
            .containsExactly("Pull")
        assertThat(skipped.sessions.map { it.name to it.status })
            .containsExactly(
                "Legs" to SessionStatus.DONE,
                "Pull" to SessionStatus.SKIPPED,
                "Next" to SessionStatus.PLANNED,
            )
        assertThat(skipped.sessions.last().date).isEqualTo(today.plusDays(2))
    }

    @Test
    fun missedSessionsBeforeTheNextPlannedSessionAreNotStartAheadCandidates() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Push"), training("Pull")))))
        val run = run(schedule)
        val first = performed(run, schedule, "First", start)
        val today = start.plusDays(2)
        val projection = project(schedule, today, performed = listOf(first))
        val target = projection.sessions.single { it.name == "Pull" }

        val result = StartAheadRule.evaluate(projection, target.occurrence) as StartAheadRule.Result.Allowed

        assertThat(projection.pendingMissed.map { it.name }).containsExactly("Push")
        assertThat(result.needsChoice).isEqualTo(false)
        assertThat(result.skippedOver).isEqualTo(emptyList())
    }

    @Test
    fun pickingUpTheSlackReanchorsTheEarliestMissAndKeepsRestAndPhaseSpacing() {
        val schedule =
            skeleton(
                listOf(
                    phase("base", listOf(training("First"), training("Push"), rest(), training("Pull"))),
                    phase("peak", listOf(training("Peak"))),
                ),
            )
        val run = run(schedule, start)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(5)
        val original = project(schedule, today, performed = listOf(performed))
        val plan = requirePlan(original, ScheduleIntent.PickUpTheSlack, today)

        val resumed = project(schedule, today, performed = listOf(performed), decisions = plan.decisions)

        assertThat(resumed.sessions.map { it.name to it.date })
            .containsExactly(
                "First" to start,
                "Push" to today,
                "Pull" to today.plusDays(2),
                "Peak" to today.plusDays(3),
            )
        assertThat(
            resumed.entries
                .filterIsInstance<ProjectionEntry.Rest>()
                .single()
                .date,
        ).isEqualTo(today.plusDays(1))
        assertThat(resumed.pendingMissed).isEqualTo(emptyList())
    }

    @Test
    fun aDecisionOnlyChangesItsProgramsProjection() {
        val strength = skeleton(listOf(phase("strength", listOf(training("Push"), training("Pull")))))
        val running = skeleton(listOf(phase("running", listOf(training("Run"), training("Later")))), "running")
        val strengthProjection = project(strength, start)
        val runningProjection = project(running, start)
        val plan =
            requirePlan(
                strengthProjection,
                ScheduleIntent.Push(strengthProjection.sessions.first().occurrence, ScheduleScope.SESSION),
                start,
            )

        val changedStrength = project(strength, start, decisions = plan.decisions)
        val unchangedRunning = project(running, start)

        assertThat(changedStrength.sessions.map { it.date }).containsExactly(start.plusDays(1), start.plusDays(2))
        assertThat(unchangedRunning).isEqualTo(runningProjection)
    }

    @Test
    fun decisionsForTheSameOccurrenceUseCreatedAtThenIdOrder() {
        val schedule = skeleton(listOf(phase(days = listOf(training("Push"), training("Pull")))))
        val original = project(schedule, start)
        val target = original.sessions.first()
        val movedOne =
            Decision.MoveSession("a", Instant.EPOCH, target.occurrence, start.plusDays(1), start)
        val movedTwo =
            Decision.MoveSession("z", Instant.EPOCH, target.occurrence, start.plusDays(2), start)

        val result = project(schedule, start, decisions = listOf(movedTwo, movedOne))

        assertThat(result.sessions.map { it.date }).containsExactly(start.plusDays(2), start.plusDays(3))
    }

    @Test
    fun pushSkipPickupAndInversePropertiesHoldAcrossSeededSchedules() {
        repeat(100) { seed ->
            assertPushProperty(seed)
            assertSkipProperty(seed)
            assertSkipAfterPushProperty(seed)
            assertStartEarlyProperty(seed)
            assertStartAheadProperty(seed)
        }
        repeat(20, ::assertPickupProperty)
    }

    private fun assertPushProperty(seed: Int) {
        val schedule = generatedSchedule(seed)
        val original = project(schedule, start)
        val target = original.sessions[seed % original.sessions.size]
        val pushed =
            apply(
                schedule,
                original,
                ScheduleIntent.Push(target.occurrence, ScheduleScope.SESSION),
                start,
                seed,
            ).first

        assertThat(pushed.sessions.first { it.occurrence == target.occurrence }.date).isEqualTo(target.date.plusDays(1))
        assertThat(
            pushed.sessions.zip(original.sessions).all { (after, before) ->
                !after.date.isBefore(before.date)
            },
        ).isEqualTo(true)
    }

    private fun assertSkipProperty(seed: Int) {
        val schedule = generatedSchedule(seed)
        val original = project(schedule, start)
        val target = original.sessions[(seed + 1) % original.sessions.size]
        val skipped =
            apply(
                schedule,
                original,
                ScheduleIntent.Skip(target.occurrence, ScheduleScope.SESSION),
                start,
                seed + 1_000,
            ).first

        assertThat(skipped.sessions.filter { it.occurrence != target.occurrence }.map { it.date })
            .isEqualTo(original.sessions.filter { it.occurrence != target.occurrence }.map { it.date })
        assertThat(
            skipped.sessions.first { it.occurrence == target.occurrence }.status,
        ).isEqualTo(SessionStatus.SKIPPED)
        assertThat(project(schedule, start).sessions).isEqualTo(original.sessions)
    }

    private fun assertSkipAfterPushProperty(seed: Int) {
        val schedule = generatedSchedule(seed)
        val original = project(schedule, start)
        val target = original.sessions[seed % original.sessions.size]
        val pushScopes = ScheduleIntents.pushScopes(original, target.occurrence, start)
        val push = ScheduleIntent.Push(target.occurrence, pushScopes[seed % pushScopes.size])
        val pushPlan = requirePlan(original, push, start, seed + 4_000)
        val pushed = project(schedule, start, decisions = pushPlan.decisions)
        val skipTarget = pushed.sessions[(seed / 2) % pushed.sessions.size]
        val skipScopes = ScheduleIntents.skipScopes(pushed, skipTarget.occurrence)
        val skip = ScheduleIntent.Skip(skipTarget.occurrence, skipScopes[(seed / 3) % skipScopes.size])
        val skipPlan = requirePlan(pushed, skip, start, seed + 5_000)

        val skipped = project(schedule, start, decisions = pushPlan.decisions + skipPlan.decisions)

        assertThat(skipped.sessions.map { it.occurrence to it.date })
            .isEqualTo(pushed.sessions.map { it.occurrence to it.date })
    }

    private fun assertStartEarlyProperty(seed: Int) {
        val schedule = restingSchedule(seed)
        val first = performed(run(schedule), schedule, "S0", start)
        val original = project(schedule, start, performed = listOf(first))
        val next = original.sessions[1]
        val today = start.plusDays(seed % (next.date.toEpochDay() - start.toEpochDay() + 1))
        val log = performed(run(schedule), schedule, next.sessionId, today)

        val started = project(schedule, today, performed = listOf(first, log))

        val shift = next.date.toEpochDay() - today.toEpochDay()
        assertThat(started.sessions.drop(1).map { it.date })
            .isEqualTo(original.sessions.drop(1).map { it.date.minusDays(shift) })
        assertThat(started.entries.zipWithNext().all { (a, b) -> !b.date.isBefore(a.date) }).isEqualTo(true)
        assertThat(project(schedule, start, performed = listOf(first))).isEqualTo(original)
    }

    private fun assertStartAheadProperty(seed: Int) {
        val schedule = restingSchedule(seed)
        val first = performed(run(schedule), schedule, "S0", start)
        val original = project(schedule, start, performed = listOf(first))
        val targetIndex = 2 + seed % (original.sessions.size - 2)
        val target = original.sessions[targetIndex]
        val log = performed(run(schedule), schedule, target.sessionId, start)

        StartAheadChoice.entries.forEach { choice ->
            val plan = requirePlan(original, ScheduleIntent.StartAhead(target.occurrence, choice), start, seed + 6_000)
            val after = project(schedule, start, performed = listOf(first, log), decisions = plan.decisions)
            val open = after.sessions.filter { it.status != SessionStatus.SKIPPED }

            assertThat(open.zipWithNext().all { (a, b) -> !b.date.isBefore(a.date) }).isEqualTo(true)
            if (choice == StartAheadChoice.SKIP_SKIPPED_OVER) {
                val shift = target.date.toEpochDay() - start.toEpochDay()
                assertThat(open.drop(2).map { it.date })
                    .isEqualTo(original.sessions.drop(targetIndex + 1).map { it.date.minusDays(shift) })
                assertThat(after.sessions.filter { it.status == SessionStatus.SKIPPED }.map { it.date })
                    .isEqualTo(original.sessions.subList(1, targetIndex).map { it.date })
            }
            val undone = project(schedule, start, performed = listOf(first))
            assertThat(undone).isEqualTo(original)
        }
    }

    private fun restingSchedule(seed: Int): ScheduleSkeleton {
        val random = kotlin.random.Random(seed)
        val days =
            (0 until 6).flatMap { index ->
                listOf(training("S$index")) + List(random.nextInt(3)) { rest() }
            }
        return skeleton(listOf(phase(days = days)), "resting-$seed")
    }

    private fun assertPickupProperty(seed: Int) {
        val schedule =
            skeleton(
                listOf(
                    phase(
                        days =
                            listOf(
                                training("First"),
                                training("Push"),
                                rest(),
                                training("Pull"),
                                training("Peak"),
                            ),
                    ),
                ),
            )
        val run = run(schedule)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(3L + seed % 4)
        val original = project(schedule, today, performed = listOf(performed))
        val target = original.pendingMissed.first()
        val resumed =
            apply(
                schedule,
                original,
                ScheduleIntent.PickUpTheSlack,
                today,
                seed + 2_000,
                performed = listOf(performed),
            ).first
        val shift = today.toEpochDay() - target.date.toEpochDay()

        assertThat(resumed.pendingMissed).isEqualTo(emptyList())
        assertThat(
            resumed.sessions.filter { it.planOrder >= target.planOrder }.all {
                it.date.toEpochDay() - original.sessions[it.planOrder].date.toEpochDay() == shift
            },
        ).isEqualTo(true)
    }

    @Test
    fun everyIntentThenItsExactInverseRestoresTheSameProjection() {
        val schedule = skeleton(listOf(phase(days = listOf(training("First"), training("Missed"), training("Today")))))
        val run = run(schedule)
        val performed = performed(run, schedule, "First", start)
        val today = start.plusDays(2)
        val original = project(schedule, today, performed = listOf(performed))
        val intents =
            listOf(
                ScheduleIntent.Push(original.sessions.last().occurrence, ScheduleScope.SESSION),
                ScheduleIntent.Skip(original.pendingMissed.single().occurrence, ScheduleScope.SESSION),
                ScheduleIntent.SkipPendingMissed,
                ScheduleIntent.PickUpTheSlack,
            )

        intents.forEachIndexed { index, intent ->
            val (changed, plan) = apply(schedule, original, intent, today, index + 3_000, listOf(performed))
            val restored =
                project(
                    schedule,
                    today,
                    performed = listOf(performed),
                    decisions = plan.decisions.filterNot { it.id in plan.inverse.decisionIds },
                )

            assertThat(changed).isNotEqualTo(original)
            assertThat(restored).isEqualTo(original)
        }
    }
}
