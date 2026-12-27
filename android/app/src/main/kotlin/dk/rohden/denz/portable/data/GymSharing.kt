package dk.rohden.denz.portable.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.GymUnitHandler
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.portable.PortableJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

fun interface GymShare {
    /** The `content` URI of the file that shares the gym, or null when it cannot be shared. */
    suspend fun share(gymId: String): String?
}

class GymSharing
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val queue: LocalUserWriteQueue,
        private val handler: GymUnitHandler,
        private val files: ShareFileStore,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : GymShare {
        override suspend fun share(gymId: String): String? {
            // Takes its turn after the edits made before, so that they are in the file.
            val export = queue.submit { handler.export(gymId) } ?: return null
            val bytes = withContext(dispatcher) { PortableJson.encode(export.file) }
            return files.write(export.name, bytes, context.getString(R.string.gym_share_file_name))
        }
    }
