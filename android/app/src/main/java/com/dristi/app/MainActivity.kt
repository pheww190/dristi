package com.dristi.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.dristi.app.ui.nav.DristiNavHost
import com.dristi.app.ui.theme.DristiTheme
import com.dristi.app.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var themeMode by rememberSaveable { mutableStateOf(ThemeMode.DARK) }
            DristiTheme(themeMode = themeMode) {
                DristiNavHost(
                    themeMode = themeMode,
                    onCycleTheme = { themeMode = themeMode.next() },
                )
            }
        }
    }
}
