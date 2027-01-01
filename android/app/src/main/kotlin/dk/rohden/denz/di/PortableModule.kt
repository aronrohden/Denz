package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import dk.rohden.denz.data.gym.GymUnitHandler
import dk.rohden.denz.data.user.LocalFiles
import dk.rohden.denz.notifications.DeviceWorkoutState
import dk.rohden.denz.portable.data.DefaultContentControls
import dk.rohden.denz.portable.data.DefaultContentRepository
import dk.rohden.denz.portable.data.EquipmentUnitHandler
import dk.rohden.denz.portable.data.ExerciseShare
import dk.rohden.denz.portable.data.ExerciseSharing
import dk.rohden.denz.portable.data.ExerciseUnitHandler
import dk.rohden.denz.portable.data.GymShare
import dk.rohden.denz.portable.data.GymSharing
import dk.rohden.denz.portable.data.MuscleGroupUnitHandler
import dk.rohden.denz.portable.data.PortableCaches
import dk.rohden.denz.portable.data.UnitHandler
import dk.rohden.denz.portable.data.VariationUnitHandler

@Module
@InstallIn(SingletonComponent::class)
abstract class PortableModule {
    @Binds
    abstract fun bindExerciseShare(sharing: ExerciseSharing): ExerciseShare

    @Binds
    abstract fun bindGymShare(sharing: GymSharing): GymShare

    @Binds
    @IntoMap
    @StringKey("gym")
    abstract fun bindGymHandler(handler: GymUnitHandler): UnitHandler

    @Binds
    abstract fun bindDefaultContentControls(repository: DefaultContentRepository): DefaultContentControls

    @Binds
    @IntoMap
    @StringKey("muscle_group")
    abstract fun bindMuscleGroupHandler(handler: MuscleGroupUnitHandler): UnitHandler

    @Binds
    @IntoMap
    @StringKey("equipment")
    abstract fun bindEquipmentHandler(handler: EquipmentUnitHandler): UnitHandler

    @Binds
    @IntoMap
    @StringKey("variation")
    abstract fun bindVariationHandler(handler: VariationUnitHandler): UnitHandler

    @Binds
    @IntoMap
    @StringKey("exercise")
    abstract fun bindExerciseHandler(handler: ExerciseUnitHandler): UnitHandler

    companion object {
        @Provides
        fun provideLocalFiles(
            caches: PortableCaches,
            workoutState: DeviceWorkoutState,
        ): LocalFiles =
            LocalFiles {
                caches.clear()
                workoutState.clear()
            }
    }
}
