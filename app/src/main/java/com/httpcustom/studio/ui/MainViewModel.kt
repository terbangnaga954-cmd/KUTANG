package com.httpcustom.studio.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.httpcustom.studio.tunnel.HttpCustomVpnService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class MainUiState(
    val config: String = "",
    val dns: String = "1.1.1.1",
    val vpnState: HttpCustomVpnService.VpnState = HttpCustomVpnService.VpnState.DISCONNECTED,
    val isConnected: Boolean = false,
    val logs: List<String> = emptyList()
)

class MainViewModel : ViewModel() {

    private val configFlow = MutableStateFlow("")
    private val dnsFlow = MutableStateFlow("1.1.1.1")

    val uiState: StateFlow<MainUiState> = combine(
        configFlow,
        dnsFlow,
        HttpCustomVpnService.statusFlow,
        HttpCustomVpnService.logs
    ) { config: String, dns: String, state: HttpCustomVpnService.VpnState, logs: List<String> ->
        MainUiState(
            config = config,
            dns = dns,
            vpnState = state,
            isConnected = state == HttpCustomVpnService.VpnState.CONNECTED,
            logs = logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    fun updateConfig(value: String) {
        configFlow.value = value
    }

    fun updateDns(value: String) {
        dnsFlow.value = value
    }
}
