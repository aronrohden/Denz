package dk.rohden.denz

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.progress.WorkoutAggregateStore
import dk.rohden.denz.data.schedule.RunBackfill
import dk.rohden.denz.data.schedule.RunCompletionWatcher
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.user.LocalUserInitializer
import dk.rohden.denz.data.workout.AutoFinishSupervisor
import dk.rohden.denz.designsystem.bodymap.warmBodyMap
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.notifications.CooldownFinishedRenderer
import dk.rohden.denz.notifications.NotificationStartup
import dk.rohden.denz.notifications.pinned.PinnedSessionPublisher
import dk.rohden.denz.notifications.reminders.ReminderScheduler
import dk.rohden.denz.portable.data.DefaultContentImporter
import dk.rohden.denz.portable.data.ImportCache
import dk.rohden.denz.portable.data.ShareFileStore
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.SyncTriggers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class DenzApplication :
    Application(),
    Configuration.Provider {
    @Inject
    lateinit var localUserInitializer: LocalUserInitializer

    @Inject
    lateinit var defaultContentImporter: DefaultContentImporter

    @Inject
    lateinit var shareFileStore: ShareFileStore

    @Inject
    lateinit var importCache: ImportCache

    @Inject
    lateinit var themeApplier: ThemeApplier

    @Inject
    lateinit var devicePreferencesRepository: DevicePreferencesRepository

    // Reads the stored account link early, so Profile shows it in its first frame. It starts no sign-in work.
    @Inject
    lateinit var accountRepository: AccountRepository

    @Inject
    lateinit var syncTriggers: SyncTriggers

    @Inject
    lateinit var runBackfill: RunBackfill

    @Inject
    lateinit var runCompletionWatcher: RunCompletionWatcher

    @Inject
    lateinit var autoFinishSupervisor: AutoFinishSupervisor

    @Inject
    lateinit var restTimerController: RestTimerController

    @Inject
    lateinit var notificationStartup: NotificationStartup

    @Inject
    lateinit var cooldownFinished: CooldownFinishedRenderer

    @Inject
    lateinit var pinnedSession: PinnedSessionPublisher

    @Inject
    lateinit var reminderScheduler: ReminderScheduler

    @Inject
    lateinit var firstFrame: FirstFrame

    @Inject
    lateinit var workoutAggregates: WorkoutAggregateStore

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    // WorkManager is initialised when sync first uses it, not at app start.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        installStrictMode()
        themeApplier.start()
        localUserInitializer.initialize()
        defaultContentImporter.start()
        syncTriggers.start()
        runBackfill.start()
        runCompletionWatcher.start()
        autoFinishSupervisor.start()
        restTimerController.start()
        cooldownFinished.start()
        notificationStartup.start()
        pinnedSession.start()
        reminderScheduler.start()
        shareFileStore.start()
        importCache.start()
        applicationScope.launch(Dispatchers.Default) {
            firstFrame.await()
            warmBodyMap()
            workoutAggregates.warmUp()
        }
    }

    // Android never calls this on a device. Robolectric does after each test, where work left running keeps the
    // finished application in memory.
    override fun onTerminate() {
        applicationScope.cancel()
        super.onTerminate()
    }
}
