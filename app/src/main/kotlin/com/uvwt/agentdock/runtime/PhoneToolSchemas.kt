package com.uvwt.agentdock.runtime

import com.uvwt.agentdock.bridge.ToolDescriptor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val PHONE_DEVICE_STATUS = "phone_device_status"
internal const val PHONE_DEVICE_WAKE = "phone_device_wake"
internal const val PHONE_DEVICE_DISMISS_KEYGUARD = "phone_device_dismiss_keyguard"
internal const val PHONE_UI_SNAPSHOT = "phone_ui_snapshot"
internal const val PHONE_UI_STATE = "phone_ui_state"
internal const val PHONE_UI_CLICK = "phone_ui_click"
internal const val PHONE_UI_INPUT = "phone_ui_input"
internal const val PHONE_UI_SCROLL = "phone_ui_scroll"
internal const val PHONE_UI_LONG_CLICK = "phone_ui_long_click"
internal const val PHONE_INPUT_TAP = "phone_input_tap"
internal const val PHONE_INPUT_SWIPE = "phone_input_swipe"
internal const val PHONE_INPUT_KEY = "phone_input_key"
internal const val PHONE_INPUT_LONG_PRESS = "phone_input_long_press"
internal const val PHONE_INPUT_DOUBLE_TAP = "phone_input_double_tap"
internal const val PHONE_INPUT_TEXT = "phone_input_text"
internal const val PHONE_CLIPBOARD_SET = "phone_clipboard_set"
internal const val PHONE_APP_LIST = "phone_app_list"
internal const val PHONE_APP_LAUNCH = "phone_app_launch"
internal const val PHONE_OPEN_URL = "phone_open_url"
internal const val PHONE_FILE_LIST = "phone_file_list"
internal const val PHONE_FILE_PUSH = "phone_file_push"
internal const val PHONE_FILE_PULL = "phone_file_pull"
internal const val PHONE_FILE_DELETE = "phone_file_delete"
internal const val PHONE_NOTIFICATION_LIST = "phone_notification_list"
internal const val PHONE_NOTIFICATION_WAIT = "phone_notification_wait"
internal const val PHONE_SCREENSHOT = "phone_screenshot"
internal const val PHONE_SHELL_EXEC = "phone_shell_exec"
internal const val META_ARTIFACT_PRESENTATION = "nexusdock/artifactPresentation"

internal val ACCESSIBILITY_TOOLS = setOf(
    PHONE_DEVICE_WAKE,
    PHONE_DEVICE_DISMISS_KEYGUARD,
    PHONE_UI_SNAPSHOT,
    PHONE_UI_STATE,
    PHONE_UI_CLICK,
    PHONE_UI_INPUT,
    PHONE_UI_SCROLL,
    PHONE_UI_LONG_CLICK,
    PHONE_INPUT_TAP,
    PHONE_INPUT_SWIPE,
    PHONE_INPUT_KEY,
    PHONE_INPUT_LONG_PRESS,
    PHONE_INPUT_DOUBLE_TAP,
    PHONE_INPUT_TEXT,
    PHONE_CLIPBOARD_SET,
    PHONE_APP_LAUNCH,
    PHONE_OPEN_URL,
)

internal val FILE_TOOLS = setOf(
    PHONE_FILE_LIST,
    PHONE_FILE_PUSH,
    PHONE_FILE_PULL,
    PHONE_FILE_DELETE,
)

internal val NOTIFICATION_TOOLS = setOf(
    PHONE_NOTIFICATION_LIST,
    PHONE_NOTIFICATION_WAIT,
)

internal fun phoneToolDescriptors(): List<ToolDescriptor> {
    val actionOutput = obj(
        "success" to bool(),
        required = listOf("success"),
    )
    val bounds = obj(
        "left" to integer(),
        "top" to integer(),
        "right" to integer(),
        "bottom" to integer(),
    )
    val uiNode = obj(
        "node_id" to integer(minimum = 1),
        "parent_id" to nullable(integer(minimum = 1)),
        "children" to array(integer(minimum = 1)),
        "text" to nullable(string()),
        "content_description" to nullable(string()),
        "class_name" to nullable(string()),
        "view_id" to nullable(string()),
        "package_name" to nullable(string()),
        "bounds" to bounds,
        "clickable" to bool(),
        "editable" to bool(),
        "scrollable" to bool(),
        "enabled" to bool(),
        "selected" to bool(),
        "focused" to bool(),
        "checked" to bool(),
        "password" to bool(),
        required = listOf(
            "node_id",
            "children",
            "bounds",
            "clickable",
            "editable",
            "scrollable",
            "enabled",
            "selected",
            "focused",
            "checked",
            "password",
        ),
    )
    val fileEntry = obj(
        "file_id" to string(),
        "name" to string(),
        "mime_type" to string(),
        "size_bytes" to integer(minimum = 0),
        "location" to string(),
        "modified_at_ms" to integer(minimum = 0),
    )
    val notificationEntry = obj(
        "key" to string(),
        "package_name" to string(),
        "title" to nullable(string()),
        "text" to nullable(string()),
        "sub_text" to nullable(string()),
        "posted_at_ms" to integer(minimum = 0),
        "ongoing" to bool(),
        "category" to nullable(string()),
        required = listOf("key", "package_name", "posted_at_ms", "ongoing"),
    )

    return listOf(
        tool(
            name = PHONE_DEVICE_STATUS,
            title = "Android device status",
            description = "Read current Android device, battery, network and permission-backed runtime capability status.",
            input = emptyObject(),
            output = obj(
                "platform" to string(),
                "device_id" to string(),
                "device_name" to string(),
                "app_version" to string(),
                "android_version" to string(),
                "sdk_int" to integer(),
                "manufacturer" to string(),
                "model" to string(),
                "battery_available" to bool(),
                "battery_level_percent" to nullable(integer(minimum = 0, maximum = 100)),
                "charging" to nullable(bool()),
                "network_connected" to bool(),
                "network_metered" to bool(),
                "accessibility_enabled" to bool(),
                "screenshot_capability" to bool(),
                "notification_access_enabled" to bool(),
                "shizuku_state" to string(),
                "battery_optimization_ignored" to bool(),
                "capabilities" to array(string()),
                required = listOf(
                    "platform",
                    "device_id",
                    "device_name",
                    "app_version",
                    "android_version",
                    "sdk_int",
                    "manufacturer",
                    "model",
                    "battery_available",
                    "network_connected",
                    "network_metered",
                    "accessibility_enabled",
                    "screenshot_capability",
                    "notification_access_enabled",
                    "shizuku_state",
                    "battery_optimization_ignored",
                    "capabilities",
                ),
            ),
            readOnly = true,
            idempotent = true,
        ),
        tool(
            PHONE_DEVICE_WAKE,
            "Wake Android screen",
            "Wake the screen without toggling an already-awake screen.",
            emptyObject(),
            obj("screen_on" to bool(), "locked" to bool()),
            idempotent = true,
        ),
        tool(
            PHONE_DEVICE_DISMISS_KEYGUARD,
            "Request keyguard dismissal",
            "Ask Android to dismiss the current keyguard. Secure credentials stay in the system UI and require the user.",
            obj("timeout_ms" to integer(1_000, 60_000), required = emptyList()),
            obj(
                "outcome" to string(),
                "screen_on" to bool(),
                "locked" to bool(),
                "credential_required" to bool(),
            ),
        ),
        tool(
            PHONE_UI_SNAPSHOT,
            "Read Android UI snapshot",
            "Read the current structured Android accessibility tree. Use snapshot_id and ui_node_id for structured actions.",
            emptyObject(),
            obj(
                "snapshot_id" to string(),
                "package_name" to nullable(string()),
                "window_id" to integer(),
                "truncated" to bool(),
                "nodes" to array(uiNode),
                required = listOf("snapshot_id", "window_id", "truncated", "nodes"),
            ),
            readOnly = true,
        ),
        tool(
            PHONE_UI_STATE,
            "Read Android UI state",
            "Read foreground app, focus, keyboard, orientation, lock and screen state without creating a snapshot.",
            emptyObject(),
            obj(
                "accessibility_enabled" to bool(),
                "package_name" to nullable(string()),
                "activity_name" to nullable(string()),
                "screen_on" to bool(),
                "locked" to bool(),
                "keyboard_visible" to bool(),
                "orientation" to string(enum = listOf("portrait", "landscape")),
                "focused" to nullable(
                    obj(
                        "class_name" to nullable(string()),
                        "view_id" to nullable(string()),
                        "text" to nullable(string()),
                        "editable" to bool(),
                        "password" to bool(),
                        "bounds" to bounds,
                        required = listOf("editable", "password", "bounds"),
                    ),
                ),
                required = listOf(
                    "accessibility_enabled",
                    "screen_on",
                    "locked",
                    "keyboard_visible",
                    "orientation",
                ),
            ),
            readOnly = true,
        ),
        tool(
            PHONE_UI_CLICK,
            "Click Android UI node",
            "Click a clickable node from the latest matching phone_ui_snapshot.",
            nodeInput(),
            actionOutput,
        ),
        tool(
            PHONE_UI_LONG_CLICK,
            "Long-click Android UI node",
            "Long-click a long-clickable node from the latest matching phone_ui_snapshot.",
            nodeInput(),
            actionOutput,
        ),
        tool(
            PHONE_UI_INPUT,
            "Set Android UI node text",
            "Replace text in an editable node from the latest matching phone_ui_snapshot.",
            obj(
                "snapshot_id" to string(),
                "ui_node_id" to integer(minimum = 1),
                "text" to string(maxLength = 20_000),
            ),
            actionOutput,
        ),
        tool(
            PHONE_UI_SCROLL,
            "Scroll Android UI node",
            "Scroll a scrollable node forward or backward from the latest matching phone_ui_snapshot.",
            obj(
                "snapshot_id" to string(),
                "ui_node_id" to integer(minimum = 1),
                "direction" to string(enum = listOf("forward", "backward")),
            ),
            actionOutput,
        ),
        tool(
            PHONE_INPUT_TAP,
            "Tap Android screen",
            "Tap one screen coordinate. Prefer structured UI node actions when available.",
            obj("x" to integer(), "y" to integer()),
            actionOutput,
        ),
        tool(
            PHONE_INPUT_SWIPE,
            "Swipe Android screen",
            "Swipe between two screen coordinates.",
            obj(
                "start_x" to integer(),
                "start_y" to integer(),
                "end_x" to integer(),
                "end_y" to integer(),
                "duration_ms" to integer(50, 10_000),
                required = listOf("start_x", "start_y", "end_x", "end_y"),
            ),
            actionOutput,
        ),
        tool(
            PHONE_INPUT_KEY,
            "Send Android key action",
            "Send one safe predefined Android global/input action.",
            obj("key" to string(enum = INPUT_KEYS.sorted())),
            actionOutput,
        ),
        tool(
            PHONE_INPUT_LONG_PRESS,
            "Long-press Android screen",
            "Long-press one screen coordinate.",
            obj(
                "x" to integer(),
                "y" to integer(),
                "duration_ms" to integer(300, 10_000),
                required = listOf("x", "y"),
            ),
            actionOutput,
        ),
        tool(
            PHONE_INPUT_DOUBLE_TAP,
            "Double-tap Android screen",
            "Double-tap one screen coordinate.",
            obj("x" to integer(), "y" to integer()),
            actionOutput,
        ),
        tool(
            PHONE_INPUT_TEXT,
            "Type into focused Android field",
            "Set or append text in the currently focused editable field and optionally submit it.",
            obj(
                "text" to string(maxLength = 20_000),
                "mode" to string(enum = listOf("replace", "append")),
                "submit" to bool(),
                required = listOf("text"),
            ),
            actionOutput,
        ),
        tool(
            PHONE_CLIPBOARD_SET,
            "Set Android clipboard",
            "Write text to the clipboard and optionally paste it into the focused editable field. Clipboard reads are not exposed.",
            obj(
                "text" to string(maxLength = 20_000),
                "paste" to bool(),
                required = listOf("text"),
            ),
            actionOutput,
        ),
        tool(
            PHONE_APP_LIST,
            "List Android apps",
            "List installed applications that expose a launcher entry. AgentDock itself is excluded.",
            emptyObject(),
            obj(
                "apps" to array(
                    obj(
                        "package_name" to string(),
                        "label" to string(),
                        "system" to bool(),
                    ),
                    maxItems = MAX_APP_LIST_ENTRIES,
                ),
                "truncated" to bool(),
            ),
            readOnly = true,
        ),
        tool(
            PHONE_APP_LAUNCH,
            "Launch Android app",
            "Launch an installed application by package name through Android's launcher intent.",
            obj("package_name" to string()),
            actionOutput,
        ),
        tool(
            PHONE_OPEN_URL,
            "Open web URL on Android",
            "Open an absolute http:// or https:// URL through a browsable Android intent.",
            obj("url" to string(maxLength = 2048)),
            actionOutput,
        ),
        tool(
            PHONE_FILE_LIST,
            "List AgentDock files",
            "List files created by AgentDock in its scoped MediaStore directories. Other apps' files are never exposed.",
            emptyObject(),
            obj("files" to array(fileEntry, maxItems = MAX_FILE_LIST_ENTRIES), "truncated" to bool()),
            readOnly = true,
        ),
        tool(
            PHONE_FILE_PUSH,
            "Write AgentDock file",
            "Create one scoped MediaStore file owned by AgentDock. Payload is Base64 and limited to 2 MiB.",
            obj(
                "name" to string(maxLength = 128),
                "mime_type" to string(maxLength = 127),
                "data_base64" to string(),
            ),
            obj("file" to fileEntry),
        ),
        tool(
            PHONE_FILE_PULL,
            "Read AgentDock file",
            "Read one AgentDock-owned scoped MediaStore file, limited to 2 MiB.",
            obj("file_id" to string()),
            obj("file" to fileEntry, "data_base64" to string()),
            readOnly = true,
        ),
        tool(
            PHONE_FILE_DELETE,
            "Delete AgentDock file",
            "Delete one AgentDock-owned scoped MediaStore file.",
            obj("file_id" to string()),
            actionOutput,
            destructive = true,
        ),
        tool(
            PHONE_NOTIFICATION_LIST,
            "List Android notifications",
            "List notifications currently visible in the system notification shade. Requires user-granted notification access.",
            emptyObject(),
            obj(
                "notifications" to array(notificationEntry, maxItems = MAX_NOTIFICATION_ITEMS),
                "truncated" to bool(),
            ),
            readOnly = true,
        ),
        tool(
            PHONE_NOTIFICATION_WAIT,
            "Wait for Android notification",
            "Wait for the next matching notification arriving after this call starts. No notification history is stored by AgentDock.",
            obj(
                "timeout_ms" to integer(MIN_NOTIFICATION_WAIT_MS, MAX_NOTIFICATION_WAIT_MS),
                "package_name" to string(),
                required = emptyList(),
            ),
            obj("notification" to notificationEntry),
            readOnly = true,
        ),
        tool(
            PHONE_SCREENSHOT,
            "Capture Android screenshot",
            "Capture the current screen only when phone_ui_state / phone_ui_snapshot are insufficient or visual confirmation is required. Returns a short-lived Artifact reference instead of inline image Base64. Requires Android 11+ and explicit Accessibility permission; repeated captures are deterministically rate-limited.",
            obj(
                "format" to string(enum = listOf("webp", "jpeg")),
                "max_dimension" to integer(320, 1440),
                "quality" to integer(40, 90),
                required = emptyList(),
            ),
            obj(
                "artifact_id" to string(),
                "filename" to string(),
                "mime_type" to string(enum = listOf("image/webp", "image/jpeg")),
                "size_bytes" to integer(1, 2L shl 20),
                "sha256" to string(),
                "created_at" to string(),
                "expires_at" to string(),
                "width" to integer(1, 1440),
                "height" to integer(1, 1440),
                "changed" to bool(),
                "url" to string(),
                "download_via" to string(),
                required = listOf(
                    "artifact_id",
                    "filename",
                    "mime_type",
                    "size_bytes",
                    "sha256",
                    "created_at",
                    "expires_at",
                    "width",
                    "height",
                    "changed",
                ),
            ),
            readOnly = true,
            meta = JsonObject(
                mapOf(META_ARTIFACT_PRESENTATION to JsonPrimitive("image")),
            ),
        ),
        tool(
            PHONE_SHELL_EXEC,
            "Execute Android shell command",
            "Execute command + argv through the optional Shizuku enhancement using its authorized ADB or root identity. The command is never implicitly wrapped in sh -c.",
            obj(
                "command" to string(maxLength = MAX_SHELL_COMMAND_LENGTH),
                "args" to array(string(maxLength = MAX_SHELL_ARG_BYTES), maxItems = MAX_SHELL_ARGS),
                "timeout_ms" to integer(MIN_SHELL_TIMEOUT_MS, MAX_SHELL_TIMEOUT_MS),
                "max_output_bytes" to integer(MIN_SHELL_MAX_OUTPUT_BYTES.toLong(), MAX_SHELL_MAX_OUTPUT_BYTES.toLong()),
                required = listOf("command"),
            ),
            obj(
                "exit_code" to integer(),
                "stdout" to string(),
                "stderr" to string(),
                "timed_out" to bool(),
                "stdout_truncated" to bool(),
                "stderr_truncated" to bool(),
            ),
            destructive = true,
        ),
    )
}

private fun nodeInput(): JsonObject =
    obj(
        "snapshot_id" to string(),
        "ui_node_id" to integer(minimum = 1),
    )

private fun tool(
    name: String,
    title: String,
    description: String,
    input: JsonObject,
    output: JsonObject,
    readOnly: Boolean = false,
    destructive: Boolean = false,
    idempotent: Boolean = false,
    meta: JsonObject? = null,
): ToolDescriptor =
    ToolDescriptor(
        name = name,
        title = title,
        description = description,
        inputSchema = input,
        outputSchema = output,
        meta = meta,
        annotations = JsonObject(
            mapOf(
                "readOnlyHint" to JsonPrimitive(readOnly),
                "destructiveHint" to JsonPrimitive(destructive),
                "idempotentHint" to JsonPrimitive(idempotent),
                "openWorldHint" to JsonPrimitive(false),
            ),
        ),
    )

private fun emptyObject(): JsonObject = obj(required = emptyList())

private fun obj(
    vararg properties: Pair<String, JsonObject>,
    required: List<String> = properties.map(Pair<String, JsonObject>::first),
): JsonObject {
    val values = linkedMapOf<String, kotlinx.serialization.json.JsonElement>(
        "type" to JsonPrimitive("object"),
        "properties" to JsonObject(properties.toMap()),
        "additionalProperties" to JsonPrimitive(false),
    )
    if (required.isNotEmpty()) {
        values["required"] = JsonArray(required.map(::JsonPrimitive))
    }
    return JsonObject(values)
}

private fun string(
    enum: List<String>? = null,
    maxLength: Int? = null,
): JsonObject {
    val values = linkedMapOf<String, kotlinx.serialization.json.JsonElement>(
        "type" to JsonPrimitive("string"),
    )
    enum?.let { values["enum"] = JsonArray(it.map(::JsonPrimitive)) }
    maxLength?.let { values["maxLength"] = JsonPrimitive(it) }
    return JsonObject(values)
}

private fun integer(
    minimum: Long? = null,
    maximum: Long? = null,
): JsonObject {
    val values = linkedMapOf<String, kotlinx.serialization.json.JsonElement>(
        "type" to JsonPrimitive("integer"),
    )
    minimum?.let { values["minimum"] = JsonPrimitive(it) }
    maximum?.let { values["maximum"] = JsonPrimitive(it) }
    return JsonObject(values)
}

private fun bool(): JsonObject = JsonObject(mapOf("type" to JsonPrimitive("boolean")))

private fun array(
    items: JsonObject,
    maxItems: Int? = null,
): JsonObject {
    val values = linkedMapOf<String, kotlinx.serialization.json.JsonElement>(
        "type" to JsonPrimitive("array"),
        "items" to items,
    )
    maxItems?.let { values["maxItems"] = JsonPrimitive(it) }
    return JsonObject(values)
}

private fun nullable(schema: JsonObject): JsonObject =
    JsonObject(
        mapOf(
            "anyOf" to JsonArray(
                listOf(
                    schema,
                    JsonObject(mapOf("type" to JsonPrimitive("null"))),
                ),
            ),
        ),
    )
