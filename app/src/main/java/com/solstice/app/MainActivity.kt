package com.solstice.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.solstice.app.service.AriaWakeUpWorker
import com.solstice.app.ui.SolsticeApp
import com.solstice.app.viewmodel.AriaVideoCallMode
import com.solstice.app.viewmodel.SolsticeViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: SolsticeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestHighestRefreshRate()
        if (isCallLaunchIntent(intent)) {
            applyLockScreenCallWindowFlags(showWhenLocked = true, keepScreenOn = true)
        }
        handleIncomingMoodShareIntent(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.videoCallMode.collect { mode ->
                    val inCall = mode != AriaVideoCallMode.NONE
                    applyLockScreenCallWindowFlags(
                        showWhenLocked = inCall,
                        keepScreenOn = mode == AriaVideoCallMode.INCOMING_RINGING
                    )
                }
            }
        }

        setContent {
            SolsticeApp(viewModel = viewModel)
        }
    }

    /**
     * Unlocks 120Hz / 144Hz high-refresh-rate rendering on supported displays by preferring
     * the highest refresh rate Display.Mode that matches the current physical resolution.
     */
    private fun requestHighestRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return
            val currentMode = activeDisplay.mode
            val bestMode = activeDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
            if (bestMode != null && bestMode.refreshRate > currentMode.refreshRate) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = bestMode.modeId
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isCallLaunchIntent(intent)) {
            applyLockScreenCallWindowFlags(showWhenLocked = true, keepScreenOn = true)
        }
        handleIncomingMoodShareIntent(intent)
    }

    private fun isCallLaunchIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.getBooleanExtra("open_incoming_call", false) ||
            intent.getBooleanExtra("open_incoming_call_answer", false) ||
            intent.getBooleanExtra("open_active_call", false)
    }

    /**
     * Allows incoming & active Aria calls to wake the screen and stay interactive directly
     * over the lock screen, while automatically restoring normal lock-screen privacy once
     * the call ends.
     */
    private fun applyLockScreenCallWindowFlags(showWhenLocked: Boolean, keepScreenOn: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(showWhenLocked)
            setTurnScreenOn(showWhenLocked)
        } else {
            @Suppress("DEPRECATION")
            if (showWhenLocked) {
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
            } else {
                window.clearFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                )
            }
        }
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun handleIncomingMoodShareIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_incoming_call_answer", false) == true) {
            AriaWakeUpWorker.cancelWakeUpNotification(this)
            viewModel.acceptIncomingVideoCall()
            return
        }
        if (intent?.getBooleanExtra("decline_incoming_call", false) == true) {
            AriaWakeUpWorker.cancelWakeUpNotification(this)
            viewModel.declineIncomingVideoCall()
            return
        }
        if (intent?.getBooleanExtra("open_incoming_call", false) == true) {
            AriaWakeUpWorker.cancelWakeUpNotification(this)
            viewModel.triggerIncomingVideoCall()
            return
        }
        if (intent?.getBooleanExtra("open_active_call", false) == true) {
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (streamUri != null) {
            viewModel.importMoodDiaryUri(streamUri)
            return
        }
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!sharedText.isNullOrBlank()) {
            viewModel.importSharedMoodText(sharedText)
        }
    }
}
