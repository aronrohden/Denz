package dk.rohden.denz.profile.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.ui.SignOutChoice
import java.util.Locale

@Immutable
data class ProfileUiState(
    val displayName: String? = null,
    val avatarInitial: String? = null,
    val nameReady: Boolean = false,
    val account: AccountState = AccountState.Loading,
    val message: AccountState.Message? = null,
    val signOut: SignOutChoice? = null,
)

internal fun avatarInitial(
    displayName: String?,
    locale: Locale,
): String? {
    val firstCodePoint = displayName?.takeIf { it.isNotEmpty() }?.codePointAt(0)
    if (firstCodePoint == null || !Character.isLetter(firstCodePoint)) return null
    val upperCased = String(Character.toChars(firstCodePoint)).uppercase(locale)
    return upperCased.substring(0, upperCased.offsetByCodePoints(0, 1))
}
