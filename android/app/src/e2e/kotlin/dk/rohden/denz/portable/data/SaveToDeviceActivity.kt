package dk.rohden.denz.portable.data

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Saves a shared file where the user picks. The emulator images have no share target that saves to the device without
 * an account, so the share journey brings its own.
 */
class SaveToDeviceActivity : ComponentActivity() {
    private val shared by lazy {
        checkNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
    }

    private val destination =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { target ->
            lifecycleScope.launch {
                if (target != null) withContext(Dispatchers.IO) { copyTo(target) }
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        lifecycleScope.launch { destination.launch(withContext(Dispatchers.IO) { fileName() }) }
    }

    private fun fileName(): String =
        checkNotNull(contentResolver.query(shared, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)).use {
            it.moveToFirst()
            it.getString(0)
        }

    private fun copyTo(target: Uri) {
        checkNotNull(contentResolver.openInputStream(shared)).use { input ->
            checkNotNull(contentResolver.openOutputStream(target)).use { input.copyTo(it) }
        }
    }
}
