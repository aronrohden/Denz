package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.portable.data.ExerciseShare
import dk.rohden.denz.portable.data.ExerciseSharing

@Module
@InstallIn(SingletonComponent::class)
abstract class PortableModule {
    @Binds
    abstract fun bindExerciseShare(sharing: ExerciseSharing): ExerciseShare
}
