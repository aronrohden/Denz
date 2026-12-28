package dk.rohden.denz.programs.ui

/** What the New program sheet leads to. */
internal data class NewProgramCallbacks(
    val onFromCatalogue: () -> Unit = {},
    val onCopyMine: () -> Unit = {},
    val onImportFile: () -> Unit = {},
    val onStartBlank: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onOpenDefault: (String) -> Unit = {},
    val onStartDefault: (String) -> Unit = {},
    val onCopy: (String) -> Unit = {},
)
