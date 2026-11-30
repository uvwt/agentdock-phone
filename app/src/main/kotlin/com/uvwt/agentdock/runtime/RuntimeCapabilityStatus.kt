package com.uvwt.agentdock.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class RuntimeCapabilitySnapshot(
    val accessibilityEnabled: Boolean = false,
    val notificationAccessEnabled: Boolean = false,
)

internal object RuntimeCapabilityStatus {
    private val mutable = MutableStateFlow(RuntimeCapabilitySnapshot())
    val state: StateFlow<RuntimeCapabilitySnapshot> = mutable.asStateFlow()

    fun setAccessibilityEnabled(enabled: Boolean) {
        mutable.update { it.copy(accessibilityEnabled = enabled) }
    }

    fun setNotificationAccessEnabled(enabled: Boolean) {
        mutable.update { it.copy(notificationAccessEnabled = enabled) }
    }
}
