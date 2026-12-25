package dk.rohden.denz.testing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.account.data.AccountDeletionApiFactory
import dk.rohden.denz.account.data.AccountDeletionRepository
import dk.rohden.denz.account.data.AccountDeletionWorker
import dk.rohden.denz.account.data.AccountGoneHandler
import dk.rohden.denz.account.data.AccountLocalFinisher
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.api.AccountDeletionApi
import dk.rohden.denz.data.api.model.AccountDeletionRequest
import dk.rohden.denz.data.api.model.AccountDeletionResponse
import dk.rohden.denz.sync.data.SyncScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList

/** The real deletion over the fixture's account and storage. */
internal fun AccountFixture.deletion() =
    AccountDeletionRepository(
        ApplicationProvider.getApplicationContext(),
        dataStore,
        repository,
        SyncScheduler(ApplicationProvider.getApplicationContext()),
        network,
        scope,
    )

/** The real local end of a deletion. */
internal fun AccountFixture.finisher() =
    AccountLocalFinisher(
        dataStore,
        repository,
        database,
        wiper,
        AccountLinkStore(dataStore, BuildConfig.TENANT_ID, Clock.systemUTC()),
    )

internal fun AccountFixture.goneHandler() =
    AccountGoneHandler(
        dataStore,
        repository,
        SyncScheduler(ApplicationProvider.getApplicationContext()),
        finisher(),
        queue,
        deletion(),
        scope,
    )

internal fun deletionResponse(status: String = "completed") =
    AccountDeletionResponse(status = status, identity = "pending")

internal fun httpError(code: Int) = HttpException(Response.error<Unit>(code, "".toResponseBody()))

/** The deletion operation of the backend; [answer] is what the next call gets. */
internal class FakeDeletionApi : AccountDeletionApiFactory {
    var answer: suspend () -> AccountDeletionResponse = { deletionResponse() }

    /** The account and the confirmation of each call. */
    val requests = CopyOnWriteArrayList<Pair<String, String>>()

    override fun create(accountId: String): AccountDeletionApi =
        object : AccountDeletionApi {
            override suspend fun deleteAccount(
                accountDeletionRequest: AccountDeletionRequest,
            ): AccountDeletionResponse {
                requests += accountId to accountDeletionRequest.confirm
                return answer()
            }
        }
}

internal fun AccountFixture.deletionWorker(
    appContext: Context,
    parameters: WorkerParameters,
    api: AccountDeletionApiFactory,
) = AccountDeletionWorker(
    appContext,
    parameters,
    dataStore,
    AccountLinkStore(dataStore, BuildConfig.TENANT_ID, Clock.systemUTC()),
    repository,
    api,
    finisher(),
    queue,
)

/** One run of the worker, outside WorkManager, so that cancelling the caller is the death of its process. */
internal suspend fun AccountFixture.runDeletionWorker(api: AccountDeletionApiFactory): ListenableWorker.Result =
    TestListenableWorkerBuilder<AccountDeletionWorker>(ApplicationProvider.getApplicationContext<Context>())
        .setWorkerFactory(
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = deletionWorker(appContext, workerParameters, api)
            },
        ).build()
        .doWork()

/** Through the real sign-in, to an account without cloud data on a device without local data. */
internal fun AccountFixture.signInToDelete() {
    repository.signIn(activity)
    runBlocking { repository.state.first { it is AccountState.SignedIn } }
}
