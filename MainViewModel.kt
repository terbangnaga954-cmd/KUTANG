package com.httpcustom.studio.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.httpcustom.studio.service.HttpCustomVpnService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MainUiState(
    val vpnState: HttpCustomVpnService.VpnState = HttpCustomVpnService.VpnState.DISCONNECTED,
    val isConnected: Boolean = false
)

class MainViewModel : ViewModel() {

    val uiState: StateFlow<MainUiState> = HttpCustomVpnService.vpnState
        .map { state: HttpCustomVpnService.VpnState ->
            MainUiState(
                vpnState = state,
                isConnected = state == HttpCustomVpnService.VpnState.CONNECTED
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MainUiState()
        )
}
