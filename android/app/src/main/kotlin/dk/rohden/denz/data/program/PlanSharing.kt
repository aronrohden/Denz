package dk.rohden.denz.data.program

import android.content.Context
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.PortableValidator
import dk.rohden.denz.domain.portable.SharedPlan
import dk.rohden.denz.domain.portable.StoredExercise
import dk.rohden.denz.domain.portable.blocks
import dk.rohden.denz.domain.portable.planShareFile
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.portable.data.ShareFileStore
import dk.rohden.denz.portable.data.storedExercise
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject

fun interface PlanShare {
    /**
     * The `content` URI of the file that shares [itemId] of the program: the program itself, or one of its phases,
     * sessions or blocks. Null when it cannot be shared.
     */
    suspend fun share(
        programId: String,
        itemId: String,
    ): String?
}

/** A part of a plan as storage has it, and what to call its file. */
private class SharedSource(
    val name: String,
    val plan: SharedPlan,
    val exercises: Map<String, StoredExercise>,
)

class PlanSharing
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val queue: LocalUserWriteQueue,
        private val database: DenzDatabase,
        private val plans: PlanSource,
        private val users: LocalUserRepository,
        private val files: ShareFileStore,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : PlanShare {
        override suspend fun share(
            programId: String,
            itemId: String,
        ): String? {
            // Takes its turn after the edits made before, so that they are in the file.
            return queue.submit { read(programId, itemId) }?.let { source ->
                encoded(source)?.let { files.write(source.name, it, context.getString(R.string.plan_share_file_name)) }
            }
        }

        private suspend fun encoded(source: SharedSource): ByteArray? =
            withContext(dispatcher) {
                planShareFile(source.plan, source.exercises)
                    ?.takeIf { PortableValidator.validate(it) == null }
                    ?.let(PortableJson::encode)
                    ?.takeIf { it.size <= Limits.FILE_BYTES }
            }

        private suspend fun read(
            programId: String,
            itemId: String,
        ): SharedSource? {
            val (name, plan) = plans.observeTree(programId).first()?.let { part(it, itemId) } ?: return null
            val exercises =
                database.withTransaction {
                    plan.blocks
                        .map { it.exerciseId }
                        .distinct()
                        .mapNotNull { id -> database.storedExercise(id, withArchived = true)?.let { id to it } }
                        .toMap()
                }
            return SharedSource(name, plan, exercises)
        }

        private suspend fun part(
            program: Program,
            itemId: String,
        ): Pair<String, SharedPlan>? {
            if (itemId == program.id) {
                val credit = program.creditName ?: users.observe().first()?.displayName
                return program.name to SharedPlan.WholeProgram(program, credit)
            }
            val phase = program.phases.firstOrNull { it.id == itemId }
            val session = program.session(itemId)
            val block = program.block(itemId)
            return when {
                phase != null -> {
                    (phase.name ?: context.getString(R.string.import_type_routine)) to SharedPlan.OnePhase(phase)
                }

                session != null -> {
                    (session.name ?: context.getString(R.string.import_type_session)) to SharedPlan.OneSession(session)
                }

                block != null -> {
                    val name = block.exerciseName?.full ?: context.getString(R.string.import_type_exercise_block)
                    name to SharedPlan.OneBlock(block)
                }

                else -> {
                    null
                }
            }
        }
    }
