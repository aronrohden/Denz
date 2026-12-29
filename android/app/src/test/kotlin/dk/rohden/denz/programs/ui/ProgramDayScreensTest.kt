package dk.rohden.denz.programs.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The days and sessions of a program on its screen, over real storage. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProgramDayScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    /** A program with one phase, whose days have one session each with these names. */
    private fun program(vararg sessions: String) {
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        sessions.forEachIndexed { index, name ->
            data.insertDays(dayRow("d$index", "p", "ph", index))
            data.insertSessions(sessionRow("s$index", "p", "d$index", name = name))
        }
    }

    private fun open() = rule.openProgram(data, "Split")

    private fun days(): List<Day> =
        data
            .storedPlan()
            .phases
            .single()
            .days

    private fun names() = days().map { day -> day.sessions.map { it.name } }

    private fun day(number: Int) = string(R.string.program_day, number)

    private fun sessionOfDay(
        session: String,
        day: Int,
    ) = string(R.string.program_session_of_day, session, day(day))

    private fun absent(matcher: SemanticsMatcher) = assertThat(rule.onAllNodes(matcher).fetchSemanticsNodes()).isEmpty()

    private fun top(matcher: SemanticsMatcher) =
        rule
            .onNode(matcher)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun undoOffered(message: String) {
        rule.await(hasText(message))
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_undo)).assertIsDisplayed()
    }

    private fun undo() {
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        rule.waitForIdle()
    }

    private fun handle(day: Int) = hasContentDescription(string(R.string.program_reorder, day(day)))

    private fun dragToTop(day: Int) {
        val distance = top(handle(day)) - top(handle(1))
        rule.onNode(handle(day)).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -(distance + height) / 10)) }
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun aDayDraggedToTheTopIsFirstAndTheLabelsFollow() {
        program("Push", "Pull", "Legs")
        open()

        dragToTop(3)

        undoOffered(string(R.string.program_item_moved, day(3), 1))
        assertThat(names()).containsExactly(listOf("Legs"), listOf("Push"), listOf("Pull"))
        rule.onNode(itemActions(sessionOfDay("Legs", 1))).assertIsDisplayed()
        rule.onNode(itemActions(sessionOfDay("Push", 2))).assertIsDisplayed()
        rule.onNode(itemActions(sessionOfDay("Pull", 3))).assertIsDisplayed()

        undo()

        assertThat(names()).containsExactly(listOf("Push"), listOf("Pull"), listOf("Legs"))
    }

    @Test
    fun aDayIsAlsoDraggedAfterALongPressOnIt() {
        program("Push", "Pull", "Legs")
        open()
        val distance = top(hasText("Legs")) - top(hasText("Push"))

        rule.onNodeWithText("Legs").performTouchInput {
            longClick()
        }
        assertThat(names()).containsExactly(listOf("Push"), listOf("Pull"), listOf("Legs"))
        rule.onNodeWithText("Legs").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy(Offset(0f, -(distance + height) / 10)) }
            up()
        }
        rule.waitForIdle()

        assertThat(names()).containsExactly(listOf("Legs"), listOf("Push"), listOf("Pull"))
    }

    @Test
    fun aDayReleasedWhereItStartedStoresNothing() {
        program("Push", "Pull", "Legs")
        open()
        val before =
            data.database.openHelper.readableDatabase
                .revisions()
        val down = top(handle(2)) - top(handle(1))

        rule.onNode(handle(3)).performTouchInput {
            down(center)
            moveBy(Offset(0f, -down))
            moveBy(Offset(0f, -down))
            moveBy(Offset(0f, down))
            moveBy(Offset(0f, down))
            up()
        }
        rule.waitForIdle()
        data.awaitWrites()

        assertThat(
            data.database.openHelper.readableDatabase
                .revisions(),
        ).isEqualTo(before)
        assertThat(names()).containsExactly(listOf("Push"), listOf("Pull"), listOf("Legs"))
        absent(hasText(string(R.string.action_undo)))
    }

    @Test
    fun aDuplicatedDayFollowsItsSourceAndTheLaterDaysMoveDown() {
        program("Push", "Pull")
        data.insertBlocks(blockRow("b", "p", "s0", "exercise"))
        open()

        rule.choose(day(1), R.string.action_duplicate)

        undoOffered(string(R.string.program_item_duplicated, day(1)))
        assertThat(names()).containsExactly(listOf("Push"), listOf("Push"), listOf("Pull"))
        assertThat(
            days()[1]
                .sessions
                .single()
                .blocks.size,
        ).isEqualTo(1)
        rule.showItem(itemActions(sessionOfDay("Pull", 3)))

        undo()

        assertThat(names()).containsExactly(listOf("Push"), listOf("Pull"))
    }

    @Test
    fun aDeletedDayComesBackWithUndoAndNoDialogIsShown() {
        program("Push", "Pull")
        open()
        val before = days()

        rule.choose(day(1), R.string.action_delete)

        absent(isDialog())
        undoOffered(string(R.string.item_deleted, day(1)))
        assertThat(names()).containsExactly(listOf("Pull"))

        undo()

        assertThat(days()).isEqualTo(before)
    }

    @Test
    fun theOnlyDayIsNotOfferedForDeletion() {
        program("Push")
        open()

        rule.openActions(day(1))

        rule.await(hasText(string(R.string.action_duplicate)))
        absent(hasText(string(R.string.action_delete)))
    }

    @Test
    fun aDayIsMovedWithAScreenReaderActionAndItsNewPositionAnnounced() {
        turnOnTalkBack()
        program("Push", "Pull", "Legs")
        open()
        val heading = isHeading() and hasText(day(3))

        val actions = rule.onNode(heading).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertThat(actions.map { it.label }).containsExactly(string(R.string.action_move_up))
        rule.runOnUiThread { actions.single().action() }

        val message = string(R.string.program_item_moved, day(3), 2)
        undoOffered(message)
        // The snackbar is a live region, which a screen reader reads out.
        rule
            .onNode(hasText(message) and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)))
            .assertExists()
        assertThat(names()).containsExactly(listOf("Push"), listOf("Legs"), listOf("Pull"))
    }

    @Test
    fun refusingADragResetsTheLocalOrderAndDoesNotOfferUndo() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        runBlocking {
            data.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            data.awaitWrites()
        }
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d1", "p", "ph"), dayRow("d2", "p", "ph", 1), dayRow("d3", "p", "ph", 2))
        data.insertSessions(
            sessionRow("s1", "p", "d1", name = "Push"),
            sessionRow("s2", "p", "d2", name = "Pull"),
            sessionRow("s3", "p", "d3", name = "Legs"),
        )
        data.insertBlocks(
            blockRow("b1", "p", "s1", "press"),
            blockRow("b2", "p", "s2", "press"),
            blockRow("b3", "p", "s3", "press"),
        )
        open()
        rule.await(hasText("2 recovery warnings"))

        dragToTop(3)

        rule.await(hasText("Not saved"))
        rule.onNodeWithText("Not saved").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_undo)).assertDoesNotExist()
        assertThat(days().map { it.id }).containsExactly("d1", "d2", "d3")
        Espresso.pressBack()
        rule.waitForIdle()
        assertThat(names()).containsExactly(listOf("Push"), listOf("Pull"), listOf("Legs"))
        assertThat(top(handle(1)) < top(handle(2)) && top(handle(2)) < top(handle(3))).isEqualTo(true)
    }

    @Test
    fun aDayIsAlsoMovedFromItsActions() {
        program("Push", "Pull")
        open()

        rule.choose(day(1), R.string.action_move_down)

        undoOffered(string(R.string.program_item_moved, day(1), 2))
        assertThat(names()).containsExactly(listOf("Pull"), listOf("Push"))
    }

    @Test
    fun aDayIsAddedAtTheEndWithOneEmptySession() {
        program("Push")
        open()

        rule.onNodeWithText(string(R.string.program_add_day)).performClick()
        rule.await(hasText(day(2)))

        assertThat(names()).containsExactly(listOf("Push"), listOf(null))
        assertThat(
            days()[1]
                .sessions
                .single()
                .blocks,
        ).isEmpty()
    }

    @Test
    fun aDayMadeARestDayShowsAsRestAndUndoBringsTheSessionBackWithAllItsBlocks() {
        program("Push", "Legs")
        repeat(6) { data.insertBlocks(blockRow("b$it", "p", "s1", "exercise", it)) }
        open()
        val before = days()

        rule.choose(day(2), R.string.program_make_rest_day)

        undoOffered(string(R.string.program_made_rest_day, day(2)))
        rule.onNodeWithText(string(R.string.program_rest_day)).assertIsDisplayed()
        absent(hasText("Legs"))
        absent(hasContentDescription(string(R.string.program_add_session_to, day(2))))
        assertThat(days()[1].rest).isEqualTo(true)
        assertThat(days()[1].sessions).isEmpty()

        undo()

        rule.await(hasText("Legs"))
        assertThat(days()).isEqualTo(before)
        assertThat(
            days()[1]
                .sessions
                .single()
                .blocks.size,
        ).isEqualTo(6)
        rule.onNodeWithText("Legs").assertIsDisplayed()
    }

    @Test
    fun aRestDayMadeATrainingDayHasOneEmptySession() {
        program("Push")
        data.insertDays(dayRow("rest", "p", "ph", 1, rest = true))
        open()

        rule.choose(day(2), R.string.program_make_training_day)
        rule.await(itemActions(sessionOfDay(string(R.string.program_session, 1), 2)))

        assertThat(days()[1].rest).isEqualTo(false)
        assertThat(days()[1].sessions.size).isEqualTo(1)
        assertThat(
            days()[1]
                .sessions
                .single()
                .blocks,
        ).isEmpty()
    }

    @Test
    fun anAddedSessionComesAfterTheFirstAndIsRenamed() {
        program("Run")
        open()

        rule.onNodeWithContentDescription(string(R.string.program_add_session_to, day(1))).performClick()
        rule.await(hasText(string(R.string.program_session, 2)))
        rule.choose(sessionOfDay(string(R.string.program_session, 2), 1), R.string.program_session_rename)
        rule.await(hasText(string(R.string.program_session_name)))
        rule.onNodeWithText(string(R.string.program_session_name)).performTextReplacement("Lift")
        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
            .performSemanticsAction(SemanticsActions.Dismiss)
        rule.awaitGone(hasText(string(R.string.program_session_name)))
        rule.await(hasText("Lift"))

        assertThat(names()).containsExactly(listOf("Run", "Lift"))
        assertThat(top(hasText("Run"))).isEqualTo(minOf(top(hasText("Run")), top(hasText("Lift"))))
    }

    @Test
    fun aDayWithFiveSessionsOffersNoMore() {
        program("Run")
        (1..4).forEach { data.insertSessions(sessionRow("extra$it", "p", "d0", it)) }
        open()

        rule.showItem(hasText(string(R.string.program_add_day)))

        absent(hasContentDescription(string(R.string.program_add_session_to, day(1))))
        rule.openActions(sessionOfDay("Run", 1))
        rule.await(hasText(string(R.string.action_delete)))
        absent(hasText(string(R.string.action_duplicate)))
    }

    @Test
    fun theOnlySessionIsNotDeletedAndRestDayIsOfferedInstead() {
        program("Run")
        open()

        rule.openActions(sessionOfDay("Run", 1))

        rule.await(hasText(string(R.string.program_make_rest_day)))
        absent(hasText(string(R.string.action_delete)))
    }

    @Test
    fun sessionsAreMovedDuplicatedAndDeletedWithUndo() {
        program("Run")
        data.insertSessions(sessionRow("lift", "p", "d0", 1, "Lift"))
        open()

        rule.choose(sessionOfDay("Lift", 1), R.string.action_move_up)
        undoOffered(string(R.string.program_item_moved, "Lift", 1))
        assertThat(names()).containsExactly(listOf("Lift", "Run"))
        undo()
        assertThat(names()).containsExactly(listOf("Run", "Lift"))

        rule.choose(sessionOfDay("Run", 1), R.string.action_duplicate)
        undoOffered(string(R.string.program_item_duplicated, "Run"))
        assertThat(names()).containsExactly(listOf("Run", "Run", "Lift"))
        undo()
        assertThat(names()).containsExactly(listOf("Run", "Lift"))

        val before = days()
        rule.choose(sessionOfDay("Lift", 1), R.string.action_delete)
        absent(isDialog())
        undoOffered(string(R.string.item_deleted, "Lift"))
        assertThat(names()).containsExactly(listOf("Run"))
        undo()
        assertThat(days()).isEqualTo(before)
    }

    private fun setTime(
        session: String,
        hour: String,
        minute: String,
        period: String? = null,
    ) {
        rule.choose(sessionOfDay(session, 1), R.string.program_session_set_time)
        rule.await(hasText(string(R.string.time_set)))
        period?.let { rule.onNodeWithText(it).performClick() }
        rule.onNodeWithContentDescription(hour).performClick()
        rule.waitForIdle()
        // The dial shows the minutes once they are selected.
        rule.onNode(hasContentDescription(minuteSelector(), substring = true)).performClick()
        rule.waitForIdle()
        // The dial draws the numbers twice, once in the colour of the selection.
        rule.onAllNodesWithContentDescription(minute).onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(string(R.string.time_set)).performClick()
        rule.awaitGone(hasText(string(R.string.time_set)))
    }

    private fun minuteSelector() =
        if (RuntimeEnvironment.getQualifiers().startsWith("da")) "Vælg minutter" else "Select minutes"

    private fun times() = days().single().sessions.map { it.timeOfDayMinutes }

    private fun timed(
        session: String,
        time: String,
    ) = string(R.string.program_session_timed, session, time)

    @Test
    fun theTimeSheetOfASessionWithAnImpossibleStoredTimeOpensAsForNoTime() {
        program()
        data.insertDays(dayRow("d0", "p", "ph", 0))
        data.insertSessions(sessionRow("s0", "p", "d0", name = "Run").copy(timeOfDayMinutes = 1_500))
        open()

        rule.choose(sessionOfDay("Run", 1), R.string.program_session_set_time)
        rule.await(hasText(string(R.string.time_set)))

        absent(hasText(string(R.string.time_clear)))
        assertThat(times()).containsExactly(1_500)
    }

    @Test
    fun timesAreShownIn24HoursOnADanishDevice() {
        RuntimeEnvironment.setQualifiers("+da-rDK")
        Settings.System.putString(
            ApplicationProvider.getApplicationContext<Context>().contentResolver,
            Settings.System.TIME_12_24,
            "24",
        )
        program("Run")
        data.insertSessions(sessionRow("lift", "p", "d0", 1, "Lift"))
        open()

        setTime("Run", "7 timer", "0 minutter")
        setTime("Lift", "18 timer", "30 minutter")

        assertThat(times()).containsExactly(420, 1_110)
        rule.await(hasText(timed("Run", "07.00")))
        rule.await(hasText(timed("Lift", "18.30")))
        rule.onAllNodesWithText(timed("Run", "07.00")).assertCountEquals(1)
        rule.onNodeWithText(timed("Lift", "18.30")).assertIsDisplayed()
        assertThat(names()).containsExactly(listOf("Run", "Lift"))
    }

    @Test
    fun timesAreShownIn12HoursOnAnAmericanDeviceAndCanBeCleared() {
        RuntimeEnvironment.setQualifiers("+en-rUS")
        program("Run")
        data.insertSessions(sessionRow("lift", "p", "d0", 1, "Lift"))
        open()

        setTime("Run", "7 o'clock", "0 minutes", period = "AM")
        setTime("Lift", "6 o'clock", "30 minutes", period = "PM")

        assertThat(times()).containsExactly(420, 1_110)
        rule.await(hasText(timed("Run", "7:00 AM")))
        rule.await(hasText(timed("Lift", "6:30 PM")))
        rule.onNodeWithText(timed("Run", "7:00 AM")).assertIsDisplayed()
        rule.onNodeWithText(timed("Lift", "6:30 PM")).assertIsDisplayed()

        rule.choose(sessionOfDay("Run", 1), R.string.time_clear)

        rule.await(hasText("Run"))
        rule.onNodeWithText("Run").assertIsDisplayed()
        assertThat(times()).containsExactly(null, 1_110)
    }

    @Test
    fun anAddedSessionWithATimeIsListedWithItsBlockCount() {
        program("Lift")
        open()

        rule.onNodeWithContentDescription(string(R.string.program_add_session_to, day(1))).performClick()
        rule.await(hasText(string(R.string.program_session, 2)))
        setTime(string(R.string.program_session, 2), "7 o'clock", "0 minutes", period = "AM")

        val row = hasText(timed(string(R.string.program_session, 2), "7:00 AM"))
        rule.awaitItem(row)
        rule.onNode(row and hasText(string(R.string.program_no_exercises))).assertIsDisplayed()
        assertThat(days().single().sessions[0].timeOfDayMinutes).isNull()
        assertThat(days().single().sessions[1].timeOfDayMinutes).isEqualTo(420)
    }
}

/** The revision of every plan row, which any write changes. */
private fun SupportSQLiteDatabase.revisions(): List<String> =
    listOf("program_day", "program_session").flatMap { table ->
        query("SELECT id || ':' || local_revision FROM $table ORDER BY id").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }
