package com.uvwt.agentdock.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    @Test
    fun latestParsesAndroidManifest() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "tag_name": "v0.1.1",
                      "version_name": "0.1.1",
                      "version_code": 2,
                      "assets": []
                    }
                    """.trimIndent(),
                ),
        )
        server.start()
        try {
            val latest = AndroidReleaseClient(
                httpClient = OkHttpClient(),
                manifestUrl = server.url("/android/latest.json").toString(),
            ).latest()

            assertEquals("0.1.1", latest.versionName)
            assertEquals(2, latest.versionCode)
            val request = server.takeRequest()
            assertEquals("/android/latest.json", request.path)
            assertEquals("no-cache", request.getHeader("Cache-Control"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun latestRejectsInvalidManifest() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"version_name":"","version_code":0}"""),
        )
        server.start()
        try {
            val error = runCatching {
                AndroidReleaseClient(
                    httpClient = OkHttpClient(),
                    manifestUrl = server.url("/android/latest.json").toString(),
                ).latest()
            }.exceptionOrNull()

            assertTrue(error is java.io.IOException)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun updateClassificationUsesVersionCodeNotVersionName() {
        val available = classifyUpdate(
            currentVersionCode = 10,
            currentVersionName = "9.9.9",
            latest = AndroidReleaseInfo(versionName = "0.0.1", versionCode = 11),
        )
        assertTrue(available is UpdateCheckState.Available)

        val current = classifyUpdate(
            currentVersionCode = 10,
            currentVersionName = "9.9.9",
            latest = AndroidReleaseInfo(versionName = "99.0.0", versionCode = 10),
        )
        assertEquals(UpdateCheckState.Current("9.9.9"), current)
    }
}
