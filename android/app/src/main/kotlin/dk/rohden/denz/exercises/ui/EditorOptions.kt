package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.exercise.effectivePbThreshold
import dk.rohden.denz.domain.exercise.recordsWeight
import dk.rohden.denz.domain.units.DistanceUnit
import kotlinx.coroutines.CoroutineScope
import java.io.Serializable

private const val OPTIONS = "options"
private const val SHEET_OPTION = "sheetOptionId"
private const val SHEET_EQUIPMENT = "sheetEquipmentId"
private const val SHEET_DUPLICATE = "sheetDuplicate"
private const val SHEET_ARCHIVED = "sheetArchivedDuplicate"

/** An option as the editor holds it, so that it survives process death also before the exercise is stored. */
internal data class DraftOption(
    val id: String,
    val equipmentId: String,
    val convention: String,
    val position: Int,
    val pbMinReps: Int? = null,
    val pbMinDistanceM: Double? = null,
) : Serializable {
    fun toNewOption() =
        NewOption(id, equipmentId, WeightConvention.fromCode(convention), position, pbMinReps, pbMinDistanceM)

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/** The option whose details are open. [selected] is the convention it has, or would get by default. */
@Immutable
data class OptionSheet(
    val equipment: String,
    val selected: WeightConvention,
    /** The picked convention is taken by another option, so nothing was stored. */
    val duplicate: Boolean,
    /** The picked convention belongs to an archived option, so nothing was stored either. */
    val archivedDuplicate: Boolean = false,
    /** Null while the option is still to be added. */
    val optionId: String? = null,
    /** Without weight there is no convention to choose. */
    val showConvention: Boolean = true,
    /** A log refers to the option. */
    val conventionLocked: Boolean = false,
    val threshold: PbThreshold? = null,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
)

/** The exercise's equipment options, in the user's order. */
class EditorOptions internal constructor(
    private val savedState: SavedStateHandle,
    private val idGenerator: IdGenerator,
    private val exerciseId: String,
    private val repository: ExerciseOptionRepository,
    private val stored: () -> List<DraftOption>,
    private val archived: () -> List<DraftOption>,
    /** Every equipment type that is not deleted, or null while they are not read. */
    private val equipment: () -> List<Equipment>?,
    private val trackingType: () -> TrackingType,
    private val pbMinRepsDefault: () -> Int,
    private val distanceUnit: () -> DistanceUnit,
    /** The options that a log refers to. */
    private val referred: () -> Set<String>,
    scope: CoroutineScope,
    private val changed: () -> Unit,
) {
    val thresholds =
        OptionThresholds(
            savedState = savedState,
            repository = repository,
            scope = scope,
            opened = ::opened,
            replace = { option -> set(current().map { if (it.id == option.id) option else it }) },
            unit = distanceUnit,
            changed = changed,
        )

    /** Removing and archiving an option, and what can be undone. */
    val removals =
        OptionRemovals(
            exerciseId = exerciseId,
            repository = repository,
            current = ::current,
            set = ::set,
            typeName = { id -> type(id)?.name?.cutForDisplay(NAME_MAX_CODE_POINTS).orEmpty() },
            changed = changed,
        )

    // One of a type that was deleted elsewhere is hidden.
    internal fun current(): List<DraftOption> {
        val draft = savedState.get<ArrayList<DraftOption>>(OPTIONS)
        val known = equipment()?.mapTo(mutableSetOf()) { it.id }
        return when {
            draft == null -> stored()
            known == null -> draft
            else -> draft.filter { it.equipmentId in known }
        }
    }

    private fun type(equipmentId: String?): Equipment? = equipment()?.firstOrNull { it.id == equipmentId }

    internal fun sheet(): OptionSheet? {
        val option = opened()
        val equipmentId = option?.equipmentId ?: savedState[SHEET_EQUIPMENT]
        val type = type(equipmentId) ?: return null
        return OptionSheet(
            equipment = type.name.cutForDisplay(NAME_MAX_CODE_POINTS),
            selected = option?.let { WeightConvention.fromCode(it.convention) } ?: type.defaultConvention,
            duplicate = savedState[SHEET_DUPLICATE] ?: false,
            archivedDuplicate = savedState[SHEET_ARCHIVED] ?: false,
            optionId = option?.id,
            showConvention = trackingType().recordsWeight,
            conventionLocked = option != null && option.id in referred(),
            threshold =
                option?.let {
                    effectivePbThreshold(
                        trackingType(),
                        it.pbMinReps,
                        thresholds.distanceMetres(it),
                        pbMinRepsDefault(),
                    )
                },
            distanceUnit = distanceUnit(),
        )
    }

    private fun opened(): DraftOption? = current().firstOrNull { it.id == savedState.get<String>(SHEET_OPTION) }

    /**
     * Adds the type with its default convention, or brings the archived option with that pair back. When the exercise
     * has the pair already, the sheet asks for another convention first; without weight there is none to choose, so
     * nothing is added.
     */
    fun add(equipmentId: String) {
        val type = type(equipmentId) ?: return
        if (!current().has(equipmentId, type.defaultConvention)) {
            append(equipmentId, type.defaultConvention)
        } else if (trackingType().recordsWeight) {
            show(equipmentId = equipmentId, duplicate = true)
        }
    }

    /** Opens the details of an option, or closes them. */
    fun showDetails(optionId: String?) = show(optionId = optionId)

    fun chooseConvention(convention: WeightConvention.Known) {
        val options = current()
        val option = options.firstOrNull { it.id == savedState.get<String>(SHEET_OPTION) }
        val equipmentId = option?.equipmentId ?: savedState.get<String>(SHEET_EQUIPMENT) ?: return
        val duplicate = options.filter { it.id != option?.id }.has(equipmentId, convention)
        // An option that is there cannot take over the pair of an archived one.
        val archivedDuplicate = !duplicate && option != null && shelved(equipmentId, convention) != null
        if (duplicate || archivedDuplicate) {
            savedState[SHEET_DUPLICATE] = duplicate
            savedState[SHEET_ARCHIVED] = archivedDuplicate
            changed()
            return
        }
        if (option == null) {
            append(equipmentId, convention)
        } else {
            set(options.map { if (it.id == option.id) it.copy(convention = convention.code) else it })
            repository.setConvention(option.id, convention)
        }
        show()
    }

    private fun shelved(
        equipmentId: String,
        convention: WeightConvention,
    ): DraftOption? =
        (archived() + removals.archivedHere.values).firstOrNull {
            it.equipmentId == equipmentId && it.convention == convention.code
        }

    private fun append(
        equipmentId: String,
        convention: WeightConvention,
    ) {
        val options = current()
        val shelved = shelved(equipmentId, convention)
        if (shelved != null) {
            removals.forget(shelved.id)
            set((options + shelved).sortedBy { it.position })
            repository.unarchive(exerciseId, shelved.toNewOption())
            return
        }
        // Also after the removed and archived ones, so that bringing one back puts it where it was.
        val last = (options + archived() + removals.held()).maxOfOrNull { it.position } ?: -1
        val option = DraftOption(idGenerator.newId(), equipmentId, convention.code, last + 1)
        set(options + option)
        repository.add(exerciseId, option.toNewOption())
    }

    private fun show(
        optionId: String? = null,
        equipmentId: String? = null,
        duplicate: Boolean = false,
    ) {
        thresholds.store()
        savedState[SHEET_OPTION] = optionId
        savedState[SHEET_EQUIPMENT] = equipmentId
        savedState[SHEET_DUPLICATE] = duplicate
        savedState[SHEET_ARCHIVED] = false
        changed()
    }

    private fun set(options: List<DraftOption>) {
        savedState[OPTIONS] = ArrayList(options)
        changed()
    }
}

internal fun List<DraftOption>.has(
    equipmentId: String,
    convention: WeightConvention,
) = any { it.equipmentId == equipmentId && it.convention == convention.code }
