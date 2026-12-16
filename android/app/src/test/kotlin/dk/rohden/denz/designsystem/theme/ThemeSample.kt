package dk.rohden.denz.designsystem.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ThemeSample(modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("Headline in Fraunces", style = MaterialTheme.typography.headlineMedium)
            Text("Body text in Inter", style = MaterialTheme.typography.bodyLarge)
            Text("111.1\n888.8", style = MaterialTheme.typography.titleMedium.withTabularFigures())
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth().height(72.dp)) { Text("Card, medium corners", Modifier.padding(16.dp)) }
            Spacer(Modifier.height(12.dp))
            Button(onClick = {}) { Text("Pill button") }
            Spacer(Modifier.height(12.dp))
            Row {
                listOf(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.colorScheme.secondary,
                    MaterialTheme.colorScheme.tertiary,
                    MaterialTheme.colorScheme.error,
                ).forEach { Spacer(Modifier.width(48.dp).height(48.dp).background(it)) }
            }
        }
    }
}
