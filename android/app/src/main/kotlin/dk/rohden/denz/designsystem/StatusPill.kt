package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.theme.PillShape

@Composable
fun StatusPill(
    meaning: FitnessMeaning,
    icon: DenzIcons,
    name: String,
    detail: PillDetail,
    modifier: Modifier = Modifier,
    text: String? = null,
    description: String = name,
    onClick: (() -> Unit)? = null,
    detailForceSheet: Boolean = false,
    maxTooltipActions: Int = 2,
) {
    var detailVisible by remember { mutableStateOf(false) }
    DetailPopup(
        detail = detail,
        visible = detailVisible,
        onDismiss = { detailVisible = false },
        modifier = modifier,
        forceSheet = detailForceSheet,
        maxTooltipActions = maxTooltipActions,
    ) {
        NameTooltip(name) {
            Surface(
                onClick = { onClick?.invoke() ?: run { detailVisible = true } },
                modifier = Modifier.minimumInteractiveComponentSize().semantics { role = Role.Button },
                shape = PillShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusIcon(meaning, icon.drawable, description, Modifier.size(18.dp))
                    text?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}
