package io.github.sobakah.jewelcase.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.sobakah.jewelcase.mobile.ui.JewelcaseApp
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            JewelcaseTheme {
                JewelcaseApp()
            }
        }
    }
}
