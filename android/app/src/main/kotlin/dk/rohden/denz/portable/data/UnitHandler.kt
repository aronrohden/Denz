package dk.rohden.denz.portable.data

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.UnitType
import java.time.Instant

/** One section of a file: what an import of it adds, and how that is taken back. */
interface UnitHandler {
    /** Handlers run from the lowest up, so that what an item refers to is planned before it. */
    val order: Int

    /** Names a number of the section's items in the preview. */
    @get:PluralsRes
    val countLabel: Int

    /**
     * What each item of the section needs when it is added, all by reference. Nothing for an item that is used as the
     * user has it.
     */
    suspend fun needs(file: PortableFileV3): Map<String, List<String>> = emptyMap()

    /**
     * Plans the items of the section whose reference is in [needed]. [planned] holds the rows of the earlier sections
     * by their references, and [target] is where the file's root goes, if the user chose a place. Writes nothing.
     */
    suspend fun plan(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        needed: Set<String>,
        target: ImportTarget?,
    ): SectionPlan

    /** False when the row [id] is deleted or missing. */
    suspend fun isLive(id: String): Boolean

    /** Deletes the rows [ids] that an import created. */
    suspend fun delete(
        ids: List<String>,
        now: Instant,
    )
}

/** The places of a plan that a file can be added to, each with the unit that fits there. */
enum class TargetKind(
    val accepts: UnitType,
) {
    PROGRAM(UnitType.ROUTINE),
    DAY(UnitType.SESSION),
    SESSION(UnitType.EXERCISE_BLOCK),
}

/** The program, day or session with [id] that the user adds a file to. */
data class ImportTarget(
    val kind: TargetKind,
    val id: String,
)

/** The row an item of a file stands for, and its name in the app. */
data class PlannedRow(
    val id: String,
    val name: String,
)

/** The unit a file shares, as the preview shows it. */
data class PlannedRoot(
    val id: String,
    val name: String,
    @StringRes val typeLabel: Int,
    /** Null for a unit without an icon of its own. */
    val icon: ExerciseIcon?,
)

class SectionPlan(
    /** By the reference of each item. */
    val rows: Map<String, PlannedRow>,
    /** The ids of the user's rows that are used as they are. */
    val reused: Set<String>,
    /** The ids of the rows that [insert] adds and that count as items of the section. */
    val created: List<String>,
    val insert: suspend (now: Instant) -> Unit,
    /** Set by the section that holds the file's root. */
    val root: PlannedRoot? = null,
    /** What the preview says instead of the number of created items. */
    val lines: List<PreviewLine>? = null,
    /** False when the user's data changed so that the planned rows can no longer be added as shown. */
    val stillFits: suspend () -> Boolean = { true },
)

/** The user's default item with [defaultKey], unless it is deleted or this app version does not ship the key. */
internal suspend fun <E : SyncedRecord> DefaultContent.liveDefault(
    table: String,
    defaultKey: String?,
    find: suspend (String) -> E?,
): E? =
    defaultKey
        ?.takeIf { it in keys() }
        ?.let { find(DefaultIds.of(table, it)) }
        ?.takeIf { it.deletedAt == null }
