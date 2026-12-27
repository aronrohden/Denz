package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramExerciseReferenceCheck
import dk.rohden.denz.data.program.ProgramRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class ProgramModule {
    @Binds
    abstract fun bindPlanSource(repository: ProgramRepository): PlanSource

    @Binds
    abstract fun bindPlanEditing(writer: PlanWriter): PlanEditing

    @Binds
    @IntoSet
    abstract fun bindExerciseReferenceCheck(check: ProgramExerciseReferenceCheck): ExerciseReferenceCheck
}
