package dk.rohden.denz.designsystem

data class PillSpec(
    val meaning: FitnessMeaning,
    val icon: DenzIcons,
    val name: String,
    val detail: PillDetail,
    val text: String? = null,
    val description: String = name,
    val onClick: (() -> Unit)? = null,
)
