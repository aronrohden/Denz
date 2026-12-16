package dk.rohden.denz.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

@Composable
fun DenzIconButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NameTooltip(name = label, modifier = modifier) {
        IconButton(onClick = onClick) {
            Icon(painter = painterResource(icon), contentDescription = label)
        }
    }
}
