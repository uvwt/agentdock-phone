package com.uvwt.agentdock.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OemPermissionGuideTest {
    @Test
    fun xiaomiGetsVerifiedMiuiGuide() {
        val guide = oemPermissionGuide("Xiaomi")

        assertEquals(OemPermissionTarget.XIAOMI_MIUI, guide?.target)
        assertTrue(guide?.detail.orEmpty().contains("锁屏显示"))
        assertTrue(guide?.detail.orEmpty().contains("后台弹出界面"))
    }

    @Test
    fun manufacturerMatchingIsCaseInsensitive() {
        assertEquals(
            OemPermissionTarget.XIAOMI_MIUI,
            oemPermissionGuide("xiaomi")?.target,
        )
    }

    @Test
    fun standardAndroidHasNoOemGuide() {
        assertNull(oemPermissionGuide("Google"))
    }

    @Test
    fun unverifiedOemDoesNotGuessPrivateSettings() {
        assertNull(oemPermissionGuide("OPPO"))
        assertNull(oemPermissionGuide("vivo"))
        assertNull(oemPermissionGuide("HONOR"))
        assertNull(oemPermissionGuide("HUAWEI"))
    }
}
