package com.uvwt.agentdock.apps

import com.uvwt.agentdock.runtime.AppEntry
import com.uvwt.agentdock.runtime.MAX_APP_LIST_ENTRIES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCatalogTest {
    @Test
    fun listIsDeduplicatedSortedAndExcludesAgentDock() {
        val result = buildAppList(
            listOf(
                AppEntry("com.example.notes", "notes", system = false),
                AppEntry("com.android.settings", "Settings", system = true),
                AppEntry("com.example.notes", "Notes second launcher", system = false),
                AppEntry("com.uvwt.agentdock", "AgentDock", system = false),
                AppEntry("com.android.camera", "Camera", system = true),
            ),
            ownPackage = "com.uvwt.agentdock",
        )

        assertEquals(
            listOf("com.android.camera", "com.example.notes", "com.android.settings"),
            result.apps.map { it.packageName },
        )
        assertFalse(result.truncated)
    }

    @Test
    fun listRespectsContractCap() {
        val many = (0 until MAX_APP_LIST_ENTRIES + 20).map { index ->
            AppEntry("com.example.app$index", "App $index", system = false)
        }
        val result = buildAppList(many, ownPackage = "com.uvwt.agentdock")
        assertEquals(MAX_APP_LIST_ENTRIES, result.apps.size)
        assertTrue(result.truncated)
    }
}
