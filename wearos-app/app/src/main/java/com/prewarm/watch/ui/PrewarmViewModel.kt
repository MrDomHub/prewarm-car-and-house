package com.prewarm.watch.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.prewarm.watch.data.PrewarmAction
import com.prewarm.watch.data.PrewarmApiClient
import com.prewarm.watch.data.PrewarmConfig
import com.prewarm.watch.data.PrewarmResult
import com.prewarm.watch.data.SecureConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UiStatus {
    data object Idle : UiStatus
    data class Loading(val action: PrewarmAction) : UiStatus
    data class Confirmed(val message: String) : UiStatus
    data class SentUnconfirmed(val message: String) : UiStatus
    data class Error(val message: String) : UiStatus
}

data class PrewarmUiState(
    val config: PrewarmConfig,
    val status: UiStatus = UiStatus.Idle
)

class PrewarmViewModel(application: Application) : AndroidViewModel(application) {

    private val configStore = SecureConfigStore(application.applicationContext)
    private val apiClient = PrewarmApiClient()

    private val _uiState = MutableStateFlow(PrewarmUiState(config = configStore.load()))
    val uiState: StateFlow<PrewarmUiState> = _uiState.asStateFlow()

    fun trigger(action: PrewarmAction) {
        val currentConfig = _uiState.value.config
        if (!currentConfig.isConfigured) {
            _uiState.value = _uiState.value.copy(
                status = UiStatus.Error("Configure Worker URL & token in Settings")
            )
            return
        }

        if (_uiState.value.status is UiStatus.Loading) return

        _uiState.value = _uiState.value.copy(status = UiStatus.Loading(action))

        viewModelScope.launch {
            val result = apiClient.trigger(currentConfig, action)
            val newStatus = when (result) {
                is PrewarmResult.Confirmed -> UiStatus.Confirmed(result.message)
                is PrewarmResult.SentUnconfirmed -> UiStatus.SentUnconfirmed(result.message)
                is PrewarmResult.Failure -> UiStatus.Error(result.error)
            }
            _uiState.value = _uiState.value.copy(status = newStatus)
        }
    }

    fun saveConfig(workerUrl: String, apiToken: String, hmacSecret: String) {
        val updated = PrewarmConfig(
            workerUrl = workerUrl.trim().trimEnd('/'),
            apiToken = apiToken.trim(),
            hmacSecret = hmacSecret.trim()
        )
        configStore.save(updated)
        _uiState.value = PrewarmUiState(config = updated, status = UiStatus.Idle)
    }
}
