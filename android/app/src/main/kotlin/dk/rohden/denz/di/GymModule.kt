package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.gym.GymEditing
import dk.rohden.denz.data.gym.GymInventoryEditing
import dk.rohden.denz.data.gym.GymInventoryRepository
import dk.rohden.denz.data.gym.GymInventorySource
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.data.gym.GymRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class GymModule {
    @Binds
    abstract fun bindGymOverviewSource(repository: GymRepository): GymOverviewSource

    @Binds
    abstract fun bindGymEditing(repository: GymRepository): GymEditing

    @Binds
    abstract fun bindGymInventorySource(repository: GymInventoryRepository): GymInventorySource

    @Binds
    abstract fun bindGymInventoryEditing(repository: GymInventoryRepository): GymInventoryEditing
}
