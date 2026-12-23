package dk.rohden.denz.designsystem

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

@Immutable
data class MessagePrompt(
    val id: Long,
    @StringRes val message: Int,
    @StringRes val action: Int? = null,
)
