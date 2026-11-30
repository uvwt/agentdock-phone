package com.uvwt.agentdock.storage

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.bridge.normalizeNexusEndpoint
import java.util.UUID

internal class DeviceIdentityStore internal constructor(
    private val preferences: SharedPreferences,
    private val defaultEndpoint: String = BuildConfig.NEXUS_ENDPOINT,
    private val allowInsecureHttp: Boolean = BuildConfig.DEBUG,
) {
    constructor(context: Context) : this(
        preferences = context.applicationContext.getSharedPreferences(
            PREFERENCES,
            Context.MODE_PRIVATE,
        ),
    )

    val deviceId: String
        get() {
            preferences.getString(KEY_DEVICE_ID, null)?.let { return it }
            val generated = "android_" + UUID.randomUUID().toString().replace("-", "")
            preferences.edit().putString(KEY_DEVICE_ID, generated).apply()
            return generated
        }

    val deviceName: String
        get() = listOf(Build.MANUFACTURER, Build.MODEL)
            .map(String::trim)
            .filter(String::isNotBlank)
            .joinToString(" ")
            .ifBlank { "Android device" }
            .take(100)

    var nodeId: String?
        get() = preferences.getString(KEY_NODE_ID, null)
        set(value) {
            preferences.edit().apply {
                if (value == null) remove(KEY_NODE_ID) else putString(KEY_NODE_ID, value)
            }.apply()
        }

    /**
     * 用户显式保存的自托管服务器地址；未配置自定义地址时返回 null。
     */
    val customNexusEndpoint: String?
        get() {
            val saved = preferences.getString(KEY_NEXUS_ENDPOINT, null)?.trim()
            if (saved.isNullOrEmpty()) return null
            val normalized = runCatching {
                normalizeNexusEndpoint(
                    input = saved,
                    defaultEndpoint = defaultEndpoint,
                    allowInsecureHttp = allowInsecureHttp,
                )
            }.getOrNull() ?: return null
            val resolvedDefault = resolvedDefaultEndpoint()
            return normalized.takeIf { it != resolvedDefault }
        }

    /**
     * 当前生效的 NexusDock 源地址；未配置自定义地址时回退到构建默认值。
     */
    var nexusEndpoint: String
        get() = customNexusEndpoint ?: resolvedDefaultEndpoint()
        set(value) {
            val normalized = normalizeNexusEndpoint(
                input = value,
                defaultEndpoint = defaultEndpoint,
                allowInsecureHttp = allowInsecureHttp,
            )
            val resolvedDefault = resolvedDefaultEndpoint()
            preferences.edit().apply {
                if (normalized == resolvedDefault) {
                    remove(KEY_NEXUS_ENDPOINT)
                } else {
                    putString(KEY_NEXUS_ENDPOINT, normalized)
                }
            }.apply()
        }

    fun resetNexusEndpoint() {
        preferences.edit().remove(KEY_NEXUS_ENDPOINT).apply()
    }

    /**
     * 清除本地配对状态；默认保留已选服务器地址，便于自托管用户重新配对或按需切换。
     */
    fun clearPairing(resetEndpoint: Boolean = false) {
        preferences.edit().apply {
            remove(KEY_NODE_ID)
            if (resetEndpoint) {
                remove(KEY_NEXUS_ENDPOINT)
            }
        }.apply()
    }

    private fun resolvedDefaultEndpoint(): String =
        normalizeNexusEndpoint(
            input = null,
            defaultEndpoint = defaultEndpoint,
            allowInsecureHttp = allowInsecureHttp,
        )

    private companion object {
        const val PREFERENCES = "agentdock_identity"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_NODE_ID = "node_id"
        const val KEY_NEXUS_ENDPOINT = "nexus_endpoint"
    }
}
