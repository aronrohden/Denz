package dk.rohden.denz.data.sync

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

// Fixed for good: every default item's id is derived from it.
private val DENZ_NAMESPACE = UUID.fromString("6f1c8a0e-3b7d-4c55-9a21-5d0e6b2f4c91")

/**
 * The app's name-based UUIDs (version 5), which are the same on every device and in every app version: the ids of
 * default content, from the table and the default key, and of child rows that devices must share.
 */
object DefaultIds {
    /** The id of a child row, from what identifies it, so that two devices adding it write the same row. */
    fun derived(
        table: String,
        vararg parts: String,
    ): String = of(table, parts.joinToString(":"))

    fun of(
        table: String,
        defaultKey: String,
    ): String {
        val namespace =
            ByteBuffer
                .allocate(2 * Long.SIZE_BYTES)
                .putLong(DENZ_NAMESPACE.mostSignificantBits)
                .putLong(DENZ_NAMESPACE.leastSignificantBits)
                .array()
        val hash = MessageDigest.getInstance("SHA-1").digest(namespace + "$table:$defaultKey".toByteArray())
        val bytes = ByteBuffer.wrap(hash)
        val high = (bytes.getLong() and 0xF000L.inv()) or 0x5000L
        val low = (bytes.getLong() and (3L shl 62).inv()) or (1L shl 63)
        return UUID(high, low).toString()
    }
}
