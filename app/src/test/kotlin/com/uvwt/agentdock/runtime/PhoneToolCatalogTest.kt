package com.uvwt.agentdock.runtime

import com.uvwt.agentdock.bridge.ToolContractHasher
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneToolCatalogTest {
    @Test
    fun descriptorsExposeAndroidRuntimeWithoutLegacyDeviceRoutingArguments() {
        val descriptors = phoneToolDescriptors()

        assertEquals(EXPECTED_PHONE_TOOLS, descriptors.map { it.name }.toSet())
        assertEquals(EXPECTED_PHONE_TOOLS.size, descriptors.size)
        assertTrue(descriptors.all { it.name.startsWith("phone_") })
        assertTrue(
            descriptors.all {
                "device_id" !in it.inputSchema.getValue("properties").jsonObject
            },
        )
        assertTrue(
            descriptors.all {
                "node_id" !in it.inputSchema.getValue("properties").jsonObject
            },
        )
        listOf(PHONE_UI_CLICK, PHONE_UI_LONG_CLICK, PHONE_UI_INPUT, PHONE_UI_SCROLL).forEach { name ->
            assertTrue(
                "ui_node_id missing from $name",
                "ui_node_id" in descriptors
                    .single { it.name == name }
                    .inputSchema
                    .getValue("properties")
                    .jsonObject,
            )
        }
        assertTrue(ToolContractHasher.hash(descriptors).startsWith("sha256:"))

        val statusDescriptor = descriptors.single { it.name == PHONE_DEVICE_STATUS }
        assertEquals(
            true,
            statusDescriptor.annotations?.get("readOnlyHint")?.jsonPrimitive?.content?.toBoolean(),
        )
        assertEquals("object", statusDescriptor.inputSchema.getValue("type").jsonPrimitive.content)
        assertFalse(
            statusDescriptor.inputSchema
                .getValue("additionalProperties")
                .jsonPrimitive
                .content
                .toBoolean(),
        )

        val shell = descriptors.single { it.name == PHONE_SHELL_EXEC }
        assertEquals(
            true,
            shell.annotations?.get("destructiveHint")?.jsonPrimitive?.content?.toBoolean(),
        )
        val screenshot = descriptors.single { it.name == PHONE_SCREENSHOT }
        assertEquals(
            true,
            screenshot.annotations?.get("readOnlyHint")?.jsonPrimitive?.content?.toBoolean(),
        )
        assertEquals(
            "image",
            screenshot.meta?.get(META_ARTIFACT_PRESENTATION)?.jsonPrimitive?.content,
        )
        assertTrue(
            descriptors.filterNot { it.name == PHONE_SCREENSHOT }.all { descriptor ->
                descriptor.meta?.containsKey(META_ARTIFACT_PRESENTATION) != true
            },
        )
    }

    @Test
    fun runtimeValidationKeepsUrlShellInputAndFileBoundaries() {
        assertThrows(IllegalArgumentException::class.java) {
            PhoneRuntimeValidation.validateUrl(UrlOpenCall("intent://settings"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PhoneRuntimeValidation.validateShell(ShellExecCall(command = "sh -c"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PhoneRuntimeValidation.validateInputKey(InputKeyCall("power"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PhoneRuntimeValidation.validateFileName("../secret.txt")
        }

        PhoneRuntimeValidation.validateUrl(UrlOpenCall("https://nexusdock.co"))
        PhoneRuntimeValidation.validateShell(
            ShellExecCall(command = "dumpsys", args = listOf("battery")),
        )
        PhoneRuntimeValidation.validateInputKey(InputKeyCall("back"))
        PhoneRuntimeValidation.validateFileName("photo.webp")
        PhoneRuntimeValidation.validateMimeType("image/webp")
    }

    private companion object {
        val EXPECTED_PHONE_TOOLS = setOf(
            PHONE_DEVICE_STATUS,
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
            PHONE_APP_LIST,
            PHONE_APP_LAUNCH,
            PHONE_OPEN_URL,
            PHONE_FILE_LIST,
            PHONE_FILE_PUSH,
            PHONE_FILE_PULL,
            PHONE_FILE_DELETE,
            PHONE_NOTIFICATION_LIST,
            PHONE_NOTIFICATION_WAIT,
            PHONE_SCREENSHOT,
            PHONE_SHELL_EXEC,
        )
    }
}
