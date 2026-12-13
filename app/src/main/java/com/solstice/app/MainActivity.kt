package com.solstice.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.solstice.app.ui.SolsticeApp
import com.solstice.app.viewmodel.SolsticeViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: SolsticeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingMoodShareIntent(intent)
        setContent {
            SolsticeApp(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingMoodShareIntent(intent)
    }

    private fun handleIncomingMoodShareIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_incoming_call", false) == true) {
            viewModel.triggerIncomingVideoCall()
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
