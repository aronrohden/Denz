package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.gym.GymEditing
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.data.gym.GymRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class GymModule {
    @Binds
    abstract fun bindGymOverviewSource(repository: GymRepository): GymOverviewSource

    @Binds
    abstract fun bindGymEditing(repository: GymRepository): GymEditing
}
