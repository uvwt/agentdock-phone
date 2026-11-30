package com.uvwt.agentdock.bridge

import com.uvwt.agentdock.artifacts.ArtifactChunkResult
import com.uvwt.agentdock.runtime.PHONE_DEVICE_STATUS
import com.uvwt.agentdock.runtime.PhoneDeviceStatus
import com.uvwt.agentdock.runtime.phoneToolDescriptors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NexusBridgeClientTest {
    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        httpClient = OkHttpClient()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
        server.shutdown()
    }

    @Test
    fun helloReadyAndPhoneDeviceStatusUsePublicBridgeV2() = runBlocking {
        val received = LinkedBlockingQueue<String>()
        lateinit var serverSocket: WebSocket
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        serverSocket = webSocket
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        received.offer(text)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }
                },
            ),
        )

        val status = PhoneDeviceStatus(
            platform = "android",
            deviceId = "android_0123456789abcdef",
            deviceName = "Pixel",
            appVersion = "0.1.0",
            androidVersion = "16",
            sdkInt = 36,
            manufacturer = "Google",
            model = "Pixel",
            batteryAvailable = true,
            batteryLevelPercent = 80,
            charging = false,
            networkConnected = true,
            networkMetered = false,
            accessibilityEnabled = false,
            screenshotCapability = false,
            notificationAccessEnabled = false,
            shizukuState = "unavailable",
            batteryOptimizationIgnored = false,
            capabilities = listOf(PHONE_DEVICE_STATUS),
        )
        val descriptors = phoneToolDescriptors()
        val statusCalls = AtomicInteger(0)
        val artifactReads = AtomicInteger(0)
        val secondCallStarted = CompletableDeferred<Unit>()
        val secondCallCanceled = CompletableDeferred<Unit>()
        val toolInvoker: suspend (String, String, kotlinx.serialization.json.JsonElement) -> kotlinx.serialization.json.JsonElement =
            { _, tool, _ ->
                check(tool == PHONE_DEVICE_STATUS)
                if (statusCalls.incrementAndGet() == 2) {
                    secondCallStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        secondCallCanceled.complete(Unit)
                    }
                }
                BridgeJson.encodeToJsonElement(status)
            }
        val hello = NodeHello(
            deviceId = status.deviceId,
            version = status.appVersion,
            protocolVersion = CONNECTION_PROTOCOL_VERSION,
            os = "android",
            arch = "arm64-v8a",
            capabilities = descriptors.map(ToolDescriptor::name),
            bridgeCapabilities = listOf(CAPABILITY_NEGOTIATION, CAPABILITY_ARTIFACT_READ),
            toolContractHash = ToolContractHasher.hash(descriptors),
            tools = descriptors,
            uiResources = emptyList(),
        )
        val client = NexusBridgeClient(
            scope = scope,
            endpoint = server.url("/").toString().removeSuffix("/"),
            deviceToken = { "device-token" },
            hello = { hello },
            toolInvoker = toolInvoker,
            artifactReader = { artifactId, offset, maxBytes ->
                assertEquals("0123456789abcdef0123456789abcdef", artifactId)
                assertEquals(0L, offset)
                assertEquals(512, maxBytes)
                artifactReads.incrementAndGet()
                ArtifactChunkResult(
                    artifactId = artifactId,
                    filename = "phone-screenshot.webp",
                    mimeType = "image/webp",
                    sizeBytes = 3,
                    sha256 = "a".repeat(64),
                    createdAt = "2026-10-05T00:00:00Z",
                    expiresAt = "2026-10-05T00:10:00Z",
                    width = 320,
                    height = 640,
                    offset = 0,
                    nextOffset = 3,
                    dataBase64 = "AQID",
                    eof = true,
                )
            },
            httpClient = httpClient,
            onDeviceTokenRejected = {},
        )
        val runJob = scope.launch { client.run() }

        val helloRaw = received.poll(5, TimeUnit.SECONDS) ?: error("node.hello not received")
        val helloMessage = BridgeJson.decodeFromString<BridgeMessage>(helloRaw)
        assertEquals(MESSAGE_NODE_HELLO, helloMessage.type)
        assertEquals(CONNECTION_PROTOCOL_VERSION, helloMessage.protocolVersion)
        assertEquals(listOf(CAPABILITY_NEGOTIATION, CAPABILITY_ARTIFACT_READ), helloMessage.hello?.bridgeCapabilities)
        assertTrue(helloMessage.hello?.capabilities.orEmpty().contains(PHONE_DEVICE_STATUS))
        assertEquals(descriptors.map(ToolDescriptor::name), helloMessage.hello?.capabilities)
        assertEquals(descriptors, helloMessage.hello?.tools)
        assertFalse(
            helloMessage.hello?.bridgeCapabilities.orEmpty().any {
                it.contains("context") || it.contains("runtime")
            },
        )

        val upgrade = server.takeRequest(5, TimeUnit.SECONDS) ?: error("WebSocket upgrade not received")
        assertEquals("/v1/nodes/connect", upgrade.path)
        assertEquals("Bearer device-token", upgrade.getHeader("Authorization"))

        serverSocket.send(
            BridgeJson.encodeToString(
                BridgeMessage(
                    type = MESSAGE_NODE_READY,
                    protocolVersion = CONNECTION_PROTOCOL_VERSION,
                    heartbeatMs = 1_000,
                ),
            ),
        )
        serverSocket.send(
            BridgeJson.encodeToString(
                BridgeMessage(
                    type = MESSAGE_TOOL_INVOKE,
                    requestId = "req-1",
                    operation = OPERATION_TOOL_CALL,
                    arguments = JsonObject(
                        mapOf(
                            "tool" to JsonPrimitive(PHONE_DEVICE_STATUS),
                            "arguments" to JsonObject(emptyMap()),
                        ),
                    ),
                ),
            ),
        )

        val resultRaw = received.poll(5, TimeUnit.SECONDS) ?: error("tool.result not received")
        val resultMessage = BridgeJson.decodeFromString<BridgeMessage>(resultRaw)
        assertEquals(MESSAGE_TOOL_RESULT, resultMessage.type)
        assertEquals("req-1", resultMessage.requestId)
        val result = resultMessage.result?.let { it as JsonObject }
        assertNotNull(result)
        assertEquals(false, result?.get("isError")?.let { (it as JsonPrimitive).content.toBoolean() })
        val structured = result?.get("structuredContent") as JsonObject
        assertEquals("android", (structured.getValue("platform") as JsonPrimitive).content)

        serverSocket.send(
            BridgeJson.encodeToString(
                BridgeMessage(
                    type = MESSAGE_TOOL_INVOKE,
                    requestId = "artifact-1",
                    operation = OPERATION_ARTIFACT_READ,
                    arguments = JsonObject(
                        mapOf(
                            "artifact_id" to JsonPrimitive("0123456789abcdef0123456789abcdef"),
                            "offset" to JsonPrimitive(0),
                            "max_bytes" to JsonPrimitive(512),
                        ),
                    ),
                ),
            ),
        )
        val artifactDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var artifactMessage: BridgeMessage? = null
        while (artifactMessage == null && System.nanoTime() < artifactDeadline) {
            val candidate = received.poll(200, TimeUnit.MILLISECONDS) ?: continue
            val message = BridgeJson.decodeFromString<BridgeMessage>(candidate)
            if (message.type == MESSAGE_NODE_HEARTBEAT) {
                serverSocket.send(BridgeJson.encodeToString(BridgeMessage(type = MESSAGE_NODE_HEARTBEAT)))
                continue
            }
            if (message.requestId == "artifact-1") {
                artifactMessage = message
            }
        }
        val artifact = artifactMessage ?: error("artifact result not received")
        assertEquals(MESSAGE_TOOL_RESULT, artifact.type)
        val artifactResult = artifact.result as JsonObject
        assertEquals("AQID", (artifactResult.getValue("data_base64") as JsonPrimitive).content)
        assertEquals(1, artifactReads.get())

        val heartbeatRaw = received.poll(2, TimeUnit.SECONDS) ?: error("node.heartbeat not received")
        val heartbeat = BridgeJson.decodeFromString<BridgeMessage>(heartbeatRaw)
        assertEquals(MESSAGE_NODE_HEARTBEAT, heartbeat.type)
        serverSocket.send(BridgeJson.encodeToString(BridgeMessage(type = MESSAGE_NODE_HEARTBEAT)))

        serverSocket.send(
            BridgeJson.encodeToString(
                BridgeMessage(
                    type = MESSAGE_TOOL_INVOKE,
                    requestId = "req-cancel",
                    operation = OPERATION_TOOL_CALL,
                    arguments = JsonObject(
                        mapOf(
                            "tool" to JsonPrimitive(PHONE_DEVICE_STATUS),
                            "arguments" to JsonObject(emptyMap()),
                        ),
                    ),
                ),
            ),
        )
        withTimeout(2_000) { secondCallStarted.await() }
        serverSocket.send(
            BridgeJson.encodeToString(
                BridgeMessage(
                    type = MESSAGE_TOOL_CANCEL,
                    requestId = "req-cancel",
                ),
            ),
        )
        withTimeout(2_000) { secondCallCanceled.await() }
        val cancellationDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(700)
        while (System.nanoTime() < cancellationDeadline) {
            val candidate = received.poll(100, TimeUnit.MILLISECONDS) ?: continue
            val message = BridgeJson.decodeFromString<BridgeMessage>(candidate)
            if (message.type == MESSAGE_NODE_HEARTBEAT) {
                serverSocket.send(BridgeJson.encodeToString(BridgeMessage(type = MESSAGE_NODE_HEARTBEAT)))
                continue
            }
            if (message.requestId == "req-cancel") {
                error("canceled tool call emitted a late " + message.type)
            }
        }

        client.close()
        runJob.cancel()
        runJob.join()
    }

    @Test
    fun rejectedDeviceTokenStopsBridgeAndSignalsCredentialCleanup() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val cleanup = AtomicInteger(0)
        val descriptors = phoneToolDescriptors()
        val hello = NodeHello(
            deviceId = "android_0123456789abcdef",
            version = "0.1.0",
            protocolVersion = CONNECTION_PROTOCOL_VERSION,
            os = "android",
            arch = "arm64-v8a",
            capabilities = descriptors.map(ToolDescriptor::name),
            bridgeCapabilities = listOf(CAPABILITY_NEGOTIATION, CAPABILITY_ARTIFACT_READ),
            toolContractHash = ToolContractHasher.hash(descriptors),
            tools = descriptors,
            uiResources = emptyList(),
        )
        val client = NexusBridgeClient(
            scope = scope,
            endpoint = server.url("/").toString().removeSuffix("/"),
            deviceToken = { "expired-device-token" },
            hello = { hello },
            toolInvoker = { _, _, _ -> error("tool must not be invoked") },
            artifactReader = { _, _, _ -> error("artifact must not be read") },
            httpClient = httpClient,
            onDeviceTokenRejected = { cleanup.incrementAndGet() },
        )

        withTimeout(5_000) { client.run() }

        assertEquals(1, cleanup.get())
        val upgrade = server.takeRequest(5, TimeUnit.SECONDS) ?: error("WebSocket upgrade not received")
        assertEquals("Bearer expired-device-token", upgrade.getHeader("Authorization"))
    }
}
