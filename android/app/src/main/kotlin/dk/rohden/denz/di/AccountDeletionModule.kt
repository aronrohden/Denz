package dk.rohden.denz.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.account.data.AccountDeletionRecovery
import dk.rohden.denz.data.user.InterruptedDeletion

@Module
@InstallIn(SingletonComponent::class)
interface AccountDeletionModule {
    @Binds
    fun bindInterruptedDeletion(recovery: AccountDeletionRecovery): InterruptedDeletion
}
