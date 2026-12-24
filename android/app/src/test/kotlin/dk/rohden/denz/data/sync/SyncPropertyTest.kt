package dk.rohden.denz.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The nightly run tries more histories. */
private val histories = System.getenv("DENZ_PROPERTY_HISTORIES")?.toInt() ?: 500

private val fieldNames = listOf("a", "b", "c")
private const val START_TIME = 100_000_000L
private const val YEAR = 31_536_000_000L
private const val TOLERANCE = SyncMerge.CLOCK_TOLERANCE_MILLIS

private fun type(singleton: Boolean) =
    SyncEntityType("note", singleton, fieldNames.map { FieldSpec(it, FieldKind.TEXT, maxLength = 10) })

private fun forEachHistory(property: (Random) -> Unit) {
    repeat(histories) { seed ->
        try {
            property(Random(seed))
        } catch (failure: AssertionError) {
            throw AssertionError("Failed with seed $seed: ${failure.message}", failure)
        }
    }
}

/** Merge properties over random histories. */
class SyncPropertyTest {
    @Test
    fun devicesConvergeWhateverTheOrderLossesAndClocks() =
        forEachHistory { random ->
            val world = World(random, type(singleton = random.nextBoolean()))

            repeat(random.nextInt(5, 60)) { world.step() }
            world.settle()

            world.assertConverged()
        }

    @Test
    fun aRepeatedSendOrPullChangesNothing() =
        forEachHistory { random ->
            var stored: SyncRow? = null
            var device: LocalRow? = null
            repeat(random.nextInt(1, 8)) {
                val incoming = random.row()
                val merged = SyncMerge.merge(stored, incoming, START_TIME)
                assertSame(merged, SyncMerge.merge(merged, incoming, START_TIME))
                stored = merged

                val applied =
                    device?.let { SyncMerge.applyPulled(type(false), it, merged) }
                        ?: SyncMerge.received(type(false), "row", merged)
                assertEquals(applied, SyncMerge.applyPulled(type(false), applied, merged))
                device = applied
            }
        }

    @Test
    fun theOrderOfRowsWithDistinctTimesDoesNotMatter() =
        forEachHistory { random ->
            val times = (1L..40L).shuffled(random).iterator()
            val rows = List(random.nextInt(2, 8)) { random.row { times.next() } }.toMutableList()
            if (random.nextInt(3) == 0) rows += deletion(times.next())
            // The second order also delivers some rows twice.
            val other = (rows + rows.filter { random.nextBoolean() }).shuffled(random)

            assertEquals(merged(rows).withoutCreation(), merged(other).withoutCreation())
        }

    @Test
    fun aDeletionWins() =
        forEachHistory { random ->
            val rows = List(random.nextInt(1, 8)) { random.row() }.toMutableList()
            rows.add(random.nextInt(rows.size + 1), deletion(random.nextLong(100)))

            val state = merged(rows)

            assertNotNull(state.deletedAt)
            assertTrue(state.fields.isEmpty())
        }

    @Test
    fun serverTimesNeverGoBackOrBeyondTheTolerance() =
        forEachHistory { random ->
            var state: SyncRow? = null
            var serverTime = START_TIME
            repeat(random.nextInt(1, 8)) {
                serverTime += random.nextLong(1_000)
                val next = SyncMerge.merge(state, random.row(), serverTime)
                next.fields.values.forEach { assertTrue(it.t in 0..serverTime + TOLERANCE) }
                if (next.deletedAt == null) {
                    state?.fields?.forEach { (name, field) -> assertTrue(next.fields.getValue(name).t >= field.t) }
                }
                state = next
            }
        }

    @Test
    fun aDefaultValueNeverOverrides() =
        forEachHistory { random ->
            val state = merged(List(random.nextInt(1, 8)) { random.row() })
            val defaults = row(fieldNames.associateWith { SyncField("default", 0) })

            val result = SyncMerge.merge(state, defaults, START_TIME)

            state.fields.forEach { (name, field) -> assertEquals(field, result.fields.getValue(name)) }
        }

    // A clock further ahead than the tolerance is excluded: its times are clamped to the server's now, which can be
    // before the time of the change it saw.
    @Test
    fun anEditMadeAfterSeeingAChangeWinsAlsoFromASlowClock() =
        forEachHistory { random ->
            val world = World(random, type(singleton = random.nextBoolean()), devices = 2, fastClocks = false)
            repeat(random.nextInt(0, 30)) { world.step(deletes = false) }
            world.settle()
            val (first, second) = world.devices
            first.edit("first")
            first.push(partial = false)
            second.pull()

            val field = second.edit("second")
            world.tick()
            second.push(partial = false)

            assertEquals(
                "second",
                world
                    .stored(field.first)
                    ?.fields
                    ?.get(field.second)
                    ?.v,
            )
        }

    private fun Random.row(time: () -> Long = { randomTime() }): SyncRow =
        row(fieldNames.filter { nextBoolean() }.associateWith { SyncField("${nextInt(3)}", time()) })

    // Times collide, include defaults and reach far into the future.
    private fun Random.randomTime(): Long =
        when (nextInt(8)) {
            0 -> 0
            1 -> START_TIME + nextInt(2) * TOLERANCE * 10
            else -> nextLong(1, 20)
        }

    private fun row(fields: Map<String, SyncField>) = SyncRow("note", "self", 1, null, fields)

    private fun deletion(time: Long) = SyncRow("note", "self", 1, time, emptyMap())

    private fun merged(rows: List<SyncRow>): SyncRow =
        rows.fold(null as SyncRow?) { state, row -> SyncMerge.merge(state, row, START_TIME) }!!

    // The creation time is that of whichever row arrived first.
    private fun SyncRow.withoutCreation() = copy(createdAt = 0)
}

/** A server and two or three devices with skewed clocks, sharing a few rows. */
private class World(
    private val random: Random,
    private val type: SyncEntityType,
    devices: Int = random.nextInt(2, 4),
    private val fastClocks: Boolean = true,
) {
    private val server = mutableMapOf<String, Pair<SyncRow, Int>>()
    private val sentBefore = mutableListOf<SyncRow>()
    private var sequence = 0
    private var now = START_TIME

    // A singleton is one row; other types have rows that every device seeded with the same ids.
    private val ids = if (type.singleton) listOf("self") else List(random.nextInt(1, 4)) { "row$it" }

    val devices = List(devices) { Device(number = it + 1L) }

    fun stored(id: String): SyncRow? = server[id]?.first

    fun step(deletes: Boolean = true) {
        now += random.nextLong(3)
        val device = devices.random(random)
        when (random.nextInt(if (deletes && !type.singleton) 6 else 5)) {
            0 -> device.edit("${random.nextInt(5)}")

            1 -> device.push(loseRequest = random.nextInt(4) == 0, loseAnswer = random.nextInt(4) == 0)

            2 -> device.push(editBeforeAnswer = random.nextBoolean())

            3 -> device.pull()

            // An old request arrives again.
            4 -> if (sentBefore.isNotEmpty()) merge(sentBefore.random(random))

            else -> device.delete()
        }
    }

    fun tick() {
        now++
    }

    fun settle() {
        repeat(SETTLE_ROUNDS) {
            devices.forEach {
                tick()
                it.push(partial = false)
                it.pull()
            }
        }
    }

    fun assertConverged() {
        devices.forEach { device ->
            device.rows.values.forEach { assertTrue("A row stays to be sent", !it.isDirty) }
            server.forEach { (id, stored) ->
                val remote = stored.first
                val local = device.rows.getValue(id)
                assertEquals(remote.deletedAt, local.deletedAt)
                if (remote.deletedAt == null) assertEquals(remote.fields, local.toWire(type).fields)
            }
        }
    }

    private fun merge(incoming: SyncRow): SyncRow {
        val stored = server[incoming.id]?.first
        val merged = SyncMerge.merge(stored, incoming, now)
        if (merged !== stored) server[incoming.id] = merged to ++sequence
        return merged
    }

    inner class Device(
        private val number: Long,
    ) {
        private val skew =
            when (random.nextInt(if (fastClocks) 4 else 3)) {
                0 -> 0L
                1 -> random.nextLong(-600_000, if (fastClocks) 600_000 else 0)
                2 -> random.nextLong(-TOLERANCE, TOLERANCE / 2)
                else -> YEAR
            }
        private var cursor = 0

        // Untouched rows, with their own creation time and default values, as after installing the app.
        val rows: MutableMap<String, LocalRow> =
            ids
                .associateWith { id ->
                    val time = if (type.singleton) number else 0L
                    val fields = fieldNames.associateWith { SyncField("default$number", time) }
                    LocalRow(
                        if (type.singleton) "local$number" else id,
                        number,
                        null,
                        1,
                        0,
                        fields,
                    )
                }.toMutableMap()

        private val clock get() = now + skew

        /** Returns the edited row and field. */
        fun edit(value: String): Pair<String, String> {
            val id = ids.random(random)
            val field = fieldNames.random(random)
            val row = rows.getValue(id)
            if (row.deletedAt == null) {
                val changedAt = maxOf(clock, row.fields.getValue(field).t + 1)
                rows[id] =
                    row.copy(
                        localRevision = row.localRevision + 1,
                        fields = row.fields + (field to SyncField(value, changedAt)),
                    )
            }
            return id to field
        }

        fun delete() {
            val id = ids.random(random)
            val row = rows.getValue(id)
            if (row.deletedAt != null) return
            val deletedAt = maxOf(clock, row.fields.values.maxOf { it.t } + 1)
            rows[id] = row.copy(deletedAt = deletedAt, localRevision = row.localRevision + 1)
        }

        /** Sends some of the rows that are not synced, or [everything]. */
        fun push(
            loseRequest: Boolean = false,
            loseAnswer: Boolean = false,
            editBeforeAnswer: Boolean = false,
            partial: Boolean = true,
        ) {
            val batch =
                rows.entries
                    .filter { it.value.isDirty }
                    .filter { !partial || random.nextBoolean() }
                    .map { it.key to it.value }
            val sent =
                batch.mapNotNull { (id, row) ->
                    if (row.isPristine(type)) {
                        rows[id] = row.copy(syncedRevision = row.localRevision)
                        null
                    } else {
                        Triple(id, row.localRevision, row.toWire(type))
                    }
                }
            if (loseRequest) return
            val answers =
                sent.map { (_, _, wire) ->
                    sentBefore += wire
                    merge(wire)
                }
            if (loseAnswer) return
            if (editBeforeAnswer) edit("late")
            sent.zip(answers).forEach { (item, answer) ->
                val (id, revision, wire) = item
                rows[id] = SyncMerge.acknowledge(type, rows.getValue(id), wire, revision, answer)
            }
        }

        fun pull() {
            server.entries
                .filter { it.value.second > cursor }
                .sortedBy { it.value.second }
                .forEach { (id, stored) -> rows[id] = SyncMerge.applyPulled(type, rows.getValue(id), stored.first) }
            cursor = sequence
        }
    }

    private companion object {
        const val SETTLE_ROUNDS = 3
    }
}
