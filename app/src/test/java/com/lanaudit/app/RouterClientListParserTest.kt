package com.lanaudit.app

import com.lanaudit.app.data.RouterClientListParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterClientListParserTest {

    @Test
    fun parsesTabAndSpaceSeparatedRouterTable() {
        val sample = """
            Hostname        IP Address      MAC Address         Status
            WyzeCam-Porch   192.168.1.42    2c:aa:8e:11:22:33   Online
            Ring-Doorbell   192.168.1.58    54-e0-19-aa-bb-cc   2.4GHz
            Public-Test     8.8.8.8         00:11:22:33:44:55   WAN
        """.trimIndent()

        val records = RouterClientListParser.parse(sample)
        assertEquals(2, records.size)
        assertEquals("192.168.1.42", records[0].ip)
        assertEquals("2C:AA:8E:11:22:33", records[0].mac)
        assertEquals("WyzeCam-Porch", records[0].hostname)

        assertEquals("192.168.1.58", records[1].ip)
        assertEquals("54:E0:19:AA:BB:CC", records[1].mac)
        assertEquals("Ring-Doorbell", records[1].hostname)
    }

    @Test
    fun parsesCsvRouterExport() {
        val csv = """
            "Garage-Cam","10.0.0.25","ec:71:db:01:02:03","Wireless"
            "Main-Router","10.0.0.1","50:c7:bf:aa:bb:cc","LAN"
        """.trimIndent()

        val records = RouterClientListParser.parse(csv)
        assertEquals(2, records.size)
        assertEquals("EC:71:DB:01:02:03", records[0].mac)
        assertEquals("Garage-Cam", records[0].hostname)
    }

    @Test
    fun validatesPrivateIpv4RangesOnly() {
        assertTrue(RouterClientListParser.isPrivateIpv4("192.168.0.1"))
        assertTrue(RouterClientListParser.isPrivateIpv4("10.1.2.3"))
        assertTrue(RouterClientListParser.isPrivateIpv4("172.16.5.10"))
        assertFalse(RouterClientListParser.isPrivateIpv4("8.8.8.8"))
        assertFalse(RouterClientListParser.isPrivateIpv4("172.32.0.1"))
    }
}
