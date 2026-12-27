package dk.rohden.denz.gyms.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.gym.Plate
import java.util.Locale

@Immutable
data class GymEditorActions(
    val onNameChange: (String) -> Unit = {},
    val onSetDefault: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onEverythingAvailableChange: (Boolean) -> Unit = {},
    val onAvailableChange: (equipmentId: String, available: Boolean) -> Unit = { _, _ -> },
    val onDetailOpen: (equipmentId: String) -> Unit = {},
    val onDetailClose: () -> Unit = {},
    val onRangeChange: (from: String, to: String, step: String, Locale) -> Unit = { _, _, _, _ -> },
    val onBarWeightChange: (String, Locale) -> Unit = { _, _ -> },
    val onUseDefault: () -> Unit = {},
    val onPlatesUnlimitedChange: (Boolean) -> Unit = {},
    val onPlateSheetOpen: () -> Unit = {},
    val onPlateSheetClose: () -> Unit = {},
    val onPlateAdd: (weight: String, pairs: Int, Locale) -> Unit = { _, _, _ -> },
    val onPairsChange: (Plate, Int) -> Unit = { _, _ -> },
    val onPlateRemove: (Plate, label: String) -> Unit = { _, _ -> },
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
)
