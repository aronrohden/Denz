package dk.rohden.denz.designsystem

import androidx.compose.runtime.Immutable

/** [supportingText] can say why the option cannot be picked. */
@Immutable
data class PickerOption(
    val option: SelectOption,
    val enabled: Boolean = true,
    val supportingText: String? = null,
)
