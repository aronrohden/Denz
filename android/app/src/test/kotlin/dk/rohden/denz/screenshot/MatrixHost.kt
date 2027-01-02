package dk.rohden.denz.screenshot

import androidx.compose.runtime.Composable
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme

@Composable
fun MatrixHost(content: @Composable () -> Unit) {
    DenzTheme { ProvideRegionalSettings(content) }
}
