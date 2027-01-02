package dk.rohden.denz.progress.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.bodymap.BodyMapLevels
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.FunPeriod
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.progress.MilestoneProgress
import dk.rohden.denz.domain.progress.ProgressLink
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.records.ui.ShownRecord
import java.time.Instant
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

sealed interface HighlightEntry {
    val link: ProgressLink

    @Immutable
    data class Record(
        /** Null when the exercise is not known on this device. */
        val name: String?,
        val record: ShownRecord,
        val convention: WeightConvention,
        val date: LocalDate,
        override val link: ProgressLink,
    ) : HighlightEntry

    @Immutable
    data class Achievement(
        val title: String,
        val achievedAt: Instant,
        override val link: ProgressLink,
    ) : HighlightEntry
}

@Immutable
data class HighlightsModel(
    /** All of them, newest first; the section lists the first ones. */
    val entries: List<HighlightEntry>,
    val units: UnitDefaults,
) : SectionModel {
    override val section: ProgressSection get() = ProgressSection.HIGHLIGHTS
}

@Immutable
data class FunPeriodModel(
    val period: FunPeriod,
    val volume: Volume,
    val distanceM: Double,
    val volumeComparison: Comparison?,
    val distanceComparison: Comparison?,
)

/** A milestone to celebrate, by its place on the ladder. */
@Immutable
data class MilestoneCardModel(
    val kind: MilestoneKind,
    val index: Int,
    val threshold: Double,
)

@Immutable
data class FunModel(
    val periods: List<FunPeriodModel>,
    /** False when every distance total is zero. */
    val showsDistance: Boolean,
    val milestones: List<MilestoneProgress>,
    val celebrations: List<MilestoneCardModel>,
    val units: UnitDefaults,
) : SectionModel {
    override val section: ProgressSection get() = ProgressSection.FUN
}

/** A section whose content another feature provides. */
@Immutable
data class SlotModel(
    override val section: ProgressSection,
) : SectionModel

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
            highlights: SectionState<SectionModel> = SectionState.Hidden,
            slots: Map<ProgressSection, SectionState<SectionModel>> = emptyMap(),
        ): List<SectionState<SectionModel>> =
            ProgressSection.entries.map {
                when (it) {
                    ProgressSection.HIGHLIGHTS -> highlights
                    ProgressSection.THIS_WEEK -> thisWeek
                    ProgressSection.TRENDS -> trends
                    else -> slots[it] ?: SectionState.Hidden
                }
            }
    }
}
