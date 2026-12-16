package dk.rohden.denz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.DenzApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { DenzTheme { DenzApp() } }
    }
}
