package dk.rohden.denz.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import dk.rohden.denz.designsystem.theme.DenzSemanticColors
import dk.rohden.denz.designsystem.theme.DenzTheme

@Composable
fun StatusIcon(
    meaning: FitnessMeaning,
    @DrawableRes icon: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = DenzTheme.semanticColors.colorFor(meaning),
    )
}

private fun DenzSemanticColors.colorFor(meaning: FitnessMeaning) =
    when (meaning) {
        FitnessMeaning.PersonalRecord -> personalRecord
        FitnessMeaning.GoalAchieved -> goalAchieved
        FitnessMeaning.Missed -> missed
        FitnessMeaning.ProgressOnTrack -> progressFill
    }
