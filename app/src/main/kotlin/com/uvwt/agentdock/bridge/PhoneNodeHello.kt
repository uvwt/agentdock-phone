package com.uvwt.agentdock.bridge

import android.os.Build
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.runtime.PhoneToolCatalog
import com.uvwt.agentdock.storage.DeviceIdentityStore

internal fun phoneNodeHello(
    identity: DeviceIdentityStore,
    tools: PhoneToolCatalog,
): NodeHello =
    NodeHello(
        deviceId = identity.deviceId,
        version = BuildConfig.VERSION_NAME,
        protocolVersion = CONNECTION_PROTOCOL_VERSION,
        os = "android",
        arch = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" },
        capabilities = tools.capabilities,
        bridgeCapabilities = listOf(CAPABILITY_NEGOTIATION, CAPABILITY_ARTIFACT_READ),
        toolContractHash = ToolContractHasher.hash(tools.descriptors),
        tools = tools.descriptors,
        uiResources = emptyList(),
    )
