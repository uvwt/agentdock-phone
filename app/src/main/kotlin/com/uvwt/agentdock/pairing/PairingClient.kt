package com.uvwt.agentdock.pairing

import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.bridge.BridgeJson
import com.uvwt.agentdock.bridge.PAIR_PATH
import com.uvwt.agentdock.bridge.nexusUrl
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
internal data class PairRequest(
    val code: String,
    @SerialName("device_id")
    val deviceId: String,
    val name: String,
)

@Serializable
internal data class PairResponse(
    val node: PairedNode,
    @SerialName("device_token")
    val deviceToken: String,
)

@Serializable
internal data class PairedNode(
    val id: String,
)

internal class PairingException(message: String) : IOException(message)

internal class PairingClient(
    private val endpoint: String,
    private val httpClient: OkHttpClient,
    private val allowInsecureHttp: Boolean = BuildConfig.DEBUG,
) {
    suspend fun pair(code: String, deviceId: String, name: String): PairResponse =
        withContext(Dispatchers.IO) {
            val normalizedCode = code.trim()
            val normalizedName = name.trim()
            require(PAIRING_CODE.matches(normalizedCode)) { "pairing code must contain 6 digits" }
            require(DEVICE_ID.matches(deviceId)) { "invalid device_id" }
            require(normalizedName.codePointCount(0, normalizedName.length) in 1..100) {
                "device name must contain 1..100 characters"
            }

            val body = BridgeJson.encodeToString(
                PairRequest(
                    code = normalizedCode,
                    deviceId = deviceId,
                    name = normalizedName,
                ),
            ).toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(nexusUrl(endpoint, PAIR_PATH, allowInsecureHttp = allowInsecureHttp))
                .post(body)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.code != 201) {
                    if (response.code == 401) {
                        throw PairingException("配对码无效或已过期，请重新获取")
                    }
                    if (response.code == 409 && raw.contains("NODE_EXISTS")) {
                        throw PairingException("这台设备已存在，请先在 NexusDock 删除旧设备后重新配对")
                    }
                    if (response.code == 409 && raw.contains("NODE_QUOTA_EXCEEDED")) {
                        throw PairingException("设备数量已达到当前套餐上限，请先在 NexusDock 管理设备后再试")
                    }
                    val suffix = raw.take(300).takeIf { it.isNotBlank() }?.let { ": " + it }.orEmpty()
                    throw PairingException("NexusDock pairing failed (" + response.code + ")" + suffix)
                }
                val paired = runCatching {
                    BridgeJson.decodeFromString<PairResponse>(raw)
                }.getOrElse { error ->
                    throw PairingException(
                        "NexusDock returned an invalid pairing response: " + error.message,
                    )
                }
                if (paired.node.id.isBlank() || paired.deviceToken.isBlank()) {
                    throw PairingException("NexusDock returned an incomplete pairing response")
                }
                paired
            }
        }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        val PAIRING_CODE = Regex("^\\d{6}$")
        val DEVICE_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{7,127}$")
    }
}
