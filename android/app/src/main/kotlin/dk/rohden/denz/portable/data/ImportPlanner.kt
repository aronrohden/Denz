package dk.rohden.denz.portable.data

import androidx.annotation.PluralsRes
import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.domain.portable.ValidatedContent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** A number of items of one section. */
data class ItemCount(
    @PluralsRes val label: Int,
    val count: Int,
)

/** What an import of [content] will write. */
class ImportPlan(
    val content: ValidatedContent,
    val root: PlannedRoot,
    /** By unit type code, in the order they are saved. */
    val sections: Map<String, SectionPlan>,
    val adds: List<ItemCount>,
    val uses: List<ItemCount>,
)

class ImportPlanner
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val handlers: Map<String, @JvmSuppressWildcards UnitHandler>,
        private val defaults: DefaultContent,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        /** Waits for the default content first, so that it is reused instead of added again. */
        suspend fun plan(content: ValidatedContent): ImportPlan {
            defaults.firstImportDone.first { it }
            return withContext(dispatcher) { database.withTransaction { read(content) } }
        }

        private suspend fun read(content: ValidatedContent): ImportPlan {
            val ordered = handlers.entries.sortedBy { it.value.order }
            val rows = mutableMapOf<String, PlannedRow>()
            val sections =
                ordered.associate { (code, handler) ->
                    code to handler.plan(content.file, rows).also { rows += it.rows }
                }

            fun counts(count: (SectionPlan) -> Int) =
                ordered
                    .map { (code, handler) -> ItemCount(handler.countLabel, count(sections.getValue(code))) }
                    .filter { it.count > 0 }

            return ImportPlan(
                content = content,
                root = checkNotNull(sections.values.firstNotNullOfOrNull { it.root }),
                sections = sections,
                adds = counts { it.created.size },
                uses = counts { it.reused.size },
            )
        }
    }
