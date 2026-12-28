package dk.rohden.denz.designsystem

data class PreferenceChoiceOption<T>(
    val value: T,
    val label: String,
    val supportingText: String? = null,
)
