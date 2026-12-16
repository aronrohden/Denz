package dk.rohden.denz.designsystem

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

@Immutable
data class UndoPrompt(
    val id: Long,
    @StringRes val message: Int,
    val subject: String,
)
