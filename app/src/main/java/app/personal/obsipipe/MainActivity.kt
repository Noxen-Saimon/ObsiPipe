package app.personal.obsipipe

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.personal.obsipipe.ui.navigation.ObsiPipeRoot
import app.personal.obsipipe.ui.screens.buildPipParams
import app.personal.obsipipe.ui.state.MainViewModel
import app.personal.obsipipe.ui.theme.ObsiPipeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var isInPipMode by mutableStateOf(false)
    private var isFullscreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            ObsiPipeTheme(amoledDark = settings.amoledDark) {
                ObsiPipeRoot(
                    viewModel = viewModel,
                    isInPipMode = isInPipMode,
                    isFullscreen = isFullscreen,
                    onToggleFullscreen = { enable -> setFullscreenMode(enable) },
                    onEnterPip = { enterPipIfSupported() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        if (isInPictureInPictureMode && isFullscreen) {
            setFullscreenMode(false)
        }
    }

    private fun setFullscreenMode(enable: Boolean) {
        isFullscreen = enable
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enable) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun enterPipIfSupported() {
        if (isFullscreen) {
            setFullscreenMode(false)
        }
        runCatching {
            enterPictureInPictureMode(buildPipParams())
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val candidateUrl = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        }?.trim() ?: return

        if (candidateUrl.contains("youtube.com") || candidateUrl.contains("youtu.be")) {
            viewModel.openExternalUrl(candidateUrl)
        }
    }
}
