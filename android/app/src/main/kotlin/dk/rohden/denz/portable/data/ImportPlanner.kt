package dk.rohden.denz.portable.data

import androidx.annotation.PluralsRes
import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.ValidatedContent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One line of the preview about what an import brings. */
sealed interface PreviewLine

/** A number of items of one section. */
data class ItemCount(
    @PluralsRes val label: Int,
    val count: Int,
) : PreviewLine

/** The gym that is added. [equipmentTypes] is null for one with everything available. */
data class GymLine(
    val name: String,
    val equipmentTypes: Int?,
) : PreviewLine

/** What an import of [content] will write. */
class ImportPlan(
    val content: ValidatedContent,
    val root: PlannedRoot,
    /** By unit type code, in the order they are saved. */
    val sections: Map<String, SectionPlan>,
    val adds: List<PreviewLine>,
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
        suspend fun plan(
            content: ValidatedContent,
            target: ImportTarget? = null,
        ): ImportPlan {
            combine(defaults.firstImportDone, defaults.importFailed, Boolean::or).first { it }
            return withContext(dispatcher) { database.withTransaction { read(content, target) } }
        }

        private suspend fun read(
            content: ValidatedContent,
            target: ImportTarget?,
        ): ImportPlan {
            val ordered = handlers.entries.sortedBy { it.value.order }
            val needed = needed(content.file)
            val rows = mutableMapOf<String, PlannedRow>()
            val sections =
                ordered.associate { (code, handler) ->
                    code to handler.plan(content.file, rows, needed, target).also { rows += it.rows }
                }

            fun count(
                handler: UnitHandler,
                count: Int,
            ) = ItemCount(handler.countLabel, count).takeIf { count > 0 }

            return ImportPlan(
                content = content,
                root = checkNotNull(sections.values.firstNotNullOfOrNull { it.root }),
                sections = sections,
                adds =
                    ordered.flatMap { (code, handler) ->
                        val section = sections.getValue(code)
                        section.lines ?: listOfNotNull(count(handler, section.created.size))
                    },
                uses = ordered.mapNotNull { (code, handler) -> count(handler, sections.getValue(code).reused.size) },
            )
        }

        // The root and what the added items need. What only a reused item refers to is left out.
        private suspend fun needed(file: PortableFileV3): Set<String> {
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
