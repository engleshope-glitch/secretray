package com.galaxycleaner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.galaxycleaner.ui.CleanerApp
import com.galaxycleaner.ui.theme.GalaxyCleanerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GalaxyCleanerTheme {
                CleanerApp()
            }
        }
    }
}
