package com.uvwt.agentdock.runtime

import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal val INPUT_KEYS = setOf(
    "back",
    "home",
    "recents",
    "enter",
    "notifications",
    "quick_settings",
    "lock_screen",
    "volume_up",
    "volume_down",
    "volume_mute",
)

internal const val MAX_APP_LIST_ENTRIES = 500
internal const val MAX_FILE_BYTES = 2 shl 20
internal const val MAX_FILE_LIST_ENTRIES = 500
internal const val MAX_NOTIFICATION_ITEMS = 100
internal const val MIN_NOTIFICATION_WAIT_MS = 1_000L
internal const val MAX_NOTIFICATION_WAIT_MS = 60_000L
internal const val DEFAULT_SHELL_TIMEOUT_MS = 10_000L
internal const val MIN_SHELL_TIMEOUT_MS = 1_000L
internal const val MAX_SHELL_TIMEOUT_MS = 60_000L
internal const val DEFAULT_SHELL_MAX_OUTPUT_BYTES = 256 * 1024
internal const val MIN_SHELL_MAX_OUTPUT_BYTES = 1_024
internal const val MAX_SHELL_MAX_OUTPUT_BYTES = 1 * 1024 * 1024
internal const val MAX_SHELL_COMMAND_LENGTH = 512
internal const val MAX_SHELL_ARGS = 64
internal const val MAX_SHELL_ARG_BYTES = 4_096
internal const val MAX_SHELL_TOTAL_ARG_BYTES = 32_768
internal const val DEFAULT_KEYGUARD_DISMISS_TIMEOUT_MS = 15_000L
internal const val MIN_KEYGUARD_DISMISS_TIMEOUT_MS = 1_000L
internal const val MAX_KEYGUARD_DISMISS_TIMEOUT_MS = 60_000L

private const val MAX_FILE_NAME_LENGTH = 128
private const val MAX_MIME_TYPE_LENGTH = 127
private const val MAX_PACKAGE_NAME_LENGTH = 255
private val PACKAGE_NAME_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
private val MIME_TYPE_PATTERN = Regex("^[a-z]+/[a-z0-9][a-z0-9.+-]*$")
private val SHELL_COMMAND_PATTERN = Regex("^[A-Za-z0-9_./:+-]+$")

internal fun isValidPackageName(value: String): Boolean =
    value.length <= MAX_PACKAGE_NAME_LENGTH && PACKAGE_NAME_PATTERN.matches(value)

@Serializable
internal data class DeviceWakeResult(
    @SerialName("screen_on")
    val screenOn: Boolean,
    val locked: Boolean,
)

@Serializable
internal data class DeviceDismissKeyguardCall(
    @SerialName("timeout_ms")
    val timeoutMs: Long = DEFAULT_KEYGUARD_DISMISS_TIMEOUT_MS,
)

@Serializable
internal data class DeviceDismissKeyguardResult(
    val outcome: String,
    @SerialName("screen_on")
    val screenOn: Boolean,
    val locked: Boolean,
    @SerialName("credential_required")
    val credentialRequired: Boolean,
)

@Serializable
internal data class UiBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

@Serializable
internal data class UiNode(
    @SerialName("node_id")
    val nodeId: Int,
    @SerialName("parent_id")
    val parentId: Int? = null,
    val children: List<Int>,
    val text: String? = null,
    @SerialName("content_description")
    val contentDescription: String? = null,
    @SerialName("class_name")
    val className: String? = null,
    @SerialName("view_id")
    val viewId: String? = null,
    @SerialName("package_name")
    val packageName: String? = null,
    val bounds: UiBounds,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean,
    val selected: Boolean,
    val focused: Boolean,
    val checked: Boolean,
    val password: Boolean,
)

@Serializable
internal data class UiSnapshotResult(
    @SerialName("snapshot_id")
    val snapshotId: String,
    @SerialName("package_name")
    val packageName: String? = null,
    @SerialName("window_id")
    val windowId: Int,
    val truncated: Boolean,
    val nodes: List<UiNode>,
)

@Serializable
internal data class UiClickCall(
    @SerialName("snapshot_id")
    val snapshotId: String,
    @SerialName("ui_node_id")
    val nodeId: Int,
)

@Serializable
internal data class UiInputCall(
    @SerialName("snapshot_id")
    val snapshotId: String,
    @SerialName("ui_node_id")
    val nodeId: Int,
    val text: String,
)

@Serializable
internal data class UiScrollCall(
    @SerialName("snapshot_id")
    val snapshotId: String,
    @SerialName("ui_node_id")
    val nodeId: Int,
    val direction: String,
)

@Serializable
internal data class InputTapCall(
    val x: Int,
    val y: Int,
)

@Serializable
internal data class InputSwipeCall(
    @SerialName("start_x")
    val startX: Int,
    @SerialName("start_y")
    val startY: Int,
    @SerialName("end_x")
    val endX: Int,
    @SerialName("end_y")
    val endY: Int,
    @SerialName("duration_ms")
    val durationMs: Long = 300,
)

@Serializable
internal data class InputKeyCall(
    val key: String,
)

@Serializable
internal data class InputLongPressCall(
    val x: Int,
    val y: Int,
    @SerialName("duration_ms")
    val durationMs: Long = 600,
)

@Serializable
internal data class InputDoubleTapCall(
    val x: Int,
    val y: Int,
)

@Serializable
internal data class InputTextCall(
    val text: String,
    val mode: String = "replace",
    val submit: Boolean = false,
)

@Serializable
internal data class FocusedElement(
    @SerialName("class_name")
    val className: String? = null,
    @SerialName("view_id")
    val viewId: String? = null,
    val text: String? = null,
    val editable: Boolean,
    val password: Boolean,
    val bounds: UiBounds,
)

@Serializable
internal data class UiStateResult(
    @SerialName("accessibility_enabled")
    val accessibilityEnabled: Boolean,
    @SerialName("package_name")
    val packageName: String? = null,
    @SerialName("activity_name")
    val activityName: String? = null,
    @SerialName("screen_on")
    val screenOn: Boolean,
    val locked: Boolean,
    @SerialName("keyboard_visible")
    val keyboardVisible: Boolean,
    val orientation: String,
    val focused: FocusedElement? = null,
)

@Serializable
internal data class UiLongClickCall(
    @SerialName("snapshot_id")
    val snapshotId: String,
    @SerialName("ui_node_id")
    val nodeId: Int,
)

@Serializable
internal data class ClipboardSetCall(
    val text: String,
    val paste: Boolean = false,
)

@Serializable
internal data class AppEntry(
    @SerialName("package_name")
    val packageName: String,
    val label: String,
    val system: Boolean,
)

@Serializable
internal data class AppListResult(
    val apps: List<AppEntry>,
    val truncated: Boolean,
)

@Serializable
internal data class AppLaunchCall(
    @SerialName("package_name")
    val packageName: String,
)

@Serializable
internal data class UrlOpenCall(
    val url: String,
)

@Serializable
internal data class ScreenCaptureCall(
    val format: String = "webp",
    @SerialName("max_dimension")
    val maxDimension: Int = 1080,
    val quality: Int = 75,
)

@Serializable
internal data class FileEntry(
    @SerialName("file_id")
    val fileId: String,
    val name: String,
    @SerialName("mime_type")
    val mimeType: String,
    @SerialName("size_bytes")
    val sizeBytes: Long,
    val location: String,
    @SerialName("modified_at_ms")
    val modifiedAtMs: Long,
)

@Serializable
internal data class FileListResult(
    val files: List<FileEntry>,
    val truncated: Boolean,
)

@Serializable
internal data class FilePushCall(
    val name: String,
    @SerialName("mime_type")
    val mimeType: String,
    @SerialName("data_base64")
    val dataBase64: String,
)

@Serializable
internal data class FilePushResult(val file: FileEntry)

@Serializable
internal data class FilePullCall(
    @SerialName("file_id")
    val fileId: String,
)

@Serializable
internal data class FilePullResult(
    val file: FileEntry,
    @SerialName("data_base64")
    val dataBase64: String,
)

@Serializable
internal data class FileDeleteCall(
    @SerialName("file_id")
    val fileId: String,
)

@Serializable
internal data class NotificationEntry(
    val key: String,
    @SerialName("package_name")
    val packageName: String,
    val title: String? = null,
    val text: String? = null,
    @SerialName("sub_text")
    val subText: String? = null,
    @SerialName("posted_at_ms")
    val postedAtMs: Long,
    val ongoing: Boolean,
    val category: String? = null,
)

@Serializable
internal data class NotificationListResult(
    val notifications: List<NotificationEntry>,
    val truncated: Boolean,
)

@Serializable
internal data class NotificationWaitCall(
    @SerialName("timeout_ms")
    val timeoutMs: Long = 30_000,
    @SerialName("package_name")
    val packageName: String? = null,
)

@Serializable
internal data class NotificationWaitResult(val notification: NotificationEntry)

@Serializable
internal data class ShellExecCall(
    val command: String,
    val args: List<String> = emptyList(),
    @SerialName("timeout_ms")
    val timeoutMs: Long = DEFAULT_SHELL_TIMEOUT_MS,
    @SerialName("max_output_bytes")
    val maxOutputBytes: Int = DEFAULT_SHELL_MAX_OUTPUT_BYTES,
)

@Serializable
internal data class ShellExecResult(
    @SerialName("exit_code")
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    @SerialName("timed_out")
    val timedOut: Boolean,
    @SerialName("stdout_truncated")
    val stdoutTruncated: Boolean,
    @SerialName("stderr_truncated")
    val stderrTruncated: Boolean,
)

@Serializable
internal data class ActionResult(val success: Boolean)

internal object PhoneRuntimeValidation {
    fun validateNodeCall(snapshotId: String, nodeId: Int) {
        require(snapshotId.isNotBlank()) { "snapshot_id is required" }
        require(nodeId > 0) { "ui_node_id must be positive" }
    }

    fun validateUiInput(call: UiInputCall) {
        validateNodeCall(call.snapshotId, call.nodeId)
        require(call.text.length <= 20_000) { "text is too long" }
    }

    fun validateUiScroll(call: UiScrollCall) {
        validateNodeCall(call.snapshotId, call.nodeId)
        require(call.direction == "forward" || call.direction == "backward") {
            "direction must be forward or backward"
        }
    }

    fun validateInputSwipe(call: InputSwipeCall) {
        require(call.durationMs in 50..10_000) { "duration_ms must be between 50 and 10000" }
    }

    fun validateInputLongPress(call: InputLongPressCall) {
        require(call.durationMs in 300..10_000) { "duration_ms must be between 300 and 10000" }
    }

    fun validateInputKey(call: InputKeyCall) {
        require(call.key in INPUT_KEYS) { "unsupported key" }
    }

    fun validateInputText(call: InputTextCall) {
        require(call.mode == "replace" || call.mode == "append") { "mode must be replace or append" }
        require(call.text.length <= 20_000) { "text is too long" }
    }

    fun validateDismissKeyguard(call: DeviceDismissKeyguardCall) {
        require(call.timeoutMs in MIN_KEYGUARD_DISMISS_TIMEOUT_MS..MAX_KEYGUARD_DISMISS_TIMEOUT_MS) {
            "timeout_ms is out of range"
        }
    }

    fun validateScreenCapture(call: ScreenCaptureCall) {
        require(call.format == "webp" || call.format == "jpeg") { "format must be webp or jpeg" }
        require(call.maxDimension in 320..1440) { "max_dimension must be between 320 and 1440" }
        require(call.quality in 40..90) { "quality must be between 40 and 90" }
    }

    fun validateAppLaunch(call: AppLaunchCall) {
        require(isValidPackageName(call.packageName)) { "package_name is invalid" }
    }

    fun validateUrl(call: UrlOpenCall) {
        val parsed = runCatching { java.net.URI(call.url) }.getOrNull()
        require(call.url.length in 1..2048 && parsed != null && parsed.host?.isNotBlank() == true) {
            "url must be an absolute http:// or https:// URL"
        }
        require(parsed!!.scheme == "http" || parsed.scheme == "https") { "url must use http:// or https://" }
    }

    fun validateNotificationWait(call: NotificationWaitCall) {
        require(call.timeoutMs in MIN_NOTIFICATION_WAIT_MS..MAX_NOTIFICATION_WAIT_MS) {
            "timeout_ms is out of range"
        }
        require(call.packageName == null || isValidPackageName(call.packageName)) {
            "package_name is invalid"
        }
    }

    fun validateShell(call: ShellExecCall) {
        require(
            call.command.isNotEmpty() &&
                call.command.length <= MAX_SHELL_COMMAND_LENGTH &&
                SHELL_COMMAND_PATTERN.matches(call.command),
        ) {
            "command must be an executable name or path without whitespace or shell syntax"
        }
        require(call.args.size <= MAX_SHELL_ARGS) { "too many args" }
        require(call.args.all {
            it.toByteArray(StandardCharsets.UTF_8).size <= MAX_SHELL_ARG_BYTES && 0.toChar() !in it
        }) {
            "one or more args are too large or contain NUL"
        }
        require(call.args.sumOf { it.toByteArray(StandardCharsets.UTF_8).size } <= MAX_SHELL_TOTAL_ARG_BYTES) {
            "combined args are too large"
        }
        require(call.timeoutMs in MIN_SHELL_TIMEOUT_MS..MAX_SHELL_TIMEOUT_MS) { "timeout_ms is out of range" }
        require(call.maxOutputBytes in MIN_SHELL_MAX_OUTPUT_BYTES..MAX_SHELL_MAX_OUTPUT_BYTES) {
            "max_output_bytes is out of range"
        }
    }

    fun validateFileName(name: String) {
        require(name.isNotEmpty() && name.codePointCount(0, name.length) <= MAX_FILE_NAME_LENGTH) {
            "invalid file name"
        }
        require(!name.startsWith(".")) { "name must not start with a dot" }
        require(name.none { it.code < 32 || it.code == 127 || it == '/' || it == '\\' }) {
            "name must not contain path separators or control characters"
        }
    }

    fun validateMimeType(mimeType: String) {
        require(mimeType.length <= MAX_MIME_TYPE_LENGTH && MIME_TYPE_PATTERN.matches(mimeType)) {
            "invalid mime_type"
        }
    }

    fun decodeFileData(encoded: String): ByteArray {
        val data = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("data_base64 is invalid")
        }
        require(data.isNotEmpty() && data.size <= MAX_FILE_BYTES) { "file must be between 1 byte and 2 MiB" }
        return data
    }
}
