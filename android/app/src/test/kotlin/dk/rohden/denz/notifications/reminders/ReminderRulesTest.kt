package dk.rohden.denz.notifications.reminders

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationSettings
import dk.rohden.denz.notifications.ReminderStyle
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

private val TODAY: LocalDate = LocalDate.of(2026, 12, 20)

private fun session(
    name: String,
    time: String? = null,
) = ReminderSession(
    OccurrenceKey("run", SlotKey("phase", 0, "day"), name),
    name,
    1,
    time?.let { LocalTime.parse(it).toSecondOfDay() / 60 },
)

private fun missed(
    name: String,
    date: LocalDate = TODAY.minusDays(1),
) = MissedSession(OccurrenceKey("run", SlotKey("phase", 0, "old"), name), "program", name, 1, date)

@RunWith(Parameterized::class)
class ReminderRulesTest(
    zoneName: String,
) {
    private val zone = ZoneId.of(zoneName)

    private fun at(
        time: String,
        date: LocalDate = TODAY,
    ): Instant = LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant()

    private fun facts(
        vararg sessions: ReminderSession,
        style: ReminderStyle = ReminderStyle.GENTLE,
        reminderMinutes: Int = 17 * 60,
        on: Set<NotificationCategory> = emptySet(),
        startedToday: Boolean = false,
        active: Boolean = false,
        missed: List<MissedSession> = emptyList(),
        today: LocalDate = TODAY,
    ): ReminderFacts {
        val settings =
            on.fold(NotificationSettings(style = style, reminderMinutes = reminderMinutes)) { settings, category ->
                settings.switched(category, true)
            }
        return ReminderFacts(
            today,
            zone,
            settings,
            NotificationCategory.entries.filter(settings::isOn).toSet(),
            sessions.toList(),
            startedToday,
            active,
            missed,
        )
    }

    private fun evaluate(
        facts: ReminderFacts,
        time: String,
        ledger: ReminderLedger = ReminderLedger(),
    ) = ReminderRules.evaluate(facts, ledger, at(time, facts.today))

    private fun ReminderLedger.after(
        facts: ReminderFacts,
        time: String,
    ): ReminderLedger {
        val plan = evaluate(facts, time, this)
        val day = facts.today.toEpochDay()
        var next = reminded(day, plan.reminded)
        plan.reminder?.let { post -> next = next.reminderPosted(day, post.sessions.mapTo(mutableSetOf()) { it.key }) }
        if (plan.missed.isNotEmpty()) next = next.missedPosted(day, plan.missed.mapTo(mutableSetOf()) { it.key })
        return next.stillMissed(day, facts.missed.mapTo(mutableSetOf()) { it.key })
    }

    private fun ReminderPlan.names() = reminder?.sessions?.map { it.name }

    @Test
    fun gentleNudgesAtTheReminderTimeOnceWithAllOfTodaysSessions() {
        val facts = facts(session("Push"), session("Run", "19:00"))

        assertThat(evaluate(facts, "16:59").reminder).isNull()
        assertThat(evaluate(facts, "17:00").names()).isEqualTo(listOf("Push", "Run"))
        assertThat(ReminderLedger().after(facts, "17:00").let { evaluate(facts, "17:05", it).reminder }).isNull()
    }

    @Test
    fun gentleStaysQuietWhenTrainedOnRestDaysAndWhenTooLate() {
        assertThat(evaluate(facts(session("Push"), startedToday = true), "17:00").reminder).isNull()
        assertThat(evaluate(facts(), "17:00").reminder).isNull()
        assertThat(evaluate(facts(session("Push"), active = true), "17:00").reminder).isNull()
        assertThat(evaluate(facts(session("Push")), "18:00").names()).isEqualTo(listOf("Push"))
        assertThat(evaluate(facts(session("Push")), "18:15").reminder).isNull()
    }

    @Test
    fun aChangedReminderTimeMovesTheNudge() {
        val facts = facts(session("Push"), reminderMinutes = 7 * 60 + 30)

        assertThat(evaluate(facts, "06:00").nextWakeAt).isEqualTo(at("07:30"))
        assertThat(evaluate(facts, "07:29").reminder).isNull()
        assertThat(evaluate(facts, "07:30").names()).isEqualTo(listOf("Push"))
        assertThat(evaluate(facts, "07:30").nextWakeAt).isEqualTo(at("07:30", TODAY.plusDays(1)))
    }

    @Test
    fun onScheduleRemindsAtEachTimedSessionsTimeAndNeverForAnUntimedOne() {
        val facts = facts(session("Push", "18:00"), session("Run"), style = ReminderStyle.ON_SCHEDULE)

        assertThat(evaluate(facts, "17:59").reminder).isNull()
        assertThat(evaluate(facts, "17:59").nextWakeAt).isEqualTo(at("18:00"))
        val due = evaluate(facts, "18:00")
        assertThat(due.names()).isEqualTo(listOf("Push"))
        assertThat(due.reminder?.timeMinutes).isEqualTo(18 * 60)
        assertThat(due.nextWakeAt).isEqualTo(at("00:00", TODAY.plusDays(1)))
        assertThat(evaluate(facts, "19:01").reminder).isNull()
        assertThat(evaluate(facts(session("Run"), style = ReminderStyle.ON_SCHEDULE), "23:59").reminder).isNull()
    }

    @Test
    fun sessionsAtTheSameTimeShareOneReminder() {
        val facts =
            facts(session("Push", "07:00"), session("Mobility", "07:00"), style = ReminderStyle.ON_SCHEDULE)

        assertThat(evaluate(facts, "07:00").names()).isEqualTo(listOf("Push", "Mobility"))
    }

    @Test
    fun ofSeveralOverdueTimesOnlyTheLatestIsPostedAndNoneComesLater() {
        val facts =
            facts(session("Push", "07:00"), session("Run", "07:30"), style = ReminderStyle.ON_SCHEDULE)

        val ledger = ReminderLedger().after(facts, "07:40")

        assertThat(evaluate(facts, "07:40").names()).isEqualTo(listOf("Run"))
        assertThat(evaluate(facts, "07:41", ledger).reminder).isNull()
    }

    @Test
    fun aStartedSessionGetsNoReminder() {
        // A started session is no longer open.
        val facts = facts(style = ReminderStyle.ON_SCHEDULE, startedToday = true)

        assertThat(evaluate(facts, "18:00").reminder).isNull()
    }

    @Test
    fun onlyTheFirstThreeRemindersOfADayArePosted() {
        val times = listOf("07:00", "10:00", "13:00", "16:00")
        val facts =
            facts(
                *times.map { session("at $it", it) }.toTypedArray(),
                style = ReminderStyle.ON_SCHEDULE,
            )
        var ledger = ReminderLedger()

        val posted =
            times.mapNotNull { time ->
                val names = evaluate(facts, time, ledger).names()
                ledger = ledger.after(facts, time)
                names?.single()
            }

        assertThat(posted).containsExactly("at 07:00", "at 10:00", "at 13:00")
    }

    @Test
    fun noReminderWhileAWorkoutIsActive() {
        val facts = facts(session("Run", "19:00"), style = ReminderStyle.ON_SCHEDULE, active = true)

        assertThat(evaluate(facts, "19:00").reminder).isNull()
    }

    @Test
    fun aShownReminderIsWithdrawnWhenASessionOfItIsNoLongerOpenOrRemindersAreOff() {
        val push = session("Push", "18:00")
        val facts = facts(push, style = ReminderStyle.ON_SCHEDULE)
        val ledger = ReminderLedger().after(facts, "18:00")

        assertThat(evaluate(facts, "18:01", ledger).withdraw).isEmpty()
        assertThat(evaluate(facts(style = ReminderStyle.ON_SCHEDULE), "18:01", ledger).withdraw)
            .isEqualTo(setOf(NotificationCategory.WORKOUT_REMINDERS))
        assertThat(evaluate(facts(push, style = ReminderStyle.OFF), "18:01", ledger).withdraw)
            .isEqualTo(setOf(NotificationCategory.WORKOUT_REMINDERS))
        // Pushed to tomorrow and back again: still one reminder for it.
        assertThat(evaluate(facts, "18:02", ledger).reminder).isNull()
    }

    @Test
    fun withRemindersOffNothingIsDueAndNothingIsPlanned() {
        val plan = evaluate(facts(session("Push", "18:00"), style = ReminderStyle.OFF), "17:00")

        assertThat(plan.reminder).isNull()
        assertThat(plan.nextWakeAt).isNull()
    }

    @Test
    fun aMissedSessionIsNamedOnceAtTheReminderTime() {
        val on = setOf(NotificationCategory.MISSED_SESSIONS)
        val facts = facts(on = on, missed = listOf(missed("Push")))

        assertThat(evaluate(facts, "16:59").missed).isEmpty()
        assertThat(evaluate(facts, "17:00").missed.map { it.name }).containsExactly("Push")
        val ledger = ReminderLedger().after(facts, "17:00")
        val tomorrow = facts(on = on, missed = listOf(missed("Push")), today = TODAY.plusDays(1))
        assertThat(evaluate(tomorrow, "17:00", ledger).missed).isEmpty()
        val more =
            facts(on = on, missed = listOf(missed("Push"), missed("Legs", TODAY)), today = TODAY.plusDays(1))
        assertThat(evaluate(more, "17:00", ledger).missed.map { it.name }).containsExactly("Legs")
        assertThat(evaluate(facts(on = on, missed = listOf(missed("Push"), missed("Legs"))), "17:30", ledger).missed)
            .isEmpty()
    }

    @Test
    fun aCheckThatTheDeviceDelayedStillNamesAMissedSessionThatDay() {
        val facts = facts(on = setOf(NotificationCategory.MISSED_SESSIONS), missed = listOf(missed("Push")))

        assertThat(evaluate(facts, "18:30").missed.map { it.name }).containsExactly("Push")
    }

    @Test
    fun aSessionMissedForWeeksIsStillNeverNamedAgain() {
        val on = setOf(NotificationCategory.MISSED_SESSIONS)
        var ledger = ReminderLedger().after(facts(on = on, missed = listOf(missed("Push"))), "17:00")

        (1L..40L).forEach { days ->
            val later = facts(on = on, missed = listOf(missed("Push")), today = TODAY.plusDays(days))
            assertThat(evaluate(later, "17:00", ledger).missed).isEmpty()
            ledger = ledger.after(later, "17:00").pruned(later.today.toEpochDay())
        }
    }

    @Test
    fun theMissedNotificationIsWithdrawnWhenNothingItNamesIsPending() {
        val on = setOf(NotificationCategory.MISSED_SESSIONS)
        val facts = facts(on = on, missed = listOf(missed("Push")))
        val ledger = ReminderLedger().after(facts, "17:00")

        assertThat(evaluate(facts, "17:05", ledger).withdraw).isEmpty()
        assertThat(evaluate(facts(on = on), "17:05", ledger).withdraw)
            .isEqualTo(setOf(NotificationCategory.MISSED_SESSIONS))
    }

    @Test
    fun missedSessionsAreOffByDefault() {
        assertThat(evaluate(facts(missed = listOf(missed("Push"))), "17:00").missed).isEmpty()
    }

    @Test
    fun aTimedSessionIsPinnedFromAnHourBeforeAndAnUntimedOneFromTheReminderTime() {
        val on = setOf(NotificationCategory.PIN_BEFORE_START)
        val timed = facts(session("Push", "18:00"), on = on, style = ReminderStyle.OFF)

        assertThat(evaluate(timed, "16:59").pin).isNull()
        assertThat(evaluate(timed, "16:59").nextWakeAt).isEqualTo(at("17:00"))
        assertThat(evaluate(timed, "17:00").pin?.name).isEqualTo("Push")
        assertThat(evaluate(timed, "23:59").pin?.name).isEqualTo("Push")
        val untimed = facts(session("Run"), on = on, style = ReminderStyle.OFF, reminderMinutes = 8 * 60)
        assertThat(evaluate(untimed, "07:59").pin).isNull()
        assertThat(evaluate(untimed, "08:00").pin?.name).isEqualTo("Run")
    }

    @Test
    fun theEarliestTimedSessionIsPinnedAndADismissedOneIsNotPinnedAgainThatDay() {
        val on = setOf(NotificationCategory.PIN_BEFORE_START)
        val push = session("Push", "18:00")
        val facts = facts(session("Yoga"), session("Run", "20:00"), push, on = on)
        val dismissed = ReminderLedger().pinDismissed(TODAY.toEpochDay(), push.key)

        assertThat(evaluate(facts, "19:00").pin?.name).isEqualTo("Push")
        assertThat(evaluate(facts, "19:00", dismissed).pin?.name).isEqualTo("Run")
        assertThat(evaluate(facts(push, on = on), "19:00", dismissed).pin).isNull()
        val tomorrow = facts(push, on = on, today = TODAY.plusDays(1))
        assertThat(evaluate(tomorrow, "19:00", dismissed).pin?.name).isEqualTo("Push")
    }

    @Test
    fun noPinWhileAWorkoutIsActiveOrByDefault() {
        val on = setOf(NotificationCategory.PIN_BEFORE_START)

        assertThat(evaluate(facts(session("Push", "18:00"), on = on, active = true), "17:00").pin).isNull()
        assertThat(evaluate(facts(session("Push", "18:00")), "17:00").pin).isNull()
    }

    @Test
    fun thePinStandsForTheGentleNudgeOfItsSessionAlsoAfterItIsSwipedAway() {
        val on = setOf(NotificationCategory.PIN_BEFORE_START)
        val push = session("Push", "18:00")
        val facts = facts(push, on = on)

        assertThat(evaluate(facts, "17:00").reminder).isNull()
        val ledger = ReminderLedger().after(facts, "17:00").pinDismissed(TODAY.toEpochDay(), push.key)
        assertThat(evaluate(facts, "17:10", ledger).reminder).isNull()
        assertThat(evaluate(facts(push, session("Run"), on = on), "17:00").names()).isEqualTo(listOf("Run"))
    }

    @Test
    fun timesAreWallClockAlsoOnTheDaysTheClocksChange() {
        listOf(
            LocalDate.of(2027, 3, 14),
            LocalDate.of(2027, 3, 28),
            LocalDate.of(2027, 10, 31),
            LocalDate.of(2027, 11, 7),
        ).forEach { date ->
            val facts = facts(session("Push", "18:00"), style = ReminderStyle.ON_SCHEDULE, today = date)

            assertThat(evaluate(facts, "17:59").reminder).isNull()
            assertThat(evaluate(facts, "17:59").nextWakeAt).isEqualTo(at("18:00", date))
            assertThat(evaluate(facts, "18:00").names()).isEqualTo(listOf("Push"))
        }
    }

    @Test
    fun theLedgerKeepsTwoWeeksAndAtMostTwoHundredKeys() {
        val day = TODAY.toEpochDay()
        val ledger =
            ReminderLedger(posts = mapOf(day - 15 to 1, day - 14 to 2))
                .reminded(day - 15, setOf("old"))
                .reminded(day, (1..250).mapTo(mutableSetOf()) { "key $it" })
                .pruned(day)

        assertThat(ledger.posts).isEqualTo(mapOf(day - 14 to 2))
        assertThat(ledger.reminded.size).isEqualTo(200)
        assertThat("old" in ledger.reminded).isEqualTo(false)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun zones() = listOf("Europe/Copenhagen", "America/New_York")
    }
}
