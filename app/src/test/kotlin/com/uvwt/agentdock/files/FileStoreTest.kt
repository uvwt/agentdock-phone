package com.uvwt.agentdock.files

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileStoreTest {
    @Test
    fun mimeTypeChoosesAgentDockScopedCollection() {
        assertEquals(FileCollection.IMAGE, collectionForMimeType("image/png"))
        assertEquals(FileCollection.VIDEO, collectionForMimeType("video/mp4"))
        assertEquals(FileCollection.DOWNLOAD, collectionForMimeType("application/pdf"))
        FileCollection.entries.forEach {
            assertTrue(it.relativePath.endsWith("/AgentDock/"))
        }
    }

    @Test
    fun fileIdParserRejectsPathLikeOrInvalidValues() {
        assertEquals(FileCollection.IMAGE to 42L, parseFileId("image:42"))
        assertEquals(FileCollection.DOWNLOAD to 7L, parseFileId("download:7"))
        listOf(
            "",
            "image",
            "image:",
            "image:0",
            "image:-3",
            "audio:1",
            "image:1/2",
            "../image:1",
            "image:abc",
        ).forEach {
            assertNull("file_id $it must be rejected", parseFileId(it))
        }
    }

    @Test
    fun boundedReadNeverExceedsLimit() {
        val data = ByteArray(200_000) { it.toByte() }
        assertEquals(100_001, readAtMost(ByteArrayInputStream(data), 100_001).size)
        assertEquals(data.size, readAtMost(ByteArrayInputStream(data), 1_000_000).size)
    }
}
