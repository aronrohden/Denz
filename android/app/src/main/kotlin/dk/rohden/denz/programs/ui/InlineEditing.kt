package dk.rohden.denz.programs.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.format.parseDecimal
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.REPS
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.SummaryUnits
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.WEIGHT_FRACTION_DIGITS
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.effectiveOption
import dk.rohden.denz.domain.program.maxWeight
import dk.rohden.denz.domain.program.maxWorkingSets
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.util.Locale

private const val BLOCK = "inlineBlock"
private const val FIELD = "inlineField"
private const val TEXT = "inlineText"
private const val UNSTORED = "inlineUnstored"
private const val MAX_RETAINED_LENGTH = 40
private const val DEFAULT_INCREMENT_KG = 2.5
private const val DEFAULT_INCREMENT_LB = 5

/** The numbers of a summary line that are edited where they are. */
enum class InlineField { SETS, REPS, WEIGHT }

/** The number that is being edited in place. */
@Immutable
internal data class InlineView(
    val blockId: String,
    val field: InlineField,
    val text: String,
    /** Counts the times the text was changed other than by typing. */
    val revision: Int = 0,
)

/** What a field accepts, and how far one step goes. */
internal data class InlineRule(
    val min: BigDecimal,
    val max: BigDecimal,
    val fractionDigits: Int,
    val step: BigDecimal,
) {
    fun parse(
        text: String,
        locale: Locale,
    ): DecimalParseResult = parseDecimal(text, locale, min..max, fractionDigits)

    fun rejection(
        text: String,
        locale: Locale,
    ): DecimalRejection? = (parse(text, locale) as? DecimalParseResult.Rejected)?.reason
}

internal fun inlineRule(
    block: Block,
    field: InlineField,
    units: SummaryUnits,
): InlineRule =
    when (field) {
        InlineField.SETS -> {
            InlineRule(BigDecimal.ONE, maxWorkingSets(block).toBigDecimal(), 0, BigDecimal.ONE)
        }

        InlineField.REPS -> {
            InlineRule(REPS.first.toBigDecimal(), REPS.last.toBigDecimal(), 0, BigDecimal.ONE)
        }

        InlineField.WEIGHT -> {
            val step =
                block.effectiveOption
                    ?.incrementKg
                    ?.takeIf { it > 0 }
                    ?.let(units.weight::fromCanonical)
                    ?: when (units.weight) {
                        WeightUnit.KG -> DEFAULT_INCREMENT_KG
                        WeightUnit.LB -> DEFAULT_INCREMENT_LB.toDouble()
                    }
            InlineRule(BigDecimal.ZERO, maxWeight(units.weight), WEIGHT_FRACTION_DIGITS, step.rounded())
        }
    }

internal fun Double.rounded(fractionDigits: Int = WEIGHT_FRACTION_DIGITS): BigDecimal =
    BigDecimal.valueOf(this).setScale(fractionDigits, RoundingMode.HALF_UP)

/** A number as it is typed, without grouping, which the parser refuses. */
internal fun BigDecimal.typed(locale: Locale): String =
    stripTrailingZeros().toPlainString().replace('.', DecimalFormatSymbols.getInstance(locale).decimalSeparator)

internal val Block.workingSets: List<PlanSet>
    get() = sets.filter { it.kind == SetKind.Known.WORKING }

/** The editing of one number on a summary line, which is kept over process death until it is stored. */
internal class InlineEditing(
    private val savedState: SavedStateHandle,
    private val edits: PlanEdits,
    private val units: () -> SummaryUnits,
    private val newId: () -> String,
) {
    private val mutableView = MutableStateFlow(saved())
    val view: StateFlow<InlineView?> = mutableView.asStateFlow()

    fun open(
        blockId: String,
        field: InlineField,
    ) {
        close()
        val block = edits.shown?.block(blockId)?.takeUnless { it.customised } ?: return
        val working = block.workingSets
        val units = units()
        val value =
            when (field) {
                InlineField.SETS -> {
                    working.size.toBigDecimal()
                }

                InlineField.REPS -> {
                    working.firstOrNull()?.reps?.toBigDecimal()
                }

                InlineField.WEIGHT -> {
                    working
                        .firstOrNull()
                        ?.weightKg
                        ?.let(units.weight::fromCanonical)
                        ?.rounded()
                }
            }
        savedState[BLOCK] = blockId
        savedState[FIELD] = field.name
        show(InlineView(blockId, field, value?.typed(units.locale).orEmpty()))
    }

    fun type(input: String) {
        val view = view.value ?: return
        show(view.copy(text = input.take(MAX_RETAINED_LENGTH)))
        store()
    }

    fun step(direction: Int) {
        val view = view.value ?: return
        val block = edits.shown?.block(view.blockId) ?: return
        val units = units()
        val rule = inlineRule(block, view.field, units)
        val current = (rule.parse(view.text, units.locale) as? DecimalParseResult.Valid)?.value
        val next =
            current
                ?.add(rule.step.multiply(direction.toBigDecimal()))
                ?.coerceIn(rule.min, rule.max)
                ?: rule.step.coerceIn(rule.min, rule.max)
        show(view.copy(text = next.typed(units.locale), revision = view.revision + 1))
        store()
    }

    fun close() {
        edits.flush()
        savedState.remove<String>(BLOCK)
        savedState.remove<String>(FIELD)
        savedState.remove<String>(TEXT)
        savedState.remove<Boolean>(UNSTORED)
        mutableView.update { null }
    }

    /** Stores what was typed and not stored, as after process death. Needs the plan to be read. */
    fun restore() {
        if (savedState.get<Boolean>(UNSTORED) != true) return
        store()
        edits.flush()
    }

    fun written(edit: PlanEdit) {
        val view = view.value ?: return
        val mine = edit(view) ?: return
        val holds =
            if (mine is PlanEdit.ResizeSets) {
                edit is PlanEdit.ResizeSets && edit.blockId == mine.blockId && edit.sets.size == mine.sets.size
            } else {
                edit == mine
            }
        if (holds) savedState[UNSTORED] = false
    }

    private fun saved(): InlineView? {
        val blockId = savedState.get<String>(BLOCK)
        val field = savedState.get<String>(FIELD)
        if (blockId == null || field == null) return null
        return InlineView(blockId, InlineField.valueOf(field), savedState.get<String>(TEXT).orEmpty())
    }

    private fun show(view: InlineView) {
        savedState[TEXT] = view.text
        mutableView.update { view }
    }

    private fun store() {
        val view = view.value ?: return
        savedState[UNSTORED] = true
        edits.typed(view.blockId to view.field, edit(view))
    }

    /** Null when the text cannot be stored. */
    private fun edit(view: InlineView): PlanEdit? {
        // Without what is still being typed, so that "1" on the way to "12" takes nothing away.
        val block = edits.settled?.block(view.blockId) ?: return null
        return inlineChange(block, view, units(), newId)
    }
}

private fun inlineChange(
    block: Block,
    view: InlineView,
    units: SummaryUnits,
    newId: () -> String,
): PlanEdit? {
    val parsed = inlineRule(block, view.field, units).parse(view.text, units.locale)
    val value = (parsed as? DecimalParseResult.Valid)?.value ?: return null
    return when (view.field) {
        InlineField.SETS -> resize(block, value.toInt(), newId)
        InlineField.REPS -> targets(block, TargetField.REPS, value.toDouble())
        InlineField.WEIGHT -> targets(block, TargetField.WEIGHT, units.weight.toCanonical(value.toDouble()))
    }
}

private fun targets(
    block: Block,
    field: TargetField,
    value: Double,
) = PlanEdit.SetTargets(block.id, field, block.workingSets.associate { it.id to value })

/** The block with [count] working sets. Added sets copy the last one. */
internal fun resize(
    block: Block,
    count: Int,
    newId: () -> String,
): PlanEdit? {
    val working = block.workingSets
    return working.lastOrNull()?.let { last ->
        val added = List((count - working.size).coerceAtLeast(0)) { last.copy(id = newId()) }
        PlanEdit.ResizeSets(block.id, working.take(count) + added)
    }
}
