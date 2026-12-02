package com.uvwt.agentdock.bridge

import com.uvwt.agentdock.OfficialLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NexusEndpointTest {
    @Test
    fun normalizeAcceptsValidHttpsOrigins() {
        assertEquals(
            "https://selfhosted.example.com",
            normalizeNexusEndpoint(
                input = " https://SELFHOSTED.EXAMPLE.COM/ ",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = false,
            ),
        )
        assertEquals(
            "https://selfhosted.example.com",
            normalizeNexusEndpoint(
                input = "https://selfhosted.example.com:443",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = false,
            ),
        )
        assertEquals(
            "https://selfhosted.example.com:8443",
            normalizeNexusEndpoint(
                input = "https://selfhosted.example.com:8443/",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = false,
            ),
        )
    }

    @Test
    fun normalizeFallsBackToDefaultWhenBlank() {
        assertEquals(
            OFFICIAL_NEXUS_ENDPOINT,
            normalizeNexusEndpoint(
                input = "   ",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = false,
            ),
        )
        assertEquals(
            OFFICIAL_NEXUS_ENDPOINT,
            normalizeNexusEndpoint(
                input = null,
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = false,
            ),
        )
    }

    @Test
    fun normalizeRejectsPathQueryFragmentUserinfoAndMalformedUrls() {
        val invalidInputs = listOf(
            "https://selfhosted.example.com/ui",
            "https://selfhosted.example.com/ui/",
            "https://selfhosted.example.com//",
            "https://selfhosted.example.com?foo=1",
            "https://selfhosted.example.com/?foo=1",
            "https://selfhosted.example.com#section",
            "https://user:pass@selfhosted.example.com",
            "selfhosted.example.com",
            "wss://selfhosted.example.com",
            "ftp://selfhosted.example.com",
        )

        invalidInputs.forEach { candidate ->
            assertThrows(
                "Expected rejection for: $candidate",
                IllegalArgumentException::class.java,
            ) {
                normalizeNexusEndpoint(
                    input = candidate,
                    defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                    allowInsecureHttp = true,
                )
            }
        }
    }

    @Test
    fun releaseDisallowsCleartextHttpWhileDebugAllowsLocalAndLanHttp() {
        val httpEndpoints = listOf(
            "http://127.0.0.1:8787",
            "http://localhost:8787/",
            "http://192.168.1.20:8787",
            "http://selfhosted.example.com",
        )

        httpEndpoints.forEach { candidate ->
            assertThrows(
                "Release mode must reject cleartext HTTP: $candidate",
                IllegalArgumentException::class.java,
            ) {
                normalizeNexusEndpoint(
                    input = candidate,
                    defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                    allowInsecureHttp = false,
                )
            }
        }

        assertEquals(
            "http://192.168.1.20:8787",
            normalizeNexusEndpoint(
                input = "http://192.168.1.20:8787/",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = true,
            ),
        )
        assertEquals(
            "http://[::1]:8787",
            normalizeNexusEndpoint(
                input = "http://[::1]:8787/",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = true,
            ),
        )
    }

    @Test
    fun nexusUrlBuildsPairAndConnectEndpointsAndRejectsInvalidOrigins() {
        assertEquals(
            "https://selfhosted.example.com:8443/v1/nodes/pair",
            nexusUrl(
                endpoint = "https://selfhosted.example.com:8443/",
                path = PAIR_PATH,
                allowInsecureHttp = false,
            ).toString(),
        )
        assertEquals(
            "https://selfhosted.example.com/v1/nodes/connect",
            nexusUrl(
                endpoint = "https://selfhosted.example.com",
                path = CONNECT_PATH,
                allowInsecureHttp = false,
            ).toString(),
        )
        val emptyError = assertThrows(IllegalArgumentException::class.java) {
            nexusUrl("", PAIR_PATH, allowInsecureHttp = true)
        }
        assertEquals(
            "请输入有效的服务器地址，例如 https://mcp.nexusdock.co",
            emptyError.message,
        )
        val malformedError = assertThrows(IllegalArgumentException::class.java) {
            normalizeNexusEndpoint(
                input = "not-a-valid-origin",
                defaultEndpoint = OFFICIAL_NEXUS_ENDPOINT,
                allowInsecureHttp = true,
            )
        }
        assertEquals(
            "服务器地址格式无效，请输入完整地址，例如 https://mcp.nexusdock.co",
            malformedError.message,
        )
        assertThrows(IllegalArgumentException::class.java) {
            nexusUrl("https://selfhosted.example.com/api", PAIR_PATH, allowInsecureHttp = true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            nexusUrl("http://127.0.0.1:8787", CONNECT_PATH, allowInsecureHttp = false)
        }
    }

    @Test
    fun displayLabelAndManagementLinksDistinguishOfficialAndSelfHosted() {
        assertTrue(isOfficialNexusEndpoint(OFFICIAL_NEXUS_ENDPOINT, allowInsecureHttp = false))
        assertTrue(isOfficialNexusEndpoint("https://MCP.NEXUSDOCK.CO/", allowInsecureHttp = false))
        assertFalse(isOfficialNexusEndpoint("https://selfhosted.example.com", allowInsecureHttp = false))

        assertEquals(
            "NexusDock 官方云端",
            nexusEndpointDisplayLabel(OFFICIAL_NEXUS_ENDPOINT, allowInsecureHttp = false),
        )
        assertEquals(
            "selfhosted.example.com",
            nexusEndpointDisplayLabel("https://selfhosted.example.com", allowInsecureHttp = false),
        )
        assertEquals(
            "selfhosted.example.com:8443",
            nexusEndpointDisplayLabel("https://selfhosted.example.com:8443", allowInsecureHttp = false),
        )
        assertEquals(
            "http://192.168.1.20:8787",
            nexusEndpointDisplayLabel("http://192.168.1.20:8787", allowInsecureHttp = true),
        )

        assertEquals(
            OfficialLinks.NEXUSDOCK_DEVICES,
            nexusDevicesManagementUrl(OFFICIAL_NEXUS_ENDPOINT, allowInsecureHttp = false),
        )
        assertEquals(
            "https://selfhosted.example.com/ui/",
            nexusDevicesManagementUrl("https://selfhosted.example.com/", allowInsecureHttp = false),
        )
    }
}
