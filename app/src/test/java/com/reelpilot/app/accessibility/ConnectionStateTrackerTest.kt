package com.reelpilot.app.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionStateTrackerTest {
    @Test fun permissionAndBindingAreIndependent() {
        val tracker = ConnectionStateTracker()
        assertEquals(AccessibilityConnectionState.PERMISSION_DISABLED, tracker.observe(false, false, 0))
        assertEquals(AccessibilityConnectionState.CONNECTING, tracker.observe(true, false, 1))
        assertEquals(AccessibilityConnectionState.CONNECTED, tracker.observe(true, true, 2))
    }
    @Test fun checksDoNotExtendAnUnboundConnectionForever() {
        val tracker = ConnectionStateTracker(100)
        tracker.observe(true, false, 0)
        assertEquals(AccessibilityConnectionState.CONNECTING, tracker.observe(true, false, 99))
        assertEquals(AccessibilityConnectionState.DISCONNECTED, tracker.observe(true, false, 100))
        assertEquals(AccessibilityConnectionState.DISCONNECTED, tracker.observe(true, false, 999))
        assertEquals(AccessibilityConnectionState.CONNECTED, tracker.observe(true, true, 1000))
    }
    @Test fun reopenWithLiveServiceDoesNotResetConnection() {
        val tracker = ConnectionStateTracker()
        repeat(10) { assertEquals(AccessibilityConnectionState.CONNECTED, tracker.observe(true, true, it.toLong())) }
        assertEquals(AccessibilityConnectionState.CONNECTED, ConnectionStateTracker().observe(true, true, 100))
    }
    @Test fun lostBindingGetsGraceAndPermissionRevocationIsImmediate() {
        val tracker = ConnectionStateTracker(100)
        tracker.observe(true, true, 0)
        assertEquals(AccessibilityConnectionState.CONNECTING, tracker.observe(true, false, 1))
        assertEquals(AccessibilityConnectionState.PERMISSION_DISABLED, tracker.observe(false, true, 2))
        assertEquals(AccessibilityConnectionState.CONNECTING, tracker.observe(true, false, 3))
    }
}
