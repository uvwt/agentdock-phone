package com.uvwt.agentdock.bridge

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal const val CONNECTION_PROTOCOL_VERSION = "2"
internal const val MESSAGE_NODE_HELLO = "node.hello"
internal const val MESSAGE_NODE_READY = "node.ready"
internal const val MESSAGE_NODE_HEARTBEAT = "node.heartbeat"
internal const val MESSAGE_TOOL_INVOKE = "tool.invoke"
internal const val MESSAGE_TOOL_RESULT = "tool.result"
internal const val MESSAGE_TOOL_ERROR = "tool.error"
internal const val MESSAGE_TOOL_CANCEL = "tool.cancel"
internal const val OPERATION_TOOL_CALL = "tool.call"
internal const val OPERATION_ARTIFACT_READ = "artifact.read"
internal const val CAPABILITY_NEGOTIATION = "bridge.capabilities.v1"
internal const val CAPABILITY_ARTIFACT_READ = "bridge.artifact.read.v1"

internal val BridgeJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = false
}

@Serializable
internal data class BridgeMessage(
    val type: String,
    @SerialName("request_id")
    val requestId: String? = null,
    val traceparent: String? = null,
    val tracestate: String? = null,
    val operation: String? = null,
    val arguments: JsonElement? = null,
    val result: JsonElement? = null,
    val error: RemoteError? = null,
    val hello: NodeHello? = null,
    @SerialName("protocol_version")
    val protocolVersion: String? = null,
    @SerialName("heartbeat_ms")
    val heartbeatMs: Int? = null,
    @SerialName("public_url")
    val publicUrl: String? = null,
)

@Serializable
internal data class NodeHello(
    @SerialName("device_id")
    val deviceId: String,
    val version: String,
    @SerialName("protocol_version")
    val protocolVersion: String,
    val os: String,
    val arch: String,
    val capabilities: List<String>,
    @SerialName("bridge_capabilities")
    val bridgeCapabilities: List<String>,
    @SerialName("tool_contract_hash")
    val toolContractHash: String,
    val tools: List<ToolDescriptor>,
    @SerialName("ui_resources")
    val uiResources: List<UiResourceCapability>,
)

@Serializable
internal data class ToolDescriptor(
    val name: String,
    val title: String? = null,
    val description: String? = null,
    val inputSchema: JsonObject,
    val outputSchema: JsonObject? = null,
    @SerialName("_meta")
    val meta: JsonObject? = null,
    val annotations: JsonObject? = null,
)

@Serializable
internal data class UiResourceCapability(
    val uri: String,
    val contract: String,
    @SerialName("mime_type")
    val mimeType: String,
)

@Serializable
internal data class RemoteError(
    val code: String,
    val message: String,
    val category: String? = null,
    val retryable: Boolean = false,
    val details: JsonObject? = null,
)

@Serializable
internal data class ToolCallArguments(
    val tool: String,
    val arguments: JsonElement,
)

@Serializable
internal data class ArtifactReadArguments(
    @SerialName("artifact_id")
    val artifactId: String,
    val offset: Long = 0,
    @SerialName("max_bytes")
    val maxBytes: Int = 0,
)
