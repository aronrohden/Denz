package dk.rohden.denz.navigation

import android.os.Bundle
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.navigation.NavBackStackEntry
import dk.rohden.denz.domain.records.RecordKey

/** This screen's view model store, with [key] as the arguments of a trend view model made in it. */
internal fun NavBackStackEntry.forTrend(key: RecordKey): ViewModelStoreOwner {
    val entry = this
    return object : ViewModelStoreOwner by entry, HasDefaultViewModelProviderFactory by entry {
        override val defaultViewModelCreationExtras: CreationExtras =
            MutableCreationExtras(entry.defaultViewModelCreationExtras).apply {
                set(
                    DEFAULT_ARGS_KEY,
                    Bundle().apply {
                        putString("exerciseId", key.exerciseId)
                        putString("optionId", key.optionId)
                    },
                )
            }
    }
}
