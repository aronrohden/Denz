package dk.rohden.denz.profile.ui

import java.util.Locale

data class ProfileUiState(
    val displayName: String? = null,
    val avatarInitial: String? = null,
    val nameReady: Boolean = false,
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
