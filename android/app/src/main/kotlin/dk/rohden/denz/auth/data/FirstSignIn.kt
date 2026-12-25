package dk.rohden.denz.auth.data

import dagger.Lazy
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.WipeResult
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import javax.inject.Inject

private const val GONE = 410

/** What happens to an account that passed the passcode step: which data survives, and whether to ask. */
class FirstSignIn
    @Inject
    constructor(
        private val accountApi: Lazy<AccountApiFactory>,
        private val linkStore: AccountLinkStore,
        private val localDataDetector: LocalDataDetector,
        private val localDataWiper: LocalDataWiper,
        private val writeQueue: LocalUserWriteQueue,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        sealed interface Result {
            data class Linked(
                val account: AuthAccount,
            ) : Result

            data class Ask(
                val prompt: AccountState.Prompt,
            ) : Result

            data object CloudUnavailable : Result

            /** A delayed removal did not finish in time, so the local data cannot be checked yet. */
            data object RemovalPending : Result

            /** The Denz API answered for another account than the one that signed in. */
            data object AccountMismatch : Result

            /** The account is being deleted. */
            data object AccountGone : Result
        }

        suspend fun decide(signIn: AuthResult): Result {
            val account = signIn.account
            val api = withContext(ioDispatcher) { accountApi.get().create(signIn.accessToken) }
            var gone = false
            val (me, hasLocalData) =
                coroutineScope {
                    // In the write order, so that earlier changes count and data still to be removed does not.
                    val localData =
                        async {
                            withTimeoutOrNull(LocalDataWiper.REMOVAL_WAIT_MILLIS) {
                                writeQueue.submit { localDataDetector.hasLocalData() }
                            }
                        }
                    val me =
                        try {
                            api.getMe()
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (refusal: HttpException) {
                            gone = refusal.code() == GONE
                            null
                        } catch (_: Exception) {
                            null
                        }
                    me to localData.await()
                }
            return when {
                gone -> Result.AccountGone
                me == null -> Result.CloudUnavailable
                me.userId != account.objectId -> Result.AccountMismatch
                hasLocalData == null -> Result.RemovalPending
                else -> apply(account, me.hasCloudData, hasLocalData)
            }
        }

        suspend fun link(account: AuthAccount): Result {
            linkStore.save(account)
            return Result.Linked(account)
        }

        suspend fun replaceLocalData(
            account: AuthAccount,
            onlyIfNone: Boolean = false,
        ): Result {
            val result =
                localDataWiper.wipe(
                    // Checked again in the write order: the user may have changed something while signing in.
                    condition = { !onlyIfNone || !localDataDetector.hasLocalData() },
                ) { linkStore.writeLink(it, account) }
            return when (result) {
                WipeResult.REMOVED, WipeResult.INCOMPLETE -> Result.Linked(account)
                WipeResult.CONDITION_NOT_MET -> Result.Ask(AccountState.Prompt.CloudOrStay)
            }
        }

        private suspend fun apply(
            account: AuthAccount,
            hasCloudData: Boolean,
            hasLocalData: Boolean,
        ): Result {
            val previous = linkStore.previousAccountId()
            return when (FirstSignInRules.decide(previous, account.objectId, hasCloudData, hasLocalData)) {
                FirstSignInOutcome.LinkKeepLocal -> link(account)
                FirstSignInOutcome.LinkReplaceLocal -> replaceLocalData(account, onlyIfNone = true)
                FirstSignInOutcome.AskCloudOrStay -> Result.Ask(AccountState.Prompt.CloudOrStay)
                FirstSignInOutcome.AskUseOtherAccountData -> Result.Ask(AccountState.Prompt.UseOtherAccountData)
            }
        }
    }
