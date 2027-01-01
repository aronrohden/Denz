package dk.rohden.denz.data.timer

import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.timer.ExerciseRestInfo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
        private val read = MutableStateFlow<Map<String, ExerciseRestInfo>>(emptyMap())

        /** The ids [read] was last read for. */
        private val readFor = MutableStateFlow<Set<String>>(emptySet())

        val info: StateFlow<Map<String, ExerciseRestInfo>> = read.asStateFlow()

        init {
            scope.launch(dispatcher) {
                store.active
                    .map { workout -> workout?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                    .distinctUntilChanged()
                    .flatMapLatest { ids ->
                        val found = if (ids.isEmpty()) flowOf(emptyList()) else exercises.observeByIds(ids)
                        found.map { ids to it }
                    }.collect { (ids, known) ->
                        read.value =
                            known.associate { exercise ->
                                exercise.id to
                                    ExerciseRestInfo(
                                        exercise.cooldownSeconds.toDouble(),
                                        exercise.muscles.mapTo(mutableSetOf()) { it.id },
                                    )
                            }
                        readFor.value = ids
                    }
            }
        }

        /** Returns once [info] holds what storage has of [ids]. */
        suspend fun awaitLoaded(ids: Set<String>) {
            readFor.first { it.containsAll(ids) }
        }
    }
