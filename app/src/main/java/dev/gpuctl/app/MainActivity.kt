package dev.gpuctl.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.gpuctl.app.ui.AppTheme
import dev.gpuctl.app.ui.settings.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as GpuCtlApp).container.repository
        setContent {
            AppTheme {
                SettingsScreen(repository)
            }
        }
    }
}
