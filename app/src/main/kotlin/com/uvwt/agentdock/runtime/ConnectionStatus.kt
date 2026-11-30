package com.uvwt.agentdock.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ConnectionPhase {
    UNPAIRED,
    CONNECTING,
    ONLINE,
    DISCONNECTED,
}

internal data class ConnectionSnapshot(
    val phase: ConnectionPhase,
    val detail: String? = null,
)

internal object ConnectionStatus {
    private val mutable = MutableStateFlow(ConnectionSnapshot(ConnectionPhase.UNPAIRED))
    val state: StateFlow<ConnectionSnapshot> = mutable.asStateFlow()

    fun update(phase: ConnectionPhase, detail: String? = null) {
        mutable.value = ConnectionSnapshot(phase, detail)
    }
}
