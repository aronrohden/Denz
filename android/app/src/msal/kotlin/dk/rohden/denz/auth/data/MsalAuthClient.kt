package dk.rohden.denz.auth.data

import android.app.Activity
import android.content.Context
import android.util.Log
import com.microsoft.identity.client.AcquireTokenSilentParameters
import com.microsoft.identity.client.AuthenticationCallback
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.Logger
import com.microsoft.identity.client.Prompt
import com.microsoft.identity.client.PublicClientApplication
import com.microsoft.identity.client.SignInParameters
import com.microsoft.identity.client.exception.MsalClientException
import com.microsoft.identity.client.exception.MsalException
import com.microsoft.identity.client.exception.MsalUiRequiredException
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.BuildConfig
import dk.rohden.denz.R
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val LOG_TAG = "Msal"
private val networkErrorCodes =
    setOf(
        MsalClientException.IO_ERROR,
        MsalClientException.DEVICE_NETWORK_NOT_AVAILABLE,
        "request_timeout",
        "service_not_available",
    )

/** MSAL's messages reach logcat only in debug builds, and never when they contain personal data. */
internal fun forwardsMsalLog(
    debugBuild: Boolean,
    containsPii: Boolean,
): Boolean = debugBuild && !containsPii

/** Thin adapter over MSAL in single-account mode. MSAL starts on the first call, never with the app. */
@Singleton
class MsalAuthClient
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : AuthClient {
        private val mutex = Mutex()
        private var application: ISingleAccountPublicClientApplication? = null

        override suspend fun currentAccount(): AuthAccount? = msal { it.account()?.toAuthAccount() }

        override suspend fun signIn(
            activity: Activity,
            loginHint: String?,
        ): AuthResult =
            msal { application ->
                // Single-account mode refuses to sign in while an account is cached.
                if (application.account() != null) application.signOut()
                signInPage(activity, loginHint) { application.signIn(it) }
            }

        override suspend fun reauthenticate(
            activity: Activity,
            loginHint: String?,
        ): AuthResult =
            msal { application ->
                // signInAgain keeps the cached account and takes its login hint from it.
                val cached = application.account() != null
                signInPage(activity, loginHint) {
                    if (cached) application.signInAgain(it) else application.signIn(it)
                }
            }

        private suspend fun signInPage(
            activity: Activity,
            loginHint: String?,
            open: (SignInParameters) -> Unit,
        ): AuthResult =
            suspendCancellableCoroutine { continuation ->
                open(
                    SignInParameters
                        .builder()
                        .withActivity(activity)
                        .withLoginHint(loginHint)
                        .withScopes(listOf(BuildConfig.API_SCOPE))
                        .withPrompt(Prompt.LOGIN)
                        .withCallback(
                            object : AuthenticationCallback {
                                override fun onSuccess(authenticationResult: IAuthenticationResult) {
                                    continuation.resume(authenticationResult.toAuthResult())
                                }

                                override fun onError(exception: MsalException) {
                                    continuation.resumeWithException(exception.toAuthException())
                                }

                                override fun onCancel() {
                                    continuation.resumeWithException(AuthException.Cancelled())
                                }
                            },
                        ).build(),
                )
            }

        override suspend fun acquireTokenSilent(forceRefresh: Boolean): AuthResult =
            msal { application ->
                val account = application.account() ?: throw AuthException.UiRequired()
                application
                    .acquireTokenSilent(
                        AcquireTokenSilentParameters
                            .Builder()
                            .withScopes(listOf(BuildConfig.API_SCOPE))
                            .forAccount(account)
                            .fromAuthority(account.authority)
                            .forceRefresh(forceRefresh)
                            .build(),
                    ).toAuthResult()
            }

        override suspend fun signOut() {
            msal { application -> if (application.account() != null) application.signOut() }
        }

        private suspend fun <T> msal(block: suspend (ISingleAccountPublicClientApplication) -> T): T =
            withContext(ioDispatcher) {
                try {
                    block(application())
                } catch (exception: MsalException) {
                    throw exception.toAuthException()
                }
            }

        private suspend fun application(): ISingleAccountPublicClientApplication =
            mutex.withLock {
                application ?: run {
                    configureLogging()
                    PublicClientApplication
                        .createSingleAccountPublicClientApplication(context, R.raw.msal_config)
                        .also { application = it }
                }
            }

        private fun configureLogging() {
            Logger.getInstance().setEnableLogcatLog(false)
            Logger.getInstance().setEnablePII(false)
            Logger.getInstance().removeExternalLogger()
            Logger.getInstance().setExternalLogger { _, _, message, containsPii ->
                if (forwardsMsalLog(BuildConfig.DEBUG, containsPii)) Log.e(LOG_TAG, message.orEmpty())
            }
        }

        private fun ISingleAccountPublicClientApplication.account(): IAccount? = currentAccount.currentAccount
    }

private fun IAccount.toAuthAccount(): AuthAccount =
    // The username of an email account is its address; MSAL fills in a sentence when the token has none.
    AuthAccount(objectId = id, tenantId = tenantId, username = username.takeIf { '@' in it })

private fun IAuthenticationResult.toAuthResult(): AuthResult = AuthResult(account.toAuthAccount(), accessToken)

private fun MsalException.toAuthException(): AuthException =
    when {
        this is MsalUiRequiredException || errorCode == MsalClientException.NO_CURRENT_ACCOUNT -> {
            AuthException.UiRequired()
        }

        errorCode in networkErrorCodes -> {
            AuthException.Network()
        }

        else -> {
            AuthException.Failed()
        }
    }
