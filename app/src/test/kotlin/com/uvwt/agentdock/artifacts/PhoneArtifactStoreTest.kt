package com.uvwt.agentdock.artifacts

import java.nio.file.Files
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneArtifactStoreTest {
    @Test
    fun publishScreenshotReusesExactUnexpiredPayload() {
        val root = Files.createTempDirectory("agentdock-artifacts").toFile()
        var now = 1_700_000_000_000L
        try {
            val store = PhoneArtifactStore(root) { now }
            val capture = CapturedScreenshot(
                mimeType = "image/webp",
                width = 1080,
                height = 720,
                bytes = "same-screen".toByteArray(),
            )

            val first = store.publishScreenshot(capture)
            val second = PhoneArtifactStore(root) { now }.publishScreenshot(capture)

            assertTrue(first.changed)
            assertFalse(second.changed)
            assertEquals(first.artifactId, second.artifactId)
            assertEquals(first.sha256, second.sha256)

            now += 10 * 60 * 1_000L + 1
            val third = store.publishScreenshot(capture)
            assertTrue(third.changed)
            assertTrue(third.artifactId != first.artifactId)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun readChunkUsesFrozenBridgeShapeAndBoundsChunkSize() {
        val root = Files.createTempDirectory("agentdock-artifacts").toFile()
        try {
            val store = PhoneArtifactStore(root) { 1_700_000_000_000L }
            val payload = ByteArray(MAX_ARTIFACT_CHUNK_BYTES + 17) { index ->
                (index % 251).toByte()
            }
            val artifact = store.publishScreenshot(
                CapturedScreenshot(
                    mimeType = "image/jpeg",
                    width = 640,
                    height = 480,
                    bytes = payload,
                ),
            )

            val first = store.readChunk(
                artifactId = artifact.artifactId,
                offset = 0,
                maxBytes = MAX_ARTIFACT_CHUNK_BYTES * 2,
            )
            assertEquals(MAX_ARTIFACT_CHUNK_BYTES.toLong(), first.nextOffset)
            assertFalse(first.eof)
            assertEquals(
                payload.copyOfRange(0, MAX_ARTIFACT_CHUNK_BYTES).toList(),
                Base64.getDecoder().decode(first.dataBase64).toList(),
            )

            val last = store.readChunk(
                artifactId = artifact.artifactId,
                offset = first.nextOffset,
                maxBytes = MAX_ARTIFACT_CHUNK_BYTES,
            )
            assertTrue(last.eof)
            assertEquals(payload.size.toLong(), last.nextOffset)
            assertEquals(
                payload.copyOfRange(MAX_ARTIFACT_CHUNK_BYTES, payload.size).toList(),
                Base64.getDecoder().decode(last.dataBase64).toList(),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun expiredArtifactCannotBeRead() {
        val root = Files.createTempDirectory("agentdock-artifacts").toFile()
        var now = 1_700_000_000_000L
        try {
            val store = PhoneArtifactStore(root) { now }
            val artifact = store.publishScreenshot(
                CapturedScreenshot(
                    mimeType = "image/webp",
                    width = 320,
                    height = 320,
                    bytes = byteArrayOf(1, 2, 3),
                ),
            )
            now += 10 * 60 * 1_000L + 1

            val error = runCatching {
                store.readChunk(artifact.artifactId, 0, 0)
            }.exceptionOrNull() as? ArtifactStoreException

            assertEquals("ARTIFACT_EXPIRED", error?.code)
        } finally {
            root.deleteRecursively()
        }
    }
}
