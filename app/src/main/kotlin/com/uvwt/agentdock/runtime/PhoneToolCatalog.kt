package com.uvwt.agentdock.runtime

import android.content.Context
import com.uvwt.agentdock.accessibility.AccessibilityServiceHolder
import com.uvwt.agentdock.accessibility.UiAutomationController
import com.uvwt.agentdock.accessibility.UiAutomationException
import com.uvwt.agentdock.accessibility.UiStateReader
import com.uvwt.agentdock.apps.AppCatalog
import com.uvwt.agentdock.artifacts.ArtifactChunkResult
import com.uvwt.agentdock.artifacts.ArtifactStoreException
import com.uvwt.agentdock.artifacts.PhoneArtifactStore
import com.uvwt.agentdock.bridge.BridgeJson
import com.uvwt.agentdock.bridge.ToolDescriptor
import com.uvwt.agentdock.files.FileStore
import com.uvwt.agentdock.notifications.NotificationHub
import com.uvwt.agentdock.shizuku.ShizukuException
import com.uvwt.agentdock.shizuku.ShizukuRuntime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

internal class ToolInvocationException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
    val details: JsonObject? = null,
) : RuntimeException(message)

internal class PhoneToolCatalog(
    context: Context,
    private val status: suspend () -> PhoneDeviceStatus,
) {
    private val ui by lazy(::UiAutomationController)
    private val uiState by lazy { UiStateReader(context.applicationContext) }
    private val apps by lazy { AppCatalog(context.applicationContext) }
    private val files by lazy { FileStore(context.applicationContext) }
    private val artifacts by lazy { PhoneArtifactStore(context.applicationContext) }
    private val screenshotPolicy = ScreenshotRequestPolicy()

    val descriptors: List<ToolDescriptor> = phoneToolDescriptors()

    /** node.hello advertises everything this build implements. Runtime permission readiness is separate. */
    val capabilities: List<String> = descriptors.map(ToolDescriptor::name)

    /**
     * Current capabilities deliberately vary with Android permission/runtime state without changing the
     * Tool Schema contract. Granting Accessibility or notification access does not require a Cloud schema
     * special case; callers can inspect phone_device_status before invoking an optional tool.
     */
    fun currentCapabilities(): List<String> {
        val current = linkedSetOf(
            PHONE_DEVICE_STATUS,
            PHONE_UI_STATE,
            PHONE_APP_LIST,
        )
        if (AccessibilityServiceHolder.isConnected()) {
            current += ACCESSIBILITY_TOOLS
        }
        if (AccessibilityServiceHolder.canTakeScreenshot()) {
            current += PHONE_SCREENSHOT
        }
        if (files.isAvailable()) {
            current += FILE_TOOLS
        }
        if (NotificationHub.isConnected()) {
            current += NOTIFICATION_TOOLS
        }
        if (ShizukuRuntime.isReady()) {
            current += PHONE_SHELL_EXEC
        }
        return capabilities.filter(current::contains)
    }

    fun readArtifact(
        artifactId: String,
        offset: Long,
        maxBytes: Int,
    ): ArtifactChunkResult =
        try {
            artifacts.readChunk(artifactId, offset, maxBytes)
        } catch (error: ArtifactStoreException) {
            throw ToolInvocationException(error.code, error.message, error.retryable)
        }

    suspend fun invoke(
        requestId: String,
        name: String,
        arguments: JsonElement,
    ): JsonElement {
        try {
            return when (name) {
                PHONE_DEVICE_STATUS -> {
                    requireEmpty(arguments)
                    encode(status())
                }

                PHONE_DEVICE_WAKE -> {
                    requireEmpty(arguments)
                    encodeInteraction(ui.wake())
                }

                PHONE_DEVICE_DISMISS_KEYGUARD -> {
                    val call = decode<DeviceDismissKeyguardCall>(arguments, "timeout_ms")
                    PhoneRuntimeValidation.validateDismissKeyguard(call)
                    encodeInteraction(ui.dismissKeyguard(call))
                }

                PHONE_UI_SNAPSHOT -> {
                    requireEmpty(arguments)
                    encode(ui.snapshot())
                }

                PHONE_UI_STATE -> {
                    requireEmpty(arguments)
                    encode(uiState.read())
                }

                PHONE_UI_CLICK -> {
                    val call = decode<UiClickCall>(arguments, "snapshot_id", "ui_node_id")
                    PhoneRuntimeValidation.validateNodeCall(call.snapshotId, call.nodeId)
                    encodeInteraction(ui.click(call))
                }

                PHONE_UI_LONG_CLICK -> {
                    val call = decode<UiLongClickCall>(arguments, "snapshot_id", "ui_node_id")
                    PhoneRuntimeValidation.validateNodeCall(call.snapshotId, call.nodeId)
                    encodeInteraction(ui.longClick(call))
                }

                PHONE_UI_INPUT -> {
                    val call = decode<UiInputCall>(arguments, "snapshot_id", "ui_node_id", "text")
                    PhoneRuntimeValidation.validateUiInput(call)
                    encodeInteraction(ui.input(call))
                }

                PHONE_UI_SCROLL -> {
                    val call = decode<UiScrollCall>(arguments, "snapshot_id", "ui_node_id", "direction")
                    PhoneRuntimeValidation.validateUiScroll(call)
                    encodeInteraction(ui.scroll(call))
                }

                PHONE_INPUT_TAP -> {
                    val call = decode<InputTapCall>(arguments, "x", "y")
                    requireNonNegativeCoordinates(call.x, call.y)
                    encodeInteraction(ui.tap(call))
                }

                PHONE_INPUT_SWIPE -> {
                    val call = decode<InputSwipeCall>(
                        arguments,
                        "start_x",
                        "start_y",
                        "end_x",
                        "end_y",
                        "duration_ms",
                    )
                    requireNonNegativeCoordinates(call.startX, call.startY, call.endX, call.endY)
                    PhoneRuntimeValidation.validateInputSwipe(call)
                    encodeInteraction(ui.swipe(call))
                }

                PHONE_INPUT_KEY -> {
                    val call = decode<InputKeyCall>(arguments, "key")
                    PhoneRuntimeValidation.validateInputKey(call)
                    encodeInteraction(ui.key(call))
                }

                PHONE_INPUT_LONG_PRESS -> {
                    val call = decode<InputLongPressCall>(arguments, "x", "y", "duration_ms")
                    requireNonNegativeCoordinates(call.x, call.y)
                    PhoneRuntimeValidation.validateInputLongPress(call)
                    encodeInteraction(ui.longPress(call))
                }

                PHONE_INPUT_DOUBLE_TAP -> {
                    val call = decode<InputDoubleTapCall>(arguments, "x", "y")
                    requireNonNegativeCoordinates(call.x, call.y)
                    encodeInteraction(ui.doubleTap(call))
                }

                PHONE_INPUT_TEXT -> {
                    val call = decode<InputTextCall>(arguments, "text", "mode", "submit")
                    PhoneRuntimeValidation.validateInputText(call)
                    encodeInteraction(ui.text(call))
                }

                PHONE_CLIPBOARD_SET -> {
                    val call = decode<ClipboardSetCall>(arguments, "text", "paste")
                    require(call.text.length <= 20_000) { "text is too long" }
                    val result = ui.setClipboard(call)
                    if (call.paste) screenshotPolicy.markInteraction()
                    encode(result)
                }

                PHONE_APP_LIST -> {
                    requireEmpty(arguments)
                    encode(apps.list())
                }

                PHONE_APP_LAUNCH -> {
                    val call = decode<AppLaunchCall>(arguments, "package_name")
                    PhoneRuntimeValidation.validateAppLaunch(call)
                    encodeInteraction(ui.launchApp(call))
                }

                PHONE_OPEN_URL -> {
                    val call = decode<UrlOpenCall>(arguments, "url")
                    PhoneRuntimeValidation.validateUrl(call)
                    encodeInteraction(ui.openUrl(call))
                }

                PHONE_FILE_LIST -> {
                    requireEmpty(arguments)
                    encode(files.list())
                }

                PHONE_FILE_PUSH -> {
                    val call = decode<FilePushCall>(arguments, "name", "mime_type", "data_base64")
                    PhoneRuntimeValidation.validateFileName(call.name)
                    PhoneRuntimeValidation.validateMimeType(call.mimeType)
                    encode(files.push(call))
                }

                PHONE_FILE_PULL -> {
                    val call = decode<FilePullCall>(arguments, "file_id")
                    encode(files.pull(call))
                }

                PHONE_FILE_DELETE -> {
                    val call = decode<FileDeleteCall>(arguments, "file_id")
                    files.delete(call)
                    encode(ActionResult(success = true))
                }

                PHONE_NOTIFICATION_LIST -> {
                    requireEmpty(arguments)
                    encode(NotificationHub.list())
                }

                PHONE_NOTIFICATION_WAIT -> {
                    val call = decode<NotificationWaitCall>(arguments, "timeout_ms", "package_name")
                    PhoneRuntimeValidation.validateNotificationWait(call)
                    encode(NotificationHub.waitNext(call))
                }

                PHONE_SCREENSHOT -> {
                    val call = decode<ScreenCaptureCall>(arguments, "format", "max_dimension", "quality")
                    PhoneRuntimeValidation.validateScreenCapture(call)
                    val retryAfterMs = screenshotPolicy.acquire()
                    if (retryAfterMs != null) {
                        throw ToolInvocationException(
                            code = "SCREENSHOT_RATE_LIMITED",
                            message = "screenshot requests are too frequent; retry after $retryAfterMs ms",
                            retryable = true,
                            details = JsonObject(
                                mapOf("retry_after_ms" to JsonPrimitive(retryAfterMs)),
                            ),
                        )
                    }
                    encode(artifacts.publishScreenshot(ui.captureScreen(call)))
                }

                PHONE_SHELL_EXEC -> {
                    val call = decode<ShellExecCall>(
                        arguments,
                        "command",
                        "args",
                        "timeout_ms",
                        "max_output_bytes",
                    )
                    PhoneRuntimeValidation.validateShell(call)
                    encode(ShizukuRuntime.execute(requestId, call))
                }

                else -> throw ToolInvocationException(
                    "TOOL_NOT_FOUND",
                    "unsupported phone tool $name",
                )
            }
        } catch (error: UiAutomationException) {
            throw ToolInvocationException(error.code, error.message, error.retryable)
        } catch (error: ArtifactStoreException) {
            throw ToolInvocationException(error.code, error.message, error.retryable)
        } catch (error: ShizukuException) {
            throw ToolInvocationException(error.code, error.message ?: "Shizuku operation failed", error.retryable)
        } catch (error: SerializationException) {
            throw ToolInvocationException("INVALID_ARGUMENTS", error.message ?: "invalid tool arguments")
        } catch (error: IllegalArgumentException) {
            throw ToolInvocationException("INVALID_ARGUMENTS", error.message ?: "invalid tool arguments")
        }
    }

    private inline fun <reified T> decode(
        arguments: JsonElement,
        vararg allowedKeys: String,
    ): T {
        requireObject(arguments, allowedKeys.toSet())
        return BridgeJson.decodeFromJsonElement(arguments)
    }

    private fun requireEmpty(arguments: JsonElement) {
        val values = requireObject(arguments, emptySet())
        require(values.isEmpty()) { "this tool does not accept arguments" }
    }

    private fun requireObject(arguments: JsonElement, allowedKeys: Set<String>): JsonObject {
        val values = arguments as? JsonObject
            ?: throw IllegalArgumentException("tool arguments must be an object")
        val unknown = values.keys - allowedKeys
        require(unknown.isEmpty()) { "unknown arguments: " + unknown.sorted().joinToString(", ") }
        return values
    }

    private fun requireNonNegativeCoordinates(vararg values: Int) {
        require(values.all { it >= 0 }) { "screen coordinates must be non-negative" }
    }

    private inline fun <reified T> encodeInteraction(value: T): JsonElement {
        screenshotPolicy.markInteraction()
        return encode(value)
    }

    private inline fun <reified T> encode(value: T): JsonElement =
        BridgeJson.encodeToJsonElement(value)
}
