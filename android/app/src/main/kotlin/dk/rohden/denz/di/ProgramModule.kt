package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.data.program.PlanSource
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class ProgramModule {
    @Binds
    abstract fun bindPlanSource(repository: ProgramRepository): PlanSource

    @Binds
    abstract fun bindPlanEditing(writer: PlanWriter): PlanEditing
}
