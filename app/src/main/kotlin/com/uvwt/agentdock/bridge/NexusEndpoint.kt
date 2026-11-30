package com.uvwt.agentdock.bridge

import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.OfficialLinks
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val OFFICIAL_NEXUS_ENDPOINT = "https://mcp.nexusdock.co"
internal const val PAIR_PATH = "/v1/nodes/pair"
internal const val CONNECT_PATH = "/v1/nodes/connect"
internal const val SELF_HOSTED_CONSOLE_PATH = "/ui/"

/**
 * 校验并规范化 NexusDock 源地址（Origin）。
 *
 * 空白输入会回退到 [defaultEndpoint]；非空输入必须是纯 Origin，不能携带路径、
 * 查询参数、锚点或用户信息。Release 构建默认禁止明文 http://，仅 Debug 构建允许
 * 用于本机或局域网调试。
 */
internal fun normalizeNexusEndpoint(
    input: String?,
    defaultEndpoint: String = BuildConfig.NEXUS_ENDPOINT,
    allowInsecureHttp: Boolean = BuildConfig.DEBUG,
): String {
    val raw = input?.trim().orEmpty().ifEmpty { defaultEndpoint.trim() }
    val origin = parseNexusOrigin(raw, allowInsecureHttp = allowInsecureHttp)
    return origin.toOriginString()
}

internal fun nexusUrl(
    endpoint: String,
    path: String,
    allowInsecureHttp: Boolean = BuildConfig.DEBUG,
): HttpUrl {
    val origin = parseNexusOrigin(endpoint, allowInsecureHttp = allowInsecureHttp)
    return origin.newBuilder()
        .encodedPath(path)
        .query(null)
        .fragment(null)
        .build()
}

internal fun isOfficialNexusEndpoint(
    endpoint: String,
    allowInsecureHttp: Boolean = BuildConfig.DEBUG,
): Boolean {
    val normalized = runCatching {
        parseNexusOrigin(endpoint, allowInsecureHttp = allowInsecureHttp).toOriginString()
    }.getOrNull() ?: return false
    return normalized == OFFICIAL_NEXUS_ENDPOINT
}

internal fun nexusEndpointDisplayLabel(
    endpoint: String,
    allowInsecureHttp: Boolean = BuildConfig.DEBUG,
): String {
    val parsed = runCatching {
        parseNexusOrigin(endpoint, allowInsecureHttp = allowInsecureHttp)
    }.getOrNull() ?: return endpoint.trim()

    if (parsed.toOriginString() == OFFICIAL_NEXUS_ENDPOINT) {
        return "NexusDock 官方云端"
    }
    val hostPort = formatHostPort(parsed)
    return if (parsed.scheme == "http") {
        "http://$hostPort"
    } else {
        hostPort
    }
}

internal fun nexusDevicesManagementUrl(
    endpoint: String,
    allowInsecureHttp: Boolean = BuildConfig.DEBUG,
): String {
    val origin = parseNexusOrigin(endpoint, allowInsecureHttp = allowInsecureHttp)
    if (origin.toOriginString() == OFFICIAL_NEXUS_ENDPOINT) {
        return OfficialLinks.NEXUSDOCK_DEVICES
    }
    return origin.newBuilder()
        .encodedPath(SELF_HOSTED_CONSOLE_PATH)
        .query(null)
        .fragment(null)
        .build()
        .toString()
}

private fun parseNexusOrigin(
    raw: String,
    allowInsecureHttp: Boolean,
): HttpUrl {
    val trimmed = raw.trim()
    require(trimmed.isNotEmpty()) {
        "请输入有效的服务器地址，例如 https://selfhosted.nexusdock.co"
    }

    val parsed = trimmed.toHttpUrlOrNull()
        ?: throw IllegalArgumentException(
            "服务器地址格式无效，请输入完整地址，例如 https://selfhosted.nexusdock.co",
        )

    if (parsed.scheme != "https" && !allowInsecureHttp) {
        throw IllegalArgumentException("正式版本仅支持 https:// 服务器地址")
    }
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
        throw IllegalArgumentException("服务器地址不能包含用户名或密码")
    }
    // 允许最多一个尾随斜杠（OkHttp 解析为 "/"），拒绝双斜杠、路径、查询参数或锚点。
    if (parsed.encodedPath != "/" || parsed.query != null || parsed.fragment != null) {
        throw IllegalArgumentException(
            "服务器地址只能填写协议与域名（Origin），不能包含路径、查询参数或锚点",
        )
    }
    return parsed.newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .build()
}

private fun HttpUrl.toOriginString(): String = toString().removeSuffix("/")

private fun formatHostPort(url: HttpUrl): String {
    val host = if (url.host.contains(':')) "[${url.host}]" else url.host
    val isDefaultPort =
        (url.scheme == "https" && url.port == 443) ||
            (url.scheme == "http" && url.port == 80)
    return if (isDefaultPort) host else "$host:${url.port}"
}
