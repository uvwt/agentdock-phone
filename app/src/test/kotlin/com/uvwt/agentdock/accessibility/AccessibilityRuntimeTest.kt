package com.uvwt.agentdock.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.res.Configuration
import android.media.AudioManager
import com.uvwt.agentdock.runtime.ClipboardSetCall
import com.uvwt.agentdock.runtime.INPUT_KEYS
import com.uvwt.agentdock.runtime.InputKeyCall
import com.uvwt.agentdock.runtime.InputTextCall
import com.uvwt.agentdock.runtime.UiLongClickCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccessibilityRuntimeTest {
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun actionsWithoutAccessibilityFailExplicitly() = runTest(mainDispatcher) {
        val controller = UiAutomationController()
        val actions: List<suspend () -> Unit> = listOf(
            { controller.snapshot() },
            { controller.setClipboard(ClipboardSetCall("123456")) },
            { controller.text(InputTextCall("abc")) },
            { controller.key(InputKeyCall("enter")) },
        )
        actions.forEach { action ->
            val error = runCatching { action() }.exceptionOrNull()
            assertTrue(error is UiAutomationException)
            assertEquals("ACCESSIBILITY_NOT_ENABLED", (error as UiAutomationException).code)
        }

        val stale = runCatching {
            controller.longClick(UiLongClickCall("s_missing", 1))
        }.exceptionOrNull()
        assertEquals("STALE_SNAPSHOT", (stale as UiAutomationException).code)
    }

    @Test
    fun textCompositionAndKeyMappingStayBounded() {
        assertEquals("new", composeInputText("replace", "old", false, "new"))
        assertEquals("old new", composeInputText("append", "old ", false, "new"))
        assertEquals("new", composeInputText("append", "hint", true, "new"))
        assertThrows(UiAutomationException::class.java) {
            composeInputText("prepend", "", false, "x")
        }

        INPUT_KEYS.forEach { key ->
            assertTrue(resolveKeyAction(key, 35) !is KeyAction.Unavailable)
        }
        assertEquals(KeyAction.Global(AccessibilityService.GLOBAL_ACTION_BACK), resolveKeyAction("back", 35))
        assertEquals(KeyAction.Volume(AudioManager.ADJUST_RAISE), resolveKeyAction("volume_up", 35))
        assertTrue(resolveKeyAction("lock_screen", 27) is KeyAction.Unavailable)
        assertTrue(resolveKeyAction("enter", 29) is KeyAction.Unavailable)
    }

    @Test
    fun activityOrientationAndBoundsStateAreConservative() {
        AccessibilityServiceHolder.recordActivity("com.android.settings", "com.android.settings.Settings")
        assertEquals("com.android.settings.Settings", AccessibilityServiceHolder.foregroundActivity("com.android.settings"))
        assertNull(AccessibilityServiceHolder.foregroundActivity("com.example.chat"))
        assertNull(AccessibilityServiceHolder.foregroundActivity(null))

        assertEquals("landscape", orientationName(Configuration.ORIENTATION_LANDSCAPE))
        assertEquals("portrait", orientationName(Configuration.ORIENTATION_PORTRAIT))
        assertEquals("portrait", orientationName(Configuration.ORIENTATION_UNDEFINED))

        assertEquals(
            com.uvwt.agentdock.runtime.UiBounds(-20, 100, 1080, 2200),
            normalizeUiBounds(-20, 100, 1080, 2200),
        )
        assertEquals(
            com.uvwt.agentdock.runtime.UiBounds(0, 0, 0, 0),
            normalizeUiBounds(Int.MAX_VALUE, Int.MAX_VALUE, Int.MIN_VALUE, Int.MIN_VALUE),
        )
    }
}
