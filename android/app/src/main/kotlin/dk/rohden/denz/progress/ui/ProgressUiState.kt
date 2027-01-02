package dk.rohden.denz.progress.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.bodymap.BodyMapLevels
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.records.ui.ShownRecord
import java.time.LocalDate

/** The sections of the Progress view, in the order they are shown. */
enum class ProgressSection {
    HIGHLIGHTS,
    GOALS,
    THIS_WEEK,
    TRENDS,
    BODY,
    FUN,
    ACHIEVEMENTS,
}

/** What a section shows. */
sealed interface SectionModel {
    val section: ProgressSection
}

sealed interface SectionState<out T> {
    /** Not known yet whether it is shown. */
    data object Pending : SectionState<Nothing>

    data object Hidden : SectionState<Nothing>

    data class Ready<T>(
        val model: T,
    ) : SectionState<T>
}

/**
 * What to show of sections that are in their order: those before the first pending one, without the hidden ones. A
 * section can therefore only be added below what is already shown.
 */
fun <T> shownSections(sections: List<SectionState<T>>): List<T> =
    sections
        .takeWhile { it != SectionState.Pending }
        .filterIsInstance<SectionState.Ready<T>>()
        .map { it.model }

@Immutable
data class MuscleRow(
    val groupId: String,
    val name: String,
    val defaultKey: String?,
    val volumeKg: Double,
    val sets: Int,
    val level: Emphasis,
)

@Immutable
data class ThisWeekModel(
    val muscles: List<MuscleRow>,
    val workouts: Int,
    val needsBodyweight: Boolean,
    val weightUnit: WeightUnit,
    /** Null when the schedule could not be read. */
    val consistency: Consistency? = null,
    /** False before the first finished workout, when only the planned sessions are shown. */
    val showsVolume: Boolean = true,
) : SectionModel {
    override val section: ProgressSection get() = ProgressSection.THIS_WEEK

    val levels: BodyMapLevels =
        BodyMapLevels.from(
            muscles
                .mapNotNull { row -> row.defaultKey?.let { it to row.level } }
                .groupBy({ it.first }, { it.second })
                .mapValues { it.value.max() },
        )
}

@Immutable
data class TrendsRow(
    val key: RecordKey,
    /** Null when the exercise is not known on this device. */
    val name: String?,
    /** Null while no set counts as a record. */
    val record: ShownRecord?,
    val convention: WeightConvention,
    val lastTrained: LocalDate,
)

@Immutable
data class TrendsModel(
    val rows: List<TrendsRow>,
    val units: UnitDefaults,
) : SectionModel {
    override val section: ProgressSection get() = ProgressSection.TRENDS
}

@Immutable
data class ProgressUiState(
    /** One state for each [ProgressSection], in their order. */
    val sections: List<SectionState<SectionModel>> = sections(thisWeek = SectionState.Pending),
    /** No workout was ever finished. */
    val firstUse: Boolean = false,
) {
    val shown: List<SectionModel> get() = shownSections(sections)

    companion object {
        /** The sections that nothing provides are hidden. */
        fun sections(
            thisWeek: SectionState<SectionModel>,
            trends: SectionState<SectionModel> = SectionState.Hidden,
        ): List<SectionState<SectionModel>> =
            ProgressSection.entries.map {
                when (it) {
                    ProgressSection.THIS_WEEK -> thisWeek
                    ProgressSection.TRENDS -> trends
                    else -> SectionState.Hidden
                }
            }
    }
}
