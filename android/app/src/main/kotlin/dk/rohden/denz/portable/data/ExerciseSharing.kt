package dk.rohden.denz.portable.data

import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.portable.PortableJson
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

fun interface ExerciseShare {
    /** The `content` URI of the file that shares the exercise, or null when it cannot be shared. */
    suspend fun share(exerciseId: String): String?
}

class ExerciseSharing
    @Inject
    constructor(
        private val queue: LocalUserWriteQueue,
        private val handler: ExerciseUnitHandler,
        private val files: ShareFileStore,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : ExerciseShare {
        override suspend fun share(exerciseId: String): String? {
            // Takes its turn after the edits made before, so that they are in the file.
            val export = queue.submit { handler.export(exerciseId) } ?: return null
            val bytes = withContext(dispatcher) { PortableJson.encode(export.file) }
            return files.write(export.name, bytes)
        }
    }
