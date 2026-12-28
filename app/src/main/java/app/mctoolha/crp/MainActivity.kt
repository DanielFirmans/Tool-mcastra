package app.mctoolha.crp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mctoolha.crp.ui.MainScreen
import app.mctoolha.crp.ui.theme.ToolMcastraTheme
import app.mctoolha.crp.viewmodel.MapViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MapViewModel = viewModel()
            val prefs by vm.preferences.collectAsState()
            ToolMcastraTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor
            ) {
                MainScreen(vm = vm)
            }
        }
    }
}
