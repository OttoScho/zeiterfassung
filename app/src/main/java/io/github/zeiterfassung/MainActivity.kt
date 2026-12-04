package io.github.zeiterfassung

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.zeiterfassung.ui.MainScreen
import io.github.zeiterfassung.ui.ZeiterfassungTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ZeiterfassungTheme {
                MainScreen()
            }
        }
    }
}
