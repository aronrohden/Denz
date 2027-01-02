package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.summary.NoBodyCard
import dk.rohden.denz.data.summary.NoSessionAchievements
import dk.rohden.denz.data.summary.NoSessionGoalProgress
import dk.rohden.denz.data.summary.SessionAchievementsSource
import dk.rohden.denz.data.summary.SessionGoalProgressSource
import dk.rohden.denz.data.summary.SummaryBodyCardSource

@Module
@InstallIn(SingletonComponent::class)
abstract class SummaryModule {
    @Binds
    abstract fun bindSessionAchievementsSource(source: NoSessionAchievements): SessionAchievementsSource

    @Binds
    abstract fun bindSessionGoalProgressSource(source: NoSessionGoalProgress): SessionGoalProgressSource

    @Binds
    abstract fun bindSummaryBodyCardSource(source: NoBodyCard): SummaryBodyCardSource
}
