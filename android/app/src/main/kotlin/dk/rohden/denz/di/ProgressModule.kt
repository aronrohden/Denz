package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.progress.NoRecentAchievements
import dk.rohden.denz.data.progress.RecentAchievementsSource

@Module
@InstallIn(SingletonComponent::class)
abstract class ProgressModule {
    @Binds
    abstract fun bindRecentAchievementsSource(source: NoRecentAchievements): RecentAchievementsSource
}
