package com.uvwt.agentdock.notifications

import com.uvwt.agentdock.accessibility.UiAutomationException
import com.uvwt.agentdock.runtime.NotificationWaitCall
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationHubTest {
    private val own = "com.uvwt.agentdock"

    @Test
    fun callsWithoutNotificationAccessFailImmediately() = runTest {
        val listError = runCatching { NotificationHub.list() }.exceptionOrNull()
        assertEquals("NOTIFICATION_ACCESS_NOT_ENABLED", (listError as UiAutomationException).code)

        val waitError = runCatching {
            NotificationHub.waitNext(NotificationWaitCall(timeoutMs = 60_000))
        }.exceptionOrNull()
        assertEquals("NOTIFICATION_ACCESS_NOT_ENABLED", (waitError as UiAutomationException).code)
        assertFalse(NotificationHub.isConnected())
    }

    @Test
    fun filteringSkipsOwnSummaryAndOngoingWaitNoise() {
        fun candidate(
            pkg: String = "com.example.bank",
            summary: Boolean = false,
            ongoing: Boolean = false,
        ) = NotificationCandidate(
            packageName = pkg,
            ownPackage = own,
            groupSummary = summary,
            ongoing = ongoing,
        )

        assertTrue(shouldReport(candidate(), forWait = true))
        assertFalse(shouldReport(candidate(pkg = own), forWait = false))
        assertFalse(shouldReport(candidate(summary = true), forWait = false))
        assertTrue(shouldReport(candidate(ongoing = true), forWait = false))
        assertFalse(shouldReport(candidate(ongoing = true), forWait = true))
        assertFalse(shouldReport(candidate(pkg = "android"), forWait = false))
    }

    @Test
    fun notificationTextIsTrimmedAndBounded() {
        assertNull(limitNotificationText(null))
        assertNull(limitNotificationText("   "))
        assertEquals("验证码 123456", limitNotificationText("  验证码 123456 \n"))
        assertEquals(2_000, limitNotificationText("x".repeat(5_000))?.length)
    }
}
