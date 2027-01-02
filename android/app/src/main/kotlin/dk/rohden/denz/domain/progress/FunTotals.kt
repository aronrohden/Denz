package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.comparison.ComparisonChooser
import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.workout.Volume
import java.time.DayOfWeek
import java.time.LocalDate

enum class FunPeriod { WEEK, MONTH, ALL }

/** What was lifted and covered in one period. */
data class PeriodTotal(
    val period: FunPeriod,
    /** Null for all time. */
    val start: LocalDate?,
    val volume: Volume = Volume(),
    val distanceM: Double = 0.0,
) {
    /** The same for a period until its total changes. */
    fun comparison(kind: ComparisonKind): Comparison? {
        val amount = if (kind == ComparisonKind.MASS) volume.kilograms else distanceM
        return ComparisonChooser.choose(amount, kind, "fun-$period-${start ?: ""}-$kind")
    }
}

data class FunTotals(
    val week: PeriodTotal = PeriodTotal(FunPeriod.WEEK, null),
    val month: PeriodTotal = PeriodTotal(FunPeriod.MONTH, null),
    val allTime: PeriodTotal = PeriodTotal(FunPeriod.ALL, null),
) {
    val periods: List<PeriodTotal> get() = listOf(week, month, allTime)

    val hasDistance: Boolean get() = periods.any { it.distanceM > 0 }

    companion object {
        /** [bodyweightAt] tells the bodyweight in effect for a workout. */
        fun of(
            workouts: List<WorkoutAggregate>,
            today: LocalDate,
            firstDayOfWeek: DayOfWeek,
            bodyweightAt: (WorkoutAggregate) -> Double?,
        ): FunTotals {
            val volumes = workouts.map { it to it.volume(bodyweightAt(it)) }

            fun total(
                period: FunPeriod,
                window: PeriodWindow,
            ): PeriodTotal {
                val within = volumes.filter { it.first.localDate in window }
                return PeriodTotal(
                    period,
                    window.start,
                    Volume(within.sumOf { it.second.kilograms }, within.sumOf { it.second.bodyweightReps }),
                    within.sumOf { it.first.distanceM },
                )
            }
            return FunTotals(
                total(FunPeriod.WEEK, PeriodWindow.week(today, firstDayOfWeek)),
                total(FunPeriod.MONTH, PeriodWindow.month(today)),
                total(FunPeriod.ALL, PeriodWindow.all),
            )
        }
    }
}
