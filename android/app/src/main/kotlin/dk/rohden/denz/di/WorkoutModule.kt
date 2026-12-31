package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.data.workout.NoBodyweight
import dk.rohden.denz.data.workout.WorkoutExerciseReferenceCheck
import dk.rohden.denz.sync.data.UndoPeriod
import dk.rohden.denz.sync.data.UndoWindow

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkoutModule {
    @Binds
    @IntoSet
    abstract fun bindExerciseReferenceCheck(check: WorkoutExerciseReferenceCheck): ExerciseReferenceCheck

    @Binds
    abstract fun bindUndoPeriod(window: UndoWindow): UndoPeriod

    @Binds
    abstract fun bindBodyweightSource(source: NoBodyweight): BodyweightSource
}
