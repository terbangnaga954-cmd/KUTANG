package com.studio.httpcustom.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class TunnelStatus {
    CONNECTED,
    CONNECTING,
    DISCONNECTED,
    ERROR
}

object TunnelState {

    private val _status = MutableStateFlow(TunnelStatus.DISCONNECTED)
    val status: StateFlow<TunnelStatus> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun setStatus(newStatus: TunnelStatus) {
        _status.value = newStatus
    }

    fun log(message: String) {
        _logs.update { current ->
            (current + message).takeLast(200)
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}