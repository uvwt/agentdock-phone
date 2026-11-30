package com.uvwt.agentdock.bridge

import com.uvwt.agentdock.runtime.phoneToolDescriptors
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneWireFixtureTest {
    @Test
    fun nodeHelloMatchesFrozenCrossLanguageV2Fixture() {
        val descriptors = phoneToolDescriptors()
        val hash = ToolContractHasher.hash(descriptors)
        val message = BridgeMessage(
            type = MESSAGE_NODE_HELLO,
            protocolVersion = CONNECTION_PROTOCOL_VERSION,
            hello = NodeHello(
                deviceId = "android_0123456789abcdef",
                version = "0.1.0",
                protocolVersion = CONNECTION_PROTOCOL_VERSION,
                os = "android",
                arch = "arm64-v8a",
                capabilities = descriptors.map(ToolDescriptor::name),
                bridgeCapabilities = listOf(CAPABILITY_NEGOTIATION, CAPABILITY_ARTIFACT_READ),
                toolContractHash = hash,
                tools = descriptors,
                uiResources = emptyList(),
            ),
        )

        val actual = BridgeJson.parseToJsonElement(BridgeJson.encodeToString(message))
        val expected = javaClass.classLoader
            ?.getResourceAsStream("fixtures/node_hello_phone_v2.json")
            ?.bufferedReader()
            ?.use { BridgeJson.parseToJsonElement(it.readText()) }
            ?: error("fixture not found")

        assertEquals(expected, actual)
    }
}
