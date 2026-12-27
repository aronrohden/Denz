package dk.rohden.denz.portable.data

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType
import java.io.Serializable
import java.time.Clock
import javax.inject.Inject

/** What an import added, so that it can be shown and taken back. */
data class ImportReceipt(
    val rootId: String,
    val rootName: String,
    /** The ids of the new rows by unit type code. */
    val created: Map<String, List<String>>,
    /** The root is a gym, not an exercise. */
    val isGym: Boolean = false,
    /** The root is part of a program, and [rootId] is that program's. */
    val isProgram: Boolean = false,
) : Serializable {
    private companion object {
        const val serialVersionUID = 1L
    }
}

sealed interface ImportResult {
    data class Saved(
        val receipt: ImportReceipt,
    ) : ImportResult

    /** Nothing was saved. */
    data class Refused(
        val error: PortableError,
    ) : ImportResult
}

/** Both writes are one transaction in their turn of the write queue, and finish also when the screen is gone. */
class ImportWriter
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val handlers: Map<String, @JvmSuppressWildcards UnitHandler>,
        private val clock: Clock,
    ) {
        suspend fun write(plan: ImportPlan): ImportResult =
            queue.submit {
                unlessWriteFails { database.withTransaction { save(plan) } }
                    ?: ImportResult.Refused(PortableError.SaveFailed)
            }

        /** False when storage rejects the removal, which then has removed nothing. */
        suspend fun undo(receipt: ImportReceipt): Boolean =
            queue.submit {
                unlessWriteFails {
                    database.withTransaction {
                        val now = clock.instant()
                        receipt.created.forEach { (code, ids) -> handlers.getValue(code).delete(ids, now) }
                    }
                } != null
            }

        private suspend fun save(plan: ImportPlan): ImportResult {
            val changed =
                plan.sections.any { (code, section) ->
                    section.reused.any { !handlers.getValue(code).isLive(it) } || !section.stillFits()
                }
            if (changed) return ImportResult.Refused(PortableError.ContentChanged)

            val now = clock.instant()
            plan.sections.values.forEach { it.insert(now) }
            val created = plan.sections.mapValues { it.value.created }
            val type =
                plan.content.file.root
                    ?.type
                    ?.let(UnitType::fromCode)
            return ImportResult.Saved(
                ImportReceipt(
                    rootId = plan.root.id,
                    rootName = plan.root.name,
                    created = created,
                    isGym = type == UnitType.GYM,
                    isProgram = type != UnitType.GYM && type != UnitType.EXERCISE,
                ),
            )
        }
    }
