package com.lanaudit.app

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.DeviceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OuiDatabaseTest {

    @Test
    fun identifiesWyzeAndRingCamerasByOui() {
        val wyze = OuiDatabase.lookup("2c-aa-8e-11-22-33")
        assertNotNull(wyze)
        assertEquals("Wyze Labs", wyze?.vendor)
        assertEquals(DeviceCategory.CAMERA, wyze?.categoryHint)
        assertEquals("Wyze", wyze?.cameraBrandHint)

        val ring = OuiDatabase.lookup("54:E0:19:AA:BB:CC")
        assertNotNull(ring)
        assertEquals("Ring (Amazon)", ring?.vendor)
        assertEquals(DeviceCategory.CAMERA, ring?.categoryHint)
        assertEquals("Ring", ring?.cameraBrandHint)
    }

    @Test
    fun detectsLocallyAdministeredRandomisedMac() {
        assertTrue(OuiDatabase.isLocallyAdministered("DA:A1:19:44:55:66"))
        assertFalse(OuiDatabase.isLocallyAdministered("2C:AA:8E:11:22:33"))

        val randomised = OuiDatabase.lookup("DA:A1:19:44:55:66")
        assertEquals("Private / Randomised MAC", randomised?.vendor)
    }

    @Test
    fun normalizesMacFormatsAndExposesMetadata() {
        assertEquals("2C:AA:8E:01:02:03", OuiDatabase.normalizeMac("2c-aa-8e-01-02-03"))
        assertEquals("54:E0:19:AA:BB:CC", OuiDatabase.normalizeMac("54e0.19aa.bbcc"))
        assertTrue(OuiDatabase.metadata.entryCount >= 200)
        assertTrue(OuiDatabase.metadata.source.contains("IEEE"))
    }
}
