package com.lanaudit.app.ui.screens
import org.junit.Assert.*
import org.junit.Test
class WifiJoinTest {
    @Test fun rejectAmbiguousNames() {
        listOf(null,"","<unknown ssid>","A\nB","\u202Ename","é".repeat(17)).forEach { assertFalse(exactName(it)) }
        assertTrue(exactName(" Guest 5G "))
    }
    @Test fun noSecurityDowngrade() {
        assertEquals(WifiKind.OTHER, wifiKind(emptySet()))
        assertEquals(WifiKind.OTHER, wifiKind(setOf(0,6)))
        assertEquals(WifiKind.SAE, wifiKind(setOf(2,4)))
        assertEquals(WifiKind.PSK, wifiKind(setOf(2)))
        assertEquals(WifiKind.OPEN, wifiKind(setOf(0)))
    }
    @Test fun validateKey() {
        assertFalse(canSubmit(WifiKind.PSK, "a".repeat(7)))
        assertTrue(canSubmit(WifiKind.PSK, "a".repeat(8)))
        assertFalse(canSubmit(WifiKind.SAE, "a".repeat(64)))
        assertFalse(canSubmit(WifiKind.OPEN, "anything"))
        assertFalse(canSubmit(WifiKind.OTHER, ""))
    }
}
