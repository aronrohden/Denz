package dk.rohden.denz.notifications.reminders

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.sync.data.AfterSync

/** A sync can change the schedule in a process where [ReminderScheduler] still waits for a frame. */
@Module
@InstallIn(SingletonComponent::class)
interface ReminderSyncModule {
    @Binds
    fun afterSync(scheduler: ReminderScheduler): AfterSync
}
