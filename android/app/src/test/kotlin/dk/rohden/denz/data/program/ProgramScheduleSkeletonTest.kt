package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProgramScheduleSkeletonTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    @Test
    fun skeletonRowsAreOrderedAndDanglingChildrenAreOmitted() {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(
            phaseRow("peak", "strength", position = 1, name = "Peak"),
            phaseRow("base", "strength", position = 0, name = "Base"),
        )
        data.insertDays(
            dayRow("base-2", "strength", "base", position = 1, rest = true),
            dayRow("dangling-day", "strength", "missing-phase"),
            dayRow("base-1", "strength", "base", position = 0),
            dayRow("peak-1", "strength", "peak"),
        )
        data.insertSessions(
            sessionRow("pull", "strength", "base-1", position = 1, name = "Pull"),
            sessionRow("dangling-session", "strength", "missing-day", name = "Orphan"),
            sessionRow("push", "strength", "base-1", position = 0, name = "Push"),
        )

        val skeleton = checkNotNull(runBlocking { data.programRepository.observeSkeleton("strength").first() })

        assertThat(skeleton.phases.map { it.id }).containsExactly("base", "peak")
        assertThat(
            skeleton.phases
                .first()
                .days
                .map { it.id },
        ).containsExactly("base-1", "base-2")
        assertThat(
            skeleton.phases
                .first()
                .days
                .first()
                .sessions
                .map { it.name },
        ).containsExactly("Push", "Pull")
        assertThat(
            skeleton.phases
                .first()
                .days
                .last()
                .rest,
        ).isEqualTo(true)
        assertThat(
            skeleton.phases
                .last()
                .days
                .single()
                .sessions,
        ).isEqualTo(emptyList())
    }
}
