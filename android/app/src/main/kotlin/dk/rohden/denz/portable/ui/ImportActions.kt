package dk.rohden.denz.portable.ui

data class ImportActions(
    val onClose: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onOpen: (exerciseId: String) -> Unit = {},
    val onOpenGym: (gymId: String) -> Unit = {},
    val onOpenProgram: (programId: String) -> Unit = {},
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
)
