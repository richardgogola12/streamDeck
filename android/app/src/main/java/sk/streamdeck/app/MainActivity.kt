package sk.streamdeck.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sk.streamdeck.app.ui.AppRoot
import sk.streamdeck.app.ui.theme.StreamDeckTheme

class MainActivity : AppCompatActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.user != null) {
                if (state.user != null && vm.prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            StreamDeckTheme(theme = state.theme, dynamicColor = state.dynamicColor) {
                AppRoot(vm, state, this)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (vm.state.value.user != null) vm.discover()
    }
}
