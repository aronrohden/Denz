package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.masterdata.ExerciseRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class MasterDataModule {
    @Binds
    abstract fun bindExerciseLibrarySource(repository: ExerciseRepository): ExerciseLibrarySource
}
