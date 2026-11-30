package com.uvwt.agentdock.artifacts

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val MAX_ARTIFACT_CHUNK_BYTES = 512 shl 10

private const val SCREENSHOT_RETENTION_MS = 10 * 60 * 1_000L
private const val MAX_SCREENSHOT_BYTES = 2 shl 20
private const val MAX_STORE_BYTES = 32L shl 20
private val ARTIFACT_ID_PATTERN = Regex("^[a-f0-9]{32}$")

internal data class CapturedScreenshot(
    val mimeType: String,
    val width: Int,
    val height: Int,
    val bytes: ByteArray,
)

@Serializable
internal data class ScreenshotArtifactResult(
    @SerialName("artifact_id")
    val artifactId: String,
    val filename: String,
    @SerialName("mime_type")
    val mimeType: String,
    @SerialName("size_bytes")
    val sizeBytes: Long,
    val sha256: String,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("expires_at")
    val expiresAt: String,
    val width: Int,
    val height: Int,
    val changed: Boolean,
)

@Serializable
internal data class ArtifactChunkResult(
    @SerialName("artifact_id")
    val artifactId: String,
    val filename: String,
    @SerialName("mime_type")
    val mimeType: String,
    @SerialName("size_bytes")
    val sizeBytes: Long,
    val sha256: String,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("expires_at")
    val expiresAt: String,
    val width: Int,
    val height: Int,
    val offset: Long,
    @SerialName("next_offset")
    val nextOffset: Long,
    @SerialName("data_base64")
    val dataBase64: String,
    val eof: Boolean,
)

internal class ArtifactStoreException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
) : Exception(message)

/**
 * Android 端只保存工具生成的短期私有 Artifact，不暴露本地 HTTP 服务。
 *
 * Cloud 通过已认证的 Nexus Bridge 使用 artifact.read 分块读取；真正给 AI 客户端的公网地址由
 * NexusDock 签发。截图因此不会再作为多 MiB Base64 塞进 tool.result。
 */
internal class PhoneArtifactStore(
    private val root: File,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(File(context.cacheDir, "agentdock-artifacts"))

    private val random = SecureRandom()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    private var latestScreenshot: StoredArtifact? = null

    @Synchronized
    fun publishScreenshot(capture: CapturedScreenshot): ScreenshotArtifactResult {
        if (capture.bytes.isEmpty() || capture.bytes.size > MAX_SCREENSHOT_BYTES) {
            throw ArtifactStoreException(
                "SCREEN_CAPTURE_TOO_LARGE",
                "compressed screenshot must be between 1 byte and 2 MiB",
            )
        }
        val now = nowMs()
        ensureRoot()
        cleanupExpired(now)

        val sha256 = sha256(capture.bytes)
        val reusable = findReusableScreenshot(sha256, now)
        if (reusable != null) {
            latestScreenshot = reusable
            return reusable.toScreenshotResult(changed = false)
        }

        val artifactId = newArtifactId()
        val extension = when (capture.mimeType) {
            "image/webp" -> "webp"
            "image/jpeg" -> "jpg"
            else -> throw ArtifactStoreException("INVALID_ARTIFACT", "unsupported screenshot MIME type")
        }
        val createdAtMs = now
        val expiresAtMs = now + SCREENSHOT_RETENTION_MS
        val stored = StoredArtifact(
            artifactId = artifactId,
            filename = "phone-screenshot-$artifactId.$extension",
            mimeType = capture.mimeType,
            sizeBytes = capture.bytes.size.toLong(),
            sha256 = sha256,
            createdAtMs = createdAtMs,
            expiresAtMs = expiresAtMs,
            width = capture.width,
            height = capture.height,
        )

        val payload = payloadFile(artifactId)
        val metadata = metadataFile(artifactId)
        try {
            payload.writeBytes(capture.bytes)
            metadata.writeText(json.encodeToString(StoredArtifact.serializer(), stored))
        } catch (error: Exception) {
            payload.delete()
            metadata.delete()
            throw ArtifactStoreException(
                "ARTIFACT_STORE_FAILED",
                "could not persist screenshot artifact",
                retryable = true,
            )
        }
        latestScreenshot = stored
        trimStore()
        return stored.toScreenshotResult(changed = true)
    }

    @Synchronized
    fun readChunk(
        artifactId: String,
        offset: Long,
        maxBytes: Int,
    ): ArtifactChunkResult {
        if (!ARTIFACT_ID_PATTERN.matches(artifactId)) {
            throw ArtifactStoreException("ARTIFACT_NOT_FOUND", "artifact does not exist")
        }
        if (offset < 0 || maxBytes < 0) {
            throw ArtifactStoreException("INVALID_ARTIFACT_READ", "invalid artifact read range")
        }
        val boundedMaxBytes = minOf(maxBytes, MAX_ARTIFACT_CHUNK_BYTES)

        val stored = readMetadata(artifactId)
        if (stored.expiresAtMs <= nowMs()) {
            deleteArtifact(stored.artifactId)
            throw ArtifactStoreException("ARTIFACT_EXPIRED", "artifact has expired")
        }
        if (offset > stored.sizeBytes) {
            throw ArtifactStoreException("INVALID_ARTIFACT_READ", "artifact offset exceeds payload size")
        }
        val payload = payloadFile(artifactId)
        if (!payload.isFile || payload.length() != stored.sizeBytes) {
            throw ArtifactStoreException("ARTIFACT_CORRUPT", "artifact payload is unavailable")
        }

        // 第一块（HEAD 的 metadata-only 读取也算）先验证完整摘要，避免损坏内容离开设备。
        if (offset == 0L && sha256(payload.readBytes()) != stored.sha256) {
            throw ArtifactStoreException("ARTIFACT_CORRUPT", "artifact checksum does not match metadata")
        }

        val readBytes = minOf(boundedMaxBytes.toLong(), stored.sizeBytes - offset).toInt()
        val data = if (readBytes == 0) {
            ByteArray(0)
        } else {
            RandomAccessFile(payload, "r").use { file ->
                file.seek(offset)
                ByteArray(readBytes).also { bytes -> file.readFully(bytes) }
            }
        }
        val nextOffset = offset + data.size
        return ArtifactChunkResult(
            artifactId = stored.artifactId,
            filename = stored.filename,
            mimeType = stored.mimeType,
            sizeBytes = stored.sizeBytes,
            sha256 = stored.sha256,
            createdAt = Instant.ofEpochMilli(stored.createdAtMs).toString(),
            expiresAt = Instant.ofEpochMilli(stored.expiresAtMs).toString(),
            width = stored.width,
            height = stored.height,
            offset = offset,
            nextOffset = nextOffset,
            dataBase64 = Base64.getEncoder().encodeToString(data),
            eof = nextOffset == stored.sizeBytes,
        )
    }

    private fun ensureRoot() {
        if (!root.exists() && !root.mkdirs()) {
            throw ArtifactStoreException(
                "ARTIFACT_STORE_FAILED",
                "could not create artifact cache",
                retryable = true,
            )
        }
    }

    private fun readMetadata(artifactId: String): StoredArtifact {
        val file = metadataFile(artifactId)
        if (!file.isFile) {
            throw ArtifactStoreException("ARTIFACT_NOT_FOUND", "artifact does not exist")
        }
        return try {
            json.decodeFromString(StoredArtifact.serializer(), file.readText())
                .takeIf { it.artifactId == artifactId }
                ?: throw ArtifactStoreException("ARTIFACT_CORRUPT", "artifact metadata is invalid")
        } catch (error: ArtifactStoreException) {
            throw error
        } catch (error: Exception) {
            throw ArtifactStoreException("ARTIFACT_CORRUPT", "artifact metadata is unreadable")
        }
    }

    private fun findReusableScreenshot(sha256: String, now: Long): StoredArtifact? {
        val cached = latestScreenshot
            ?.takeIf { it.sha256 == sha256 && it.expiresAtMs > now }
            ?.takeIf { hasVerifiedPayload(it) }
        if (cached != null) return cached

        // 进程被系统回收后仍可复用缓存中的同内容 Artifact，不要求截图连续发生。
        return root.listFiles { file -> file.extension == "json" }.orEmpty()
            .asSequence()
            .mapNotNull { file ->
                runCatching {
                    json.decodeFromString(StoredArtifact.serializer(), file.readText())
                }.getOrNull()
            }
            .filter { it.sha256 == sha256 && it.expiresAtMs > now }
            .filter(::hasVerifiedPayload)
            .maxByOrNull(StoredArtifact::createdAtMs)
    }

    private fun hasVerifiedPayload(stored: StoredArtifact): Boolean {
        val payload = payloadFile(stored.artifactId)
        return payload.isFile &&
            payload.length() == stored.sizeBytes &&
            runCatching { sha256(payload.readBytes()) == stored.sha256 }.getOrDefault(false)
    }

    private fun cleanupExpired(now: Long) {
        root.listFiles { file -> file.extension == "json" }.orEmpty().forEach { file ->
            val stored = runCatching {
                json.decodeFromString(StoredArtifact.serializer(), file.readText())
            }.getOrNull()
            if (stored == null) {
                val artifactId = file.nameWithoutExtension
                if (ARTIFACT_ID_PATTERN.matches(artifactId)) deleteArtifact(artifactId) else file.delete()
            } else if (stored.expiresAtMs <= now) {
                deleteArtifact(stored.artifactId)
            }
        }
        // 写 payload 成功但 metadata 落盘前进程被杀时可能留下孤儿文件；启动后的下一次发布顺手清理。
        root.listFiles { file -> file.extension == "bin" }.orEmpty()
            .filter { file -> !metadataFile(file.nameWithoutExtension).isFile }
            .forEach(File::delete)
    }

    private fun trimStore() {
        val artifacts = root.listFiles { file -> file.extension == "json" }.orEmpty()
            .mapNotNull { file ->
                runCatching {
                    json.decodeFromString(StoredArtifact.serializer(), file.readText())
                }.getOrNull()
            }
            .sortedBy(StoredArtifact::createdAtMs)
        var total = artifacts.sumOf(StoredArtifact::sizeBytes)
        for (stored in artifacts) {
            if (total <= MAX_STORE_BYTES) break
            deleteArtifact(stored.artifactId)
            total -= stored.sizeBytes
            if (latestScreenshot?.artifactId == stored.artifactId) {
                latestScreenshot = null
            }
        }
    }

    private fun deleteArtifact(artifactId: String) {
        payloadFile(artifactId).delete()
        metadataFile(artifactId).delete()
    }

    private fun payloadFile(artifactId: String) = File(root, "$artifactId.bin")

    private fun metadataFile(artifactId: String) = File(root, "$artifactId.json")

    private fun newArtifactId(): String =
        ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    @Serializable
    private data class StoredArtifact(
        @SerialName("artifact_id")
        val artifactId: String,
        val filename: String,
        @SerialName("mime_type")
        val mimeType: String,
        @SerialName("size_bytes")
        val sizeBytes: Long,
        val sha256: String,
        @SerialName("created_at_ms")
        val createdAtMs: Long,
        @SerialName("expires_at_ms")
        val expiresAtMs: Long,
        val width: Int,
        val height: Int,
    ) {
        fun toScreenshotResult(changed: Boolean) =
            ScreenshotArtifactResult(
                artifactId = artifactId,
                filename = filename,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                sha256 = sha256,
                createdAt = Instant.ofEpochMilli(createdAtMs).toString(),
                expiresAt = Instant.ofEpochMilli(expiresAtMs).toString(),
                width = width,
                height = height,
                changed = changed,
            )
    }
}
