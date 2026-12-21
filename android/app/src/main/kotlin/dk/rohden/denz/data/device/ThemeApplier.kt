package dk.rohden.denz.data.device

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemeApplier internal constructor(
    private val devicePreferencesRepository: DevicePreferencesRepository,
    private val applicationScope: CoroutineScope,
    private val setApplicationNightMode: (Int) -> Unit,
    private val applicationUiMode: () -> Int = { Configuration.UI_MODE_NIGHT_NO },
    private val systemUiMode: () -> Int = { Configuration.UI_MODE_NIGHT_NO },
    private val themeWriteQueue: ThemeWriteQueue = ThemeWriteQueue(applicationScope),
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        devicePreferencesRepository: DevicePreferencesRepository,
        @ApplicationScope applicationScope: CoroutineScope,
        themeWriteQueue: ThemeWriteQueue,
    ) : this(
        devicePreferencesRepository = devicePreferencesRepository,
        applicationScope = applicationScope,
        setApplicationNightMode = { mode ->
            checkNotNull(context.getSystemService(UiModeManager::class.java)).setApplicationNightMode(mode)
        },
        applicationUiMode = { context.resources.configuration.uiMode },
        systemUiMode = { Resources.getSystem().configuration.uiMode },
        themeWriteQueue = themeWriteQueue,
    )

    private val mutableAppliedTheme = MutableStateFlow<ThemePreference?>(null)
    val appliedTheme: StateFlow<ThemePreference?> = mutableAppliedTheme.asStateFlow()

    fun start() {
        applicationScope.launch {
            val theme = devicePreferencesRepository.observe().first().theme
            themeWriteQueue.initializeCompletedTheme(theme)
            themeWriteQueue.enqueue { apply(theme) }
        }
    }

    fun apply(theme: ThemePreference) {
        setApplicationNightMode(platformNightMode(theme))
        mutableAppliedTheme.value = theme
    }

    suspend fun applyAndAwaitConfiguration(theme: ThemePreference) {
        apply(theme)
        val configurationMatched =
            withTimeoutOrNull(INTERACTIVE_CONFIGURATION_TIMEOUT_MILLIS) {
                while (!isReadyForConfiguration(applicationUiMode(), systemUiMode())) {
                    delay(CONFIGURATION_POLL_INTERVAL_MILLIS)
                }
            }
        checkNotNull(configurationMatched) {
            "Application configuration did not match $theme within $INTERACTIVE_CONFIGURATION_TIMEOUT_MILLIS ms"
        }
    }

    fun isReadyForConfiguration(
        applicationUiMode: Int,
        systemUiMode: Int,
    ): Boolean {
        val theme = appliedTheme.value ?: return false
        val applicationNightMode = applicationUiMode and Configuration.UI_MODE_NIGHT_MASK
        val systemNightMode = systemUiMode and Configuration.UI_MODE_NIGHT_MASK
        return when (theme) {
            ThemePreference.SYSTEM -> applicationNightMode == systemNightMode
            ThemePreference.LIGHT -> applicationNightMode == Configuration.UI_MODE_NIGHT_NO
            ThemePreference.DARK -> applicationNightMode == Configuration.UI_MODE_NIGHT_YES
        }
    }

    companion object {
        private const val CONFIGURATION_POLL_INTERVAL_MILLIS = 16L

        // Allow for slow configuration delivery without holding up later selections indefinitely.
        private const val INTERACTIVE_CONFIGURATION_TIMEOUT_MILLIS = 2_000L

        fun platformNightMode(theme: ThemePreference): Int =
            when (theme) {
                ThemePreference.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemePreference.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemePreference.DARK -> UiModeManager.MODE_NIGHT_YES
            }
    }
}
