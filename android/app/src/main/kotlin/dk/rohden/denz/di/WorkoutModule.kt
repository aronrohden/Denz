package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import dk.rohden.denz.data.workout.WorkoutExerciseReferenceCheck

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkoutModule {
    @Binds
    @IntoSet
    abstract fun bindExerciseReferenceCheck(check: WorkoutExerciseReferenceCheck): ExerciseReferenceCheck
}
