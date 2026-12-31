package dk.rohden.denz.di

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier

/** The lifecycle of the app as a whole, which starts when it comes to the front. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ProcessLifecycle

@Module
@InstallIn(SingletonComponent::class)
object LifecycleModule {
    @Provides
    @ProcessLifecycle
    fun provideProcessLifecycle(): Lifecycle = ProcessLifecycleOwner.get().lifecycle
}
