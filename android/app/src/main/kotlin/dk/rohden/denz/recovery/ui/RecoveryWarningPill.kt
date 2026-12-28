package dk.rohden.denz.recovery.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.StatusPill

@Composable
fun RecoveryWarningPill(
    model: RecoveryPillModel,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    onMoveDay: ((RecoveryPillModel) -> Unit)? = null,
    onSwapExercise: (() -> Unit)? = null,
    onChangeRecovery: ((String) -> Unit)? = null,
) {
    val label = stringResource(R.string.recovery_warning_label)
    val pillText =
        if (model.furtherGroups == 0) {
            stringResource(R.string.recovery_pill_text, model.muscleName, model.elapsedHours, model.requiredHours)
        } else {
            stringResource(
                R.string.recovery_pill_text_more,
                model.muscleName,
                model.elapsedHours,
                model.requiredHours,
                model.furtherGroups,
            )
        }
    val description =
        if (model.furtherGroups == 0) {
            pluralStringResource(
                R.plurals.recovery_warning_description,
                model.requiredHours,
                model.muscleName,
                model.elapsedHours,
                model.requiredHours,
            )
        } else {
            pluralStringResource(
                R.plurals.recovery_warning_description_more,
                model.requiredHours,
                model.muscleName,
                model.elapsedHours,
                model.requiredHours,
                model.furtherGroups,
            )
        }
    val detail =
        recoveryDetailContent(
            model = model,
            readOnly = readOnly,
            onMoveDay = onMoveDay?.let { { it(model) } },
            onSwapExercise = onSwapExercise,
            onChangeRecovery = onChangeRecovery,
        )
    StatusPill(
        meaning = FitnessMeaning.Missed,
        icon = DenzIcons.Warning,
        name = label,
        detail = detail.detail,
        modifier = modifier,
        text = pillText,
        description = description,
        detailForceSheet = detail.forceSheet,
        maxTooltipActions = 3,
    )
}
