package com.prewarm.watch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.wear.compose.material.MaterialTheme
import com.prewarm.watch.ui.PrewarmScreen
import com.prewarm.watch.ui.PrewarmViewModel
import com.prewarm.watch.ui.SettingsScreen

class MainActivity : ComponentActivity() {

    private val viewModel: PrewarmViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                val uiState by viewModel.uiState.collectAsState()
                var showSettings by remember { mutableStateOf(false) }

                if (showSettings) {
                    SettingsScreen(
                        config = uiState.config,
                        onSave = { url, token, hmac ->
                            viewModel.saveConfig(url, token, hmac)
                            showSettings = false
                        },
                        onBack = { showSettings = false }
                    )
                } else {
                    PrewarmScreen(
                        uiState = uiState,
                        onTrigger = viewModel::trigger,
                        onOpenSettings = { showSettings = true }
                    )
                }
            }
        }
    }
}
