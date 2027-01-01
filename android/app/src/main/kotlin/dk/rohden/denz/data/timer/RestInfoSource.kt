package dk.rohden.denz.data.timer

import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.timer.ExerciseRestInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The cooldown and muscles of the active workout's exercises, by exercise id, held in memory so that a logged set
 * decides about its rest without reading anything.
 */
@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class RestInfoSource
    @Inject
    constructor(
        store: ActiveWorkoutStore,
        exercises: ExerciseRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
        @ApplicationScope scope: CoroutineScope,
    ) {
        val info: StateFlow<Map<String, ExerciseRestInfo>> =
            store.active
                .map { workout -> workout?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                .distinctUntilChanged()
                .flatMapLatest { ids ->
                    if (ids.isEmpty()) {
                        flowOf(emptyMap())
                    } else {
                        exercises.observeByIds(ids).map { known ->
                            known.associate { exercise ->
                                exercise.id to
                                    ExerciseRestInfo(
                                        exercise.cooldownSeconds.toDouble(),
                                        exercise.muscles.mapTo(mutableSetOf()) { it.id },
                                    )
                            }
                        }
                    }
                }.flowOn(dispatcher)
                .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }
