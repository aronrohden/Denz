package dk.rohden.denz.portable.data

import androidx.annotation.PluralsRes
import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.domain.portable.PortableFileV1
import dk.rohden.denz.domain.portable.ValidatedContent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.combine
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
        /**
         * Waits for the default content first, so that it is reused instead of added again. A failed attempt to add it
         * ends the wait.
         */
        suspend fun plan(content: ValidatedContent): ImportPlan {
            combine(defaults.firstImportDone, defaults.importFailed, Boolean::or).first { it }
            return withContext(dispatcher) { database.withTransaction { read(content) } }
        }

        private suspend fun read(content: ValidatedContent): ImportPlan {
            val ordered = handlers.entries.sortedBy { it.value.order }
            val needed = needed(content.file)
            val rows = mutableMapOf<String, PlannedRow>()
            val sections =
                ordered.associate { (code, handler) ->
                    code to handler.plan(content.file, rows, needed).also { rows += it.rows }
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

        // The root and what the added items need. What only a reused item refers to is left out.
        private suspend fun needed(file: PortableFileV1): Set<String> {
            val needs = mutableMapOf<String, List<String>>()
            handlers.values.forEach { needs += it.needs(file) }
            val needed = mutableSetOf<String>()
            val next = ArrayDeque(listOfNotNull(file.root?.ref))
            while (next.isNotEmpty()) {
                val ref = next.removeFirst()
                if (needed.add(ref)) next.addAll(needs[ref].orEmpty())
            }
            return needed
        }
    }
