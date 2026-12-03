package sk.streamdeck.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
            val display = state.displayMode && state.user != null
            LaunchedEffect(display, state.pinScreen) { applyDisplayMode(display, display && state.pinScreen) }
            StreamDeckTheme(theme = state.theme, dynamicColor = state.dynamicColor) {
                AppRoot(vm, state, this)
            }
        }
    }

    /** Celá obrazovka (skryté systémové lišty) a voliteľne pripnutie obrazovky. */
    private fun applyDisplayMode(fullscreen: Boolean, pin: Boolean) {
        val ctrl = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            ctrl.show(WindowInsetsCompat.Type.systemBars())
        }
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pinned = am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        runCatching {
            if (pin && !pinned) startLockTask()
            if (!pin && pinned) stopLockTask()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // po dialógu / vysunutí líšt ich znovu skryť
        val s = vm.state.value
        if (hasFocus && s.displayMode && s.user != null) applyDisplayMode(true, s.pinScreen)
    }

    override fun onResume() {
        super.onResume()
        if (vm.state.value.user != null) vm.discover()
    }
}
