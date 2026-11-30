package com.uvwt.agentdock.files

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import com.uvwt.agentdock.accessibility.UiAutomationException
import com.uvwt.agentdock.runtime.FileDeleteCall
import com.uvwt.agentdock.runtime.FileEntry
import com.uvwt.agentdock.runtime.FileListResult
import com.uvwt.agentdock.runtime.FilePullCall
import com.uvwt.agentdock.runtime.FilePullResult
import com.uvwt.agentdock.runtime.FilePushCall
import com.uvwt.agentdock.runtime.FilePushResult
import com.uvwt.agentdock.runtime.MAX_FILE_BYTES
import com.uvwt.agentdock.runtime.MAX_FILE_LIST_ENTRIES
import com.uvwt.agentdock.runtime.PhoneRuntimeValidation
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 受限文件操作：只读写 AgentDock 自己通过 MediaStore 创建、位于 AgentDock 子目录中的文件。
 *
 * 不申请 MANAGE_EXTERNAL_STORAGE / READ_MEDIA_*：Android 10+ 分区存储下，应用无需权限即可
 * 插入并读写自己拥有的 MediaStore 条目，而看不到其他应用的文件。这让“把图片放进相册供上传”
 * 可行，同时远程 AI 无法借此读取整个手机存储。查询另外按所有者包名与目录过滤，作为纵深防御。
 */
internal class FileStore(private val context: Context) {
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    fun isAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    suspend fun list(): FileListResult =
        withContext(Dispatchers.IO) {
            if (!isAvailable()) throw storageUnavailable()
            val files = FileCollection.entries.flatMap { queryOwned(it, idFilter = null) }
                .sortedByDescending { it.modifiedAtMs }
            FileListResult(files = files.take(MAX_FILE_LIST_ENTRIES), truncated = files.size > MAX_FILE_LIST_ENTRIES)
        }

    suspend fun push(call: FilePushCall): FilePushResult =
        withContext(Dispatchers.IO) {
            if (!isAvailable()) throw storageUnavailable()
            val data = PhoneRuntimeValidation.decodeFileData(call.dataBase64)
            val collection = collectionForMimeType(call.mimeType)
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, call.name)
                put(MediaStore.MediaColumns.MIME_TYPE, call.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, collection.relativePath)
                // IS_PENDING 让写入完成前其他应用看不到半截文件。
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection.contentUri(), values)
                ?: throw UiAutomationException("FILE_WRITE_FAILED", "Android refused to create the file", retryable = true)
            try {
                val output = resolver.openOutputStream(uri)
                    ?: throw UiAutomationException("FILE_WRITE_FAILED", "could not open the new file", retryable = true)
                output.use { it.write(data) }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
            val entry = queryOwned(collection, idFilter = ContentUris.parseId(uri)).firstOrNull()
                ?: throw UiAutomationException("FILE_WRITE_FAILED", "the new file is not visible after writing", retryable = true)
            FilePushResult(file = entry)
        }

    suspend fun pull(call: FilePullCall): FilePullResult =
        withContext(Dispatchers.IO) {
            if (!isAvailable()) throw storageUnavailable()
            val (collection, id) = requireFileId(call.fileId)
            val entry = requireOwned(collection, id)
            if (entry.sizeBytes > MAX_FILE_BYTES) {
                throw UiAutomationException("FILE_TOO_LARGE", "file exceeds the 2 MiB transfer limit")
            }
            val input = context.contentResolver.openInputStream(ContentUris.withAppendedId(collection.contentUri(), id))
                ?: throw UiAutomationException("FILE_NOT_FOUND", "file is no longer readable")
            // 按上限读取，文件在查询后被外部改大时也不会把超限数据塞进协议消息。
            val data = input.use { readAtMost(it, MAX_FILE_BYTES + 1) }
            if (data.size > MAX_FILE_BYTES) {
                throw UiAutomationException("FILE_TOO_LARGE", "file exceeds the 2 MiB transfer limit")
            }
            FilePullResult(
                file = entry.copy(sizeBytes = data.size.toLong()),
                dataBase64 = Base64.getEncoder().encodeToString(data),
            )
        }

    suspend fun delete(call: FileDeleteCall) =
        withContext(Dispatchers.IO) {
            if (!isAvailable()) throw storageUnavailable()
            val (collection, id) = requireFileId(call.fileId)
            requireOwned(collection, id)
            val deleted = context.contentResolver.delete(ContentUris.withAppendedId(collection.contentUri(), id), null, null)
            if (deleted != 1) {
                throw UiAutomationException("FILE_NOT_FOUND", "file no longer exists")
            }
        }

    private fun storageUnavailable() =
        UiAutomationException("FILE_STORAGE_UNAVAILABLE", "file operations require Android 10 or newer")

    private fun requireFileId(fileId: String): Pair<FileCollection, Long> =
        parseFileId(fileId) ?: throw UiAutomationException("INVALID_REQUEST", "invalid file_id")

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun requireOwned(collection: FileCollection, id: Long): FileEntry =
        queryOwned(collection, idFilter = id).firstOrNull()
            ?: throw UiAutomationException("FILE_NOT_FOUND", "file does not exist or was not created by AgentDock")

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryOwned(collection: FileCollection, idFilter: Long?): List<FileEntry> {
        val selection = buildString {
            append("${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?")
            if (idFilter != null) append(" AND ${MediaStore.MediaColumns._ID} = ?")
        }
        val arguments = listOfNotNull(collection.relativePath, context.packageName, idFilter?.toString()).toTypedArray()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val entries = ArrayList<FileEntry>()
        val cursor = context.contentResolver.query(collection.contentUri(), projection, selection, arguments, null)
            ?: return entries
        try {
            while (cursor.moveToNext()) {
                val entry = FileEntry(
                    fileId = "${collection.prefix}:${cursor.getLong(0)}",
                    name = cursor.getString(1).orEmpty(),
                    mimeType = cursor.getString(2) ?: "application/octet-stream",
                    sizeBytes = cursor.getLong(3),
                    location = collection.relativePath.trimEnd('/'),
                    modifiedAtMs = cursor.getLong(4) * 1000,
                )
                // 其他来源（例如用户手动改名）产生的非法名称不进入协议，Server 会严格拒收。
                if (isProtocolSafe(entry)) {
                    entries += entry
                }
            }
        } finally {
            cursor.close()
        }
        return entries
    }

    private fun isProtocolSafe(entry: FileEntry): Boolean =
        runCatching {
            PhoneRuntimeValidation.validateFileName(entry.name)
            PhoneRuntimeValidation.validateMimeType(entry.mimeType)
        }.isSuccess
}

internal enum class FileCollection(val prefix: String, val relativePath: String) {
    IMAGE("image", "Pictures/AgentDock/"),
    VIDEO("video", "Movies/AgentDock/"),
    DOWNLOAD("download", "Download/AgentDock/"),
    ;

    @RequiresApi(Build.VERSION_CODES.Q)
    fun contentUri(): Uri =
        when (this) {
            IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            DOWNLOAD -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
}

/** 图片进相册、视频进影片目录，这样其他应用的系统选择器能直接选到；其余类型放 Download。 */
internal fun collectionForMimeType(mimeType: String): FileCollection =
    when {
        mimeType.startsWith("image/") -> FileCollection.IMAGE
        mimeType.startsWith("video/") -> FileCollection.VIDEO
        else -> FileCollection.DOWNLOAD
    }

internal fun parseFileId(fileId: String): Pair<FileCollection, Long>? {
    val prefix = fileId.substringBefore(':', missingDelimiterValue = "")
    val id = fileId.substringAfter(':', missingDelimiterValue = "").toLongOrNull() ?: return null
    val collection = FileCollection.entries.firstOrNull { it.prefix == prefix } ?: return null
    return if (id > 0) collection to id else null
}

/** InputStream.readNBytes 在 Android 上需要 API 33；这里手动做有上限的读取。 */
internal fun readAtMost(input: InputStream, limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (output.size() < limit) {
        val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
