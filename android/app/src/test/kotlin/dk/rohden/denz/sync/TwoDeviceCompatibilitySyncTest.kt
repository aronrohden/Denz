package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.noteType
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Older-client compatibility and registration of new synced types. */
@RunWith(RobolectricTestRunner::class)
internal class TwoDeviceCompatibilitySyncTest : TwoDeviceSyncFixture() {
    @Test
    fun anOlderVersionEditingARowDoesNotEraseAFieldItDoesNotKnow() =
        runTest {
            signInBoth()
            later()
            phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)
            sync(phone)
            val newer = server.row("user_preferences")!!
            server.store(newer.copy(fields = mapOf("plate_colour" to SyncField("red", serverClock.millis()))))

            later()
            sync(tablet)
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(tablet)

            val stored = server.row("user_preferences")!!
            assertThat(stored.fields.getValue("plate_colour").v).isEqualTo("red")
            assertThat(stored.fields.getValue("weight_unit").v).isEqualTo("lb")
            assertThat(
                tablet.fixture.database
                    .syncStateDao()
                    .rejections(),
            ).isEmpty()
        }

    @Test
    fun aTypeSkippedByAnOlderVersionArrivesAfterTheUpdate() =
        runTest {
            signInBoth()
            phone.createNoteTable()
            phone.registry = registryWithNotes
            tablet.createNoteTable()
            later()
            phone.addNote(1, "Squat")
            sync(phone, tablet)
            assertThat(tablet.note(1)).isNull()

            tablet.registry = registryWithNotes
            sync(tablet)

            assertThat(
                tablet
                    .note(1)
                    ?.fields
                    ?.get("title")
                    ?.v,
            ).isEqualTo("Squat")
            assertThat(tablet.note(1)?.isDirty).isEqualTo(false)
        }

    @Test
    fun aNewlyRegisteredTypeSyncsThroughTheHarness() =
        runTest {
            signInBoth()
            listOf(phone, tablet).forEach {
                it.createNoteTable()
                it.registry = registryWithNotes
            }
            later()
            phone.addNote(1, "Bench")

            sync(phone, tablet)

            val received = tablet.note(1)
            assertThat(received).isNotNull()
            assertThat(received?.fields).isEqualTo(phone.note(1)?.fields)
            assertThat(
                server
                    .row(noteType.code, noteId(1))
                    ?.fields
                    ?.get("title")
                    ?.v,
            ).isEqualTo("Bench")
        }
}
