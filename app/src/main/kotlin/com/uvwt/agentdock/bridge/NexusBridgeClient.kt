package com.uvwt.agentdock.bridge

import com.uvwt.agentdock.artifacts.ArtifactChunkResult
import com.uvwt.agentdock.runtime.ConnectionPhase
import com.uvwt.agentdock.runtime.ConnectionStatus
import com.uvwt.agentdock.runtime.ToolInvocationException
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

internal class NexusBridgeClient(
    private val scope: CoroutineScope,
    private val endpoint: String,
    private val deviceToken: () -> String?,
    private val hello: () -> NodeHello,
    private val toolInvoker: suspend (requestId: String, tool: String, arguments: JsonElement) -> JsonElement,
    private val artifactReader: (artifactId: String, offset: Long, maxBytes: Int) -> ArtifactChunkResult,
    private val httpClient: OkHttpClient,
    private val onDeviceTokenRejected: () -> Unit,
) : Closeable {
    private val backoff = ReconnectBackoff()
    private val reconnectWakeup = Channel<Unit>(Channel.CONFLATED)
    private val generation = AtomicLong(0)

    @Volatile
    private var currentSocket: WebSocket? = null

    suspend fun run() {
        while (currentCoroutineContext().isActive) {
            val token = deviceToken()
            if (token.isNullOrBlank()) {
                ConnectionStatus.update(ConnectionPhase.UNPAIRED, "请先完成配对")
                return
            }

            ConnectionStatus.update(ConnectionPhase.CONNECTING)
            val attempt = Attempt(generation.incrementAndGet())
            val request = Request.Builder()
                .url(nexusUrl(endpoint, CONNECT_PATH))
                .header("Authorization", "Bearer " + token)
                .build()
            val socket = httpClient.newWebSocket(request, listenerFor(attempt))
            currentSocket = socket

            try {
                attempt.finished.await()
            } finally {
                attempt.active = false
                attempt.outgoing.close()
                attempt.writer?.cancel()
                attempt.heartbeat?.cancel()
                attempt.calls.values.forEach(Job::cancel)
                attempt.calls.clear()
                if (currentSocket === socket) {
                    currentSocket = null
                }
                socket.cancel()
            }

            if (attempt.deviceTokenRejected) {
                onDeviceTokenRejected()
                ConnectionStatus.update(ConnectionPhase.UNPAIRED, "连接凭据已失效，请重新配对")
                return
            }
            if (!currentCoroutineContext().isActive) {
                break
            }
            ConnectionStatus.update(
                ConnectionPhase.DISCONNECTED,
                attempt.disconnectReason.ifBlank { "连接已断开" },
            )

            while (reconnectWakeup.tryReceive().isSuccess) {
                // 丢弃本次连接仍正常时积累的旧网络恢复事件。
            }
            val waitMs = backoff.nextDelayMs()
            withTimeoutOrNull(waitMs) {
                reconnectWakeup.receive()
            }
        }
    }

    fun onNetworkAvailable() {
        reconnectWakeup.trySend(Unit)
    }

    override fun close() {
        currentSocket?.close(NORMAL_CLOSURE, "service stopped")
        currentSocket = null
    }

    private fun listenerFor(attempt: Attempt): WebSocketListener =
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!isCurrent(attempt)) return
                attempt.writer = scope.launch {
                    for (message in attempt.outgoing) {
                        if (!webSocket.send(BridgeJson.encodeToString(message))) {
                            finishAttempt(attempt, "发送 Bridge 消息失败")
                            webSocket.cancel()
                            return@launch
                        }
                    }
                }
                send(
                    attempt,
                    BridgeMessage(
                        type = MESSAGE_NODE_HELLO,
                        protocolVersion = CONNECTION_PROTOCOL_VERSION,
                        hello = hello(),
                    ),
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!isCurrent(attempt)) return
                val message = try {
                    BridgeJson.decodeFromString<BridgeMessage>(text)
                } catch (error: SerializationException) {
                    finishAttempt(attempt, "NexusDock Bridge 消息无效")
                    webSocket.close(PROTOCOL_ERROR, "invalid Bridge message")
                    return
                }

                when (message.type) {
                    MESSAGE_NODE_READY -> handleReady(attempt, webSocket, message)
                    MESSAGE_NODE_HEARTBEAT -> {
                        attempt.lastHeartbeatReplyAtMs.set(System.currentTimeMillis())
                    }
                    MESSAGE_TOOL_INVOKE -> handleInvoke(attempt, message)
                    MESSAGE_TOOL_CANCEL -> {
                        message.requestId?.let { attempt.calls.remove(it)?.cancel() }
                    }
                    else -> {
                        // v2 Node 只消费 NexusDock 发来的 ready/heartbeat/invoke/cancel。
                        // 未知服务端消息不影响其他并发调用，便于协议向后兼容地增加消息。
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                finishAttempt(attempt, reason.ifBlank { "连接已关闭" })
            }

            override fun onFailure(webSocket: WebSocket, error: Throwable, response: Response?) {
                if (response?.code == 401 || response?.code == 403) {
                    attempt.deviceTokenRejected = true
                    finishAttempt(attempt, "Device Token 已失效")
                    return
                }
                finishAttempt(
                    attempt,
                    error.message?.take(160).orEmpty().ifBlank { "连接失败" },
                )
            }
        }

    private fun handleReady(attempt: Attempt, webSocket: WebSocket, message: BridgeMessage) {
        if (attempt.ready) return
        if (message.protocolVersion != CONNECTION_PROTOCOL_VERSION) {
            finishAttempt(attempt, "NexusDock Bridge 协议版本不兼容")
            webSocket.close(PROTOCOL_ERROR, "unsupported Bridge protocol")
            return
        }

        attempt.ready = true
        attempt.lastHeartbeatReplyAtMs.set(System.currentTimeMillis())
        backoff.reset()
        ConnectionStatus.update(ConnectionPhase.ONLINE)

        val intervalMs = (message.heartbeatMs ?: DEFAULT_HEARTBEAT_MS)
            .coerceIn(MIN_HEARTBEAT_MS, MAX_HEARTBEAT_MS)
            .toLong()
        attempt.heartbeat = scope.launch {
            heartbeatLoop(attempt, webSocket, intervalMs)
        }
    }

    private fun handleInvoke(attempt: Attempt, message: BridgeMessage) {
        val requestId = message.requestId?.takeIf(String::isNotBlank) ?: return
        if (!attempt.ready) {
            sendError(attempt, requestId, "NODE_NOT_READY", "node.ready has not been received")
            return
        }
        val job = scope.launch {
            executeOperation(attempt, requestId, message.operation, message.arguments)
        }
        val previous = attempt.calls.putIfAbsent(requestId, job)
        if (previous != null) {
            job.cancel()
            sendError(attempt, requestId, "DUPLICATE_REQUEST_ID", "request_id is already in progress")
            return
        }
        job.invokeOnCompletion {
            attempt.calls.remove(requestId, job)
        }
    }

    private suspend fun executeOperation(
        attempt: Attempt,
        requestId: String,
        operation: String?,
        arguments: JsonElement?,
    ) {
        try {
            val output = when (operation) {
                OPERATION_TOOL_CALL -> {
                    val request = BridgeJson.decodeFromJsonElement(
                        ToolCallArguments.serializer(),
                        arguments ?: JsonObject(emptyMap()),
                    )
                    successToolResult(toolInvoker(requestId, request.tool, request.arguments))
                }

                OPERATION_ARTIFACT_READ -> {
                    val request = BridgeJson.decodeFromJsonElement(
                        ArtifactReadArguments.serializer(),
                        arguments ?: JsonObject(emptyMap()),
                    )
                    BridgeJson.encodeToJsonElement(
                        ArtifactChunkResult.serializer(),
                        artifactReader(request.artifactId, request.offset, request.maxBytes),
                    )
                }

                else -> throw ToolInvocationException(
                    "UNSUPPORTED_OPERATION",
                    "unsupported Bridge operation " + (operation ?: "<empty>"),
                )
            }
            // cancel 可能发生在不可撤回的 Android 读取已经完成之后；此时不再回传迟到结果。
            currentCoroutineContext().ensureActive()
            send(
                attempt,
                BridgeMessage(
                    type = MESSAGE_TOOL_RESULT,
                    requestId = requestId,
                    result = output,
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: ToolInvocationException) {
            sendError(attempt, requestId, error.code, error.message, error.retryable, error.details)
        } catch (error: SerializationException) {
            sendError(
                attempt,
                requestId,
                "INVALID_ARGUMENTS",
                error.message ?: "invalid Bridge operation arguments",
            )
        } catch (error: IllegalArgumentException) {
            sendError(
                attempt,
                requestId,
                "INVALID_ARGUMENTS",
                error.message ?: "invalid Bridge operation arguments",
            )
        } catch (error: Exception) {
            sendError(
                attempt,
                requestId,
                "PHONE_TOOL_FAILED",
                error.message ?: "phone tool failed",
                retryable = true,
            )
        }
    }

    private suspend fun heartbeatLoop(
        attempt: Attempt,
        webSocket: WebSocket,
        intervalMs: Long,
    ) {
        val timeoutMs = maxOf(MIN_HEARTBEAT_TIMEOUT_MS, intervalMs * 3)
        while (currentCoroutineContext().isActive && isCurrent(attempt)) {
            delay(intervalMs)
            val elapsed = System.currentTimeMillis() - attempt.lastHeartbeatReplyAtMs.get()
            if (elapsed > timeoutMs) {
                finishAttempt(attempt, "heartbeat timeout")
                webSocket.close(HEARTBEAT_TIMEOUT_CLOSE, "heartbeat timeout")
                return
            }
            send(attempt, BridgeMessage(type = MESSAGE_NODE_HEARTBEAT))
        }
    }

    private fun sendError(
        attempt: Attempt,
        requestId: String,
        code: String,
        message: String,
        retryable: Boolean = false,
        details: JsonObject? = null,
    ) {
        send(
            attempt,
            BridgeMessage(
                type = MESSAGE_TOOL_ERROR,
                requestId = requestId,
                error = RemoteError(
                    code = code,
                    message = message,
                    category = if (code == "INVALID_ARGUMENTS") "validation" else null,
                    retryable = retryable,
                    details = details,
                ),
            ),
        )
    }

    private fun send(attempt: Attempt, message: BridgeMessage) {
        if (isCurrent(attempt)) {
            attempt.outgoing.trySend(message)
        }
    }

    private fun finishAttempt(attempt: Attempt, reason: String) {
        if (!isCurrent(attempt)) return
        attempt.disconnectReason = reason
        attempt.finished.complete(Unit)
    }

    private fun isCurrent(attempt: Attempt): Boolean =
        attempt.active && attempt.generation == generation.get()

    private fun successToolResult(output: JsonElement): JsonObject =
        JsonObject(
            mapOf(
                "isError" to JsonPrimitive(false),
                "structuredContent" to output,
                "content" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("text"),
                                "text" to JsonPrimitive(output.toString()),
                            ),
                        ),
                    ),
                ),
            ),
        )

    private class Attempt(
        val generation: Long,
        val finished: CompletableDeferred<Unit> = CompletableDeferred(),
        val outgoing: Channel<BridgeMessage> = Channel(Channel.UNLIMITED),
        val calls: ConcurrentHashMap<String, Job> = ConcurrentHashMap(),
        val lastHeartbeatReplyAtMs: AtomicLong = AtomicLong(0),
    ) {
        @Volatile
        var active: Boolean = true

        @Volatile
        var ready: Boolean = false

        @Volatile
        var disconnectReason: String = ""

        @Volatile
        var deviceTokenRejected: Boolean = false

        @Volatile
        var writer: Job? = null

        @Volatile
        var heartbeat: Job? = null
    }

    private companion object {
        const val DEFAULT_HEARTBEAT_MS = 30_000
        const val MIN_HEARTBEAT_MS = 1_000
        const val MAX_HEARTBEAT_MS = 120_000
        const val MIN_HEARTBEAT_TIMEOUT_MS = 45_000L
        const val NORMAL_CLOSURE = 1000
        const val PROTOCOL_ERROR = 1002
        const val HEARTBEAT_TIMEOUT_CLOSE = 4000
    }
}
