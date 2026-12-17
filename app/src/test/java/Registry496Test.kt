package com.lanaudit.app

import com.lanaudit.app.data.OuiDatabase
import org.junit.Assert.*
import org.junit.Test

class Registry496Test {
    @Test fun registryIsPackaged() {
        assertTrue(OuiDatabase.metadata.entryCount >= 58000)
    }
    @Test fun allRegistryWidths() {
        assertEquals("TP-Link", OuiDatabase.lookup("50-C7-BF-12-34-56")?.vendor)
        assertEquals("SYNERGY SYSTEMS AND SOLUTIONS", OuiDatabase.lookup("C8:5C:E2:70:00:00")?.vendor)
        assertEquals("DATA ELECTRONIC DEVICES, INC", OuiDatabase.lookup("8C:1F:64:AF:A0:00")?.vendor)
        assertEquals("Avant Technologies", OuiDatabase.lookup("40:D8:55:0D:70:00")?.vendor)
    }
    @Test fun unusableAddressesAreIgnored() {
        assertNull(OuiDatabase.lookup("00:00:00:00:00:00"))
        assertNull(OuiDatabase.lookup("ff:ff:ff:ff:ff:ff"))
        assertNull(OuiDatabase.lookup("bad"))
    }
}
