package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.data.masterdata.ExerciseArchiving
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.portable.data.DefaultContentImporter

@Module
@InstallIn(SingletonComponent::class)
abstract class MasterDataModule {
    @Binds
    abstract fun bindExerciseLibrarySource(repository: ExerciseRepository): ExerciseLibrarySource

    @Binds
    abstract fun bindExerciseArchiving(repository: ExerciseRepository): ExerciseArchiving

    @Binds
    abstract fun bindDefaultContent(importer: DefaultContentImporter): DefaultContent

    /** Empty until a feature that stores references contributes its check. */
    @Multibinds
    abstract fun exerciseReferenceChecks(): Set<ExerciseReferenceCheck>
}
