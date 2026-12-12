package ai.kubedroid.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import ai.kubedroid.core.data.SettingsDefaults
import ai.kubedroid.core.design.theme.KubeDroidTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // P0-1 (device report): edge-to-edge with TRANSPARENT dark bars —
        // the app draws behind the system bars and AppRoot pads the status
        // bar exactly once, so nothing ever renders under the clock.
        enableEdgeToEdge(
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val graph = (application as KubeDroidApp).graph
        setContent {
            val settings by graph.settings.settings.collectAsState(
                initial = SettingsDefaults.defaultSettings(),
            )
            KubeDroidTheme(
                oledDark = settings.oledDark,
                dynamicColor = settings.dynamicColor,
            ) {
                AppRoot(graph = graph, settings = settings)
            }
        }
    }
}
