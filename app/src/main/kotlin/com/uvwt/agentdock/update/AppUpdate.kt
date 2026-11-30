package com.uvwt.agentdock.update

import android.content.Context
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.OfficialLinks
import androidx.core.content.edit
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

private const val PREFS_NAME = "agentdock_update_check"
private const val KEY_LAST_ATTEMPT_AT = "last_attempt_at"
private const val KEY_LATEST_VERSION_CODE = "latest_version_code"
private const val KEY_LATEST_VERSION_NAME = "latest_version_name"
private const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

internal sealed interface UpdateCheckState {
    data object Disabled : UpdateCheckState
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class Current(val versionName: String) : UpdateCheckState
    data class Available(val versionName: String, val versionCode: Int) : UpdateCheckState
    data class Failed(val message: String) : UpdateCheckState
}

internal data class AndroidReleaseInfo(
    val versionName: String,
    val versionCode: Int,
)

@Serializable
private data class AndroidLatestManifest(
    @SerialName("version_name")
    val versionName: String,
    @SerialName("version_code")
    val versionCode: Int,
)

internal class AndroidReleaseClient(
    private val httpClient: OkHttpClient,
    private val manifestUrl: String = OfficialLinks.ANDROID_UPDATE_MANIFEST,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun latest(): AndroidReleaseInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(manifestUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("更新元数据请求失败：HTTP \${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val manifest = runCatching {
                json.decodeFromString<AndroidLatestManifest>(body)
            }.getOrElse {
                throw IOException("更新元数据格式无效", it)
            }
            if (manifest.versionCode <= 0 || manifest.versionName.isBlank()) {
                throw IOException("更新元数据缺少有效版本")
            }
            AndroidReleaseInfo(
                versionName = manifest.versionName.trim(),
                versionCode = manifest.versionCode,
            )
        }
    }
}

internal class AppUpdateService(
    context: Context,
    httpClient: OkHttpClient,
    private val enabled: Boolean = !BuildConfig.DEBUG,
    private val now: () -> Long = System::currentTimeMillis,
    manifestUrl: String = OfficialLinks.ANDROID_UPDATE_MANIFEST,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val releaseClient = AndroidReleaseClient(httpClient, manifestUrl)

    fun initialState(
        currentVersionCode: Int,
        currentVersionName: String,
    ): UpdateCheckState {
        if (!enabled) return UpdateCheckState.Disabled

        val latestCode = prefs.getInt(KEY_LATEST_VERSION_CODE, 0)
        val latestName = prefs.getString(KEY_LATEST_VERSION_NAME, null).orEmpty()
        return when {
            latestCode > currentVersionCode && latestName.isNotBlank() ->
                UpdateCheckState.Available(latestName, latestCode)
            prefs.getLong(KEY_LAST_ATTEMPT_AT, 0L) > 0L ->
                UpdateCheckState.Current(currentVersionName)
            else -> UpdateCheckState.Idle
        }
    }

    fun shouldCheckAutomatically(): Boolean {
        if (!enabled) return false
        val lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT_AT, 0L)
        return lastAttempt <= 0L || now() - lastAttempt >= AUTO_CHECK_INTERVAL_MS
    }

    suspend fun check(
        currentVersionCode: Int,
        currentVersionName: String,
    ): UpdateCheckState {
        if (!enabled) return UpdateCheckState.Disabled

        // 无论成功失败都记录尝试时间，避免网络异常时每次启动都重复请求。
        prefs.edit { putLong(KEY_LAST_ATTEMPT_AT, now()) }

        val latest = runCatching { releaseClient.latest() }
            .getOrElse { error ->
                return UpdateCheckState.Failed(error.message ?: "更新检查失败")
            }

        prefs.edit {
            putInt(KEY_LATEST_VERSION_CODE, latest.versionCode)
            putString(KEY_LATEST_VERSION_NAME, latest.versionName)
        }

        return classifyUpdate(
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName,
            latest = latest,
        )
    }
}

internal fun classifyUpdate(
    currentVersionCode: Int,
    currentVersionName: String,
    latest: AndroidReleaseInfo,
): UpdateCheckState =
    if (latest.versionCode > currentVersionCode) {
        UpdateCheckState.Available(latest.versionName, latest.versionCode)
    } else {
        UpdateCheckState.Current(currentVersionName)
    }
