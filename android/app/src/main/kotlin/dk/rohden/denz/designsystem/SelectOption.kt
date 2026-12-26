package dk.rohden.denz.designsystem

import androidx.compose.runtime.Immutable

@Immutable
data class SelectOption(
    val id: String,
    val label: String,
)
