package fr.perso.debitsdoubsloue

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import fr.perso.debitsdoubsloue.ui.home.HomeScreen
import fr.perso.debitsdoubsloue.ui.theme.DebitsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DebitsTheme {
                HomeScreen()
            }
        }
    }
}
