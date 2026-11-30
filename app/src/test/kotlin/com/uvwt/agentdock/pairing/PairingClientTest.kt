package com.uvwt.agentdock.pairing

import com.uvwt.agentdock.bridge.BridgeJson
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PairingClientTest {
    private lateinit var server: MockWebServer
    private lateinit var httpClient: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        httpClient = OkHttpClient()
    }

    @After
    fun tearDown() {
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
        server.shutdown()
    }

    @Test
    fun pairUsesPublicV1WireShapeAndIgnoresExtraServerFields() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "node":{"id":"node_test","future_field":"ignored"},
                      "device_token":"device-token",
                      "server_scope":"must-be-ignored"
                    }
                    """.trimIndent(),
                ),
        )
        val endpoint = server.url("/").toString().removeSuffix("/")
        val client = PairingClient(endpoint, httpClient, allowInsecureHttp = true)

        val response = client.pair(
            code = " 123456 ",
            deviceId = "android_0123456789abcdef",
            name = " Pixel 9 ",
        )

        assertEquals("node_test", response.node.id)
        assertEquals("device-token", response.deviceToken)
        val request = server.takeRequest(5, TimeUnit.SECONDS) ?: error("pair request not received")
        assertEquals("/v1/nodes/pair", request.path)
        assertEquals("POST", request.method)
        val body = BridgeJson.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("123456", body.getValue("code").jsonPrimitive.content)
        assertEquals("android_0123456789abcdef", body.getValue("device_id").jsonPrimitive.content)
        assertEquals("Pixel 9", body.getValue("name").jsonPrimitive.content)
        assertEquals(setOf("code", "device_id", "name"), body.keys)
        assertFalse(request.headers.names().contains("Authorization"))
    }

    @Test
    fun nonCreatedResponseFailsPairing() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"expired"}"""))
        val endpoint = server.url("/").toString().removeSuffix("/")
        val client = PairingClient(endpoint, httpClient, allowInsecureHttp = true)

        assertThrows(PairingException::class.java) {
            runBlocking {
                client.pair("123456", "android_0123456789abcdef", "Pixel")
            }
        }
    }

    @Test
    fun pairingErrorsExposeActionableNexusDockState() {
        val cases = listOf(
            401 to Pair("{\"error\":\"expired\"}", "配对码无效或已过期"),
            409 to Pair("{\"code\":\"NODE_EXISTS\"}", "这台设备已存在"),
            409 to Pair("{\"code\":\"NODE_QUOTA_EXCEEDED\"}", "设备数量已达到当前套餐上限"),
        )
        val endpoint = server.url("/").toString().removeSuffix("/")
        val client = PairingClient(endpoint, httpClient, allowInsecureHttp = true)

        cases.forEach { (status, expected) ->
            server.enqueue(MockResponse().setResponseCode(status).setBody(expected.first))
            val error = assertThrows(PairingException::class.java) {
                runBlocking { client.pair("123456", "android_0123456789abcdef", "Pixel") }
            }
            assertTrue(error.message.orEmpty().contains(expected.second))
        }
    }

    @Test
    fun pairRejectsCleartextHttpInReleaseModeBeforeSendingRequest() {
        val endpoint = server.url("/").toString().removeSuffix("/")
        val client = PairingClient(endpoint, httpClient, allowInsecureHttp = false)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                client.pair("123456", "android_0123456789abcdef", "Pixel")
            }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun pairRejectsEndpointWithPathBeforeSendingRequest() {
        val endpointWithPath = server.url("/ui/").toString()
        val client = PairingClient(endpointWithPath, httpClient, allowInsecureHttp = true)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                client.pair("123456", "android_0123456789abcdef", "Pixel")
            }
        }
        assertEquals(0, server.requestCount)
    }
}
