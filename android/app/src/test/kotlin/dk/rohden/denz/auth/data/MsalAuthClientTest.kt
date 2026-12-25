package dk.rohden.denz.auth.data

import android.app.Activity
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import com.microsoft.identity.client.IAccount
import com.microsoft.identity.client.IAuthenticationResult
import com.microsoft.identity.client.ICurrentAccountResult
import com.microsoft.identity.client.ISingleAccountPublicClientApplication
import com.microsoft.identity.client.SignInParameters
import com.microsoft.identity.client.exception.MsalClientException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy
import kotlin.time.Duration.Companion.seconds

private const val LINKED = "linked"
private const val OTHER = "other"

/** The adapter over a stand-in that keeps and picks accounts as MSAL 8.7.1 does in single-account mode. */
@RunWith(RobolectricTestRunner::class)
class MsalAuthClientTest {
    private val msal = FakeMsal()
    private val client = MsalAuthClient(Dispatchers.Default) { msal.application }

    @Test
    fun anotherAccountSigningInToConfirmIsRemovedAndTheLinkedOneStaysCurrent() =
        test {
            client.signIn(Activity())
            msal.signsIn = OTHER

            val result = client.reauthenticate(Activity(), LINKED)

            assertThat(result.account.objectId).isEqualTo(OTHER)
            assertThat(msal.cached).containsExactly(LINKED)
            assertThat(msal.current).isEqualTo(LINKED)
        }

    @Test
    fun theSameAccountConfirmingStaysSignedIn() =
        test {
            client.signIn(Activity())

            client.reauthenticate(Activity(), LINKED)

            assertThat(msal.cached).containsExactly(LINKED)
        }

    @Test
    fun anotherAccountIsNotKeptWhenNoneWasCached() =
        test {
            msal.signsIn = OTHER

            client.reauthenticate(Activity(), LINKED)

            assertThat(msal.cached).containsExactly()
        }

    @Test
    fun signingOutRemovesTheCurrentAccountAndNotTheFirstCachedOne() =
        test {
            client.signIn(Activity())
            msal.cached += OTHER
            msal.current = OTHER

            client.signOut()

            assertThat(msal.cached).containsExactly(LINKED)
        }

    @Test
    fun signingOutWithoutACurrentAccountSucceeds() =
        test {
            client.signOut()

            assertThat(msal.cached).containsExactly()
        }

    @Test
    fun theAccountIsNotReadBetweenTheSignInAndTheRemoval() =
        test {
            client.signIn(Activity())
            msal.signsIn = OTHER
            msal.holdSignIn = CompletableDeferred()
            val confirmation = async { client.reauthenticate(Activity(), LINKED) }
            msal.pageOpened.await()
            val reads = msal.reads
            var read = false
            val reader =
                CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.UNDISPATCHED) {
                    client.currentAccount()
                    read = true
                }

            assertThat(read).isFalse()
            assertThat(msal.reads).isEqualTo(reads)
            msal.holdSignIn?.complete(Unit)
            confirmation.await()
            reader.join()
            assertThat(msal.current).isEqualTo(LINKED)
        }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(20.seconds) { block() } }
}

private class FakeMsal {
    /** The accounts with tokens on the device; reading picks the first, which here is the earliest. */
    val cached = mutableListOf<String>()

    /** The persisted current account, which signing out removes. */
    @Volatile
    var current: String? = null

    var signsIn = LINKED

    @Volatile
    var reads = 0
    var holdSignIn: CompletableDeferred<Unit>? = null
    val pageOpened = CompletableDeferred<Unit>()

    val application =
        fake<ISingleAccountPublicClientApplication> { method, arguments ->
            when (method) {
                "getCurrentAccount" -> read()
                "signIn", "signInAgain" -> openPage(arguments.single() as SignInParameters)
                "signOut" -> remove()
                else -> error("Unexpected MSAL call $method")
            }
        }

    private fun read(): ICurrentAccountResult {
        reads++
        current = cached.firstOrNull()
        val account = current?.let(::account)
        return fake { method, _ -> account.takeIf { method == "getCurrentAccount" } }
    }

    private fun openPage(parameters: SignInParameters) {
        val name = signsIn
        val finish = {
            if (name !in cached) cached += name
            current = name
            parameters.callback.onSuccess(
                fake<IAuthenticationResult> { method, _ ->
                    if (method == "getAccount") account(name) else "token"
                },
            )
        }
        val held = holdSignIn
        if (held == null) {
            finish()
        } else {
            held.invokeOnCompletion { finish() }
            pageOpened.complete(Unit)
        }
    }

    private fun remove(): Boolean {
        val removed =
            current ?: throw MsalClientException(MsalClientException.NO_CURRENT_ACCOUNT, "There is no account.")
        cached -= removed
        current = null
        return true
    }

    private fun account(name: String): IAccount =
        fake { method, _ ->
            when (method) {
                "getId" -> name
                "getUsername" -> "$name@example.com"
                else -> "fixture"
            }
        }

    private inline fun <reified T : Any> fake(crossinline answer: (String, List<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, arguments ->
            answer(method.name, arguments?.toList().orEmpty())
        } as T
}
