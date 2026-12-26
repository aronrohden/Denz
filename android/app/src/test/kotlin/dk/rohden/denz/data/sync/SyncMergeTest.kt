package dk.rohden.denz.data.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import dk.rohden.denz.testing.contract
import dk.rohden.denz.testing.syncValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import org.junit.Test

private val preferences = SyncRegistry().find("user_preferences")!!

/** The shared vectors of the server merge, and the rules of this device. */
class SyncMergeTest {
    @Test
    fun theServerMergeMatchesEverySharedVector() {
        val file = Json.parseToJsonElement(contract("merge-vectors.json").readText()).jsonObject
        val serverTime = file.getValue("serverTime").jsonPrimitive.long

        file.getValue("vectors").jsonArray.map { it.jsonObject }.forEach { vector ->
            val name = vector.getValue("name").jsonPrimitive.content
            val stored = vector.getValue("stored").toRow()

            val merged = SyncMerge.merge(stored, vector.getValue("incoming").toRow()!!, serverTime)

            assertThat(merged, name).isEqualTo(vector.getValue("merged").toRow())
            assertThat(merged !== stored, name).isEqualTo(vector.getValue("changed").jsonPrimitive.boolean)
        }
    }

    @Test
    fun aFieldUnchangedSinceASingletonWasCreatedTravelsAsADefault() {
        val row = local(createdAt = 100, weight = SyncField("kg", 100), distance = SyncField("km", 101))

        val wire = row.toWire(preferences)

        assertThat(wire.id).isEqualTo("self")
        assertThat(wire.fields.getValue("weight_unit").t).isEqualTo(0L)
        assertThat(wire.fields.getValue("distance_unit").t).isEqualTo(101L)
        assertThat(row.isPristine(preferences)).isFalse()
    }

    @Test
    fun aReceivedRowWithoutARequiredNumberGetsTheLowestAllowedOne() {
        val received = SyncMerge.received(preferences, "id", SyncRow("user_preferences", "self", 100, null, emptyMap()))

        assertThat(received.fields.getValue("pb_min_reps_default")).isEqualTo(SyncField(1L, 0))
    }

    @Test
    fun aRowNobodyTouchedIsPristine() {
        val untouched = local(createdAt = 100, weight = SyncField("kg", 100), distance = SyncField("km", 0))

        assertThat(untouched.isPristine(preferences)).isTrue()
        assertThat(untouched.isPristine(preferences.copy(singleton = false))).isFalse()
        assertThat(untouched.copy(deletedAt = 200).isPristine(preferences)).isFalse()
    }

    @Test
    fun aDeletedRowTravelsWithoutItsValues() {
        val row = local(deletedAt = 300)

        assertThat(row.toWire(preferences).fields).isEqualTo(emptyMap())
        assertThat(row.toWire(preferences).deletedAt).isEqualTo(300L)
    }

    @Test
    fun aPulledRowTakesTheServersFieldsUnlessTheLocalOnesAreNewer() {
        val row = local(weight = SyncField("lb", 500), distance = SyncField("km", 100), syncedRevision = 0)

        val merged = SyncMerge.applyPulled(preferences, row, server(weight = SyncField("kg", 400), distance = 200))

        assertThat(merged.fields).isEqualTo(
            mapOf("weight_unit" to SyncField("lb", 500), "distance_unit" to SyncField("mi", 200)),
        )
        assertThat(merged.localRevision).isEqualTo(row.localRevision + 1)
        assertThat(merged.isDirty).isTrue()
    }

    @Test
    fun aPulledRowEqualToTheLocalOneLeavesItSynced() {
        val row = local(weight = SyncField("lb", 500), distance = SyncField("mi", 200), syncedRevision = 0)

        val merged = SyncMerge.applyPulled(preferences, row, server(weight = SyncField("lb", 500), distance = 200))

        assertThat(merged.localRevision).isEqualTo(row.localRevision)
        assertThat(merged.isDirty).isFalse()
    }

    @Test
    fun aLocalDeletionIsKeptAndSentAgainstALiveServerRow() {
        val row = local(deletedAt = 300, syncedRevision = 0)

        assertThat(SyncMerge.applyPulled(preferences, row, server())).isSameInstanceAs(row)
    }

    @Test
    fun aServerDeletionDeletesTheLocalRowAndKeepsItsValuesOnTheDevice() {
        val row = local(weight = SyncField("lb", 500), syncedRevision = 0)
        val deleted = server().copy(deletedAt = 400, fields = emptyMap())

        val merged = SyncMerge.applyPulled(preferences, row, deleted)

        assertThat(merged.deletedAt).isEqualTo(400L)
        assertThat(merged.fields).isEqualTo(row.fields)
        assertThat(merged.isDirty).isFalse()
    }

    @Test
    fun anAcknowledgementAdoptsAClampedTimeOfAnUnchangedField() {
        val row = local(weight = SyncField("lb", 9_000), distance = SyncField("km", 100), syncedRevision = 0)
        val answer = server(weight = SyncField("lb", 500), distance = 100, distanceValue = "km")

        val merged = SyncMerge.acknowledge(preferences, row, row.toWire(preferences), row.localRevision, answer)

        assertThat(merged.fields.getValue("weight_unit")).isEqualTo(SyncField("lb", 500))
        assertThat(merged.isDirty).isFalse()
    }

    @Test
    fun aFieldChangedAfterItWasSentStaysToBeSent() {
        val sent = local(weight = SyncField("lb", 500), syncedRevision = 0)
        val edited =
            sent.copy(
                localRevision = sent.localRevision + 1,
                fields = sent.fields + ("weight_unit" to SyncField("kg", 501)),
            )

        val merged =
            SyncMerge.acknowledge(
                preferences,
                edited,
                sent.toWire(preferences),
                sent.localRevision,
                server(weight = SyncField("lb", 500)),
            )

        assertThat(merged.fields.getValue("weight_unit")).isEqualTo(SyncField("kg", 501))
        assertThat(merged.isDirty).isTrue()
    }

    private fun local(
        createdAt: Long = 1,
        deletedAt: Long? = null,
        weight: SyncField = SyncField("kg", 100),
        distance: SyncField = SyncField("km", 100),
        syncedRevision: Long = 3,
    ) = LocalRow(
        id = "row",
        createdAt = createdAt,
        deletedAt = deletedAt,
        localRevision = 3,
        syncedRevision = syncedRevision,
        fields = mapOf("weight_unit" to weight, "distance_unit" to distance),
    )

    private fun server(
        weight: SyncField = SyncField("kg", 100),
        distance: Long = 100,
        distanceValue: String = "mi",
    ) = SyncRow(
        type = "user_preferences",
        id = "self",
        createdAt = 1,
        deletedAt = null,
        fields = mapOf("weight_unit" to weight, "distance_unit" to SyncField(distanceValue, distance)),
    )

    private fun JsonElement.toRow(): SyncRow? {
        if (this is JsonNull) return null
        val row = jsonObject
        return SyncRow(
            type = row.getValue("type").jsonPrimitive.content,
            id = row.getValue("id").jsonPrimitive.content,
            createdAt = row.getValue("createdAt").jsonPrimitive.long,
            deletedAt = row.getValue("deletedAt").jsonPrimitive.longOrNull,
            fields =
                row.getValue("fields").jsonObject.mapValues { (_, element) ->
                    val field = element.jsonObject
                    SyncField(field.getValue("v").jsonPrimitive.syncValue(), field.getValue("t").jsonPrimitive.long)
                },
        )
    }
}
