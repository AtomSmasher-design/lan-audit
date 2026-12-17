package com.lanaudit.app
import com.lanaudit.app.model.*
import org.junit.Assert.*
import org.junit.Test

class Inventory497Test {
    private val gateway = DeviceInfo("g","192.168.1.1",mac="00:11:22:33:44:55",isGateway=true)
    private val client = DeviceInfo("c","192.168.1.11",mac="02:11:22:33:44:55",hostname="Kitchen.local",discoverySources=listOf("Imported","Reachable"))
    @Test fun cleanNames() {
        assertNull(InventoryNames.clean("Opening..."))
        assertNull(InventoryNames.clean("192.168.1.1"))
        assertNull(InventoryNames.clean("AA:BB:CC:DD:EE:FF"))
        assertEquals("Kitchen",client.displayName)
    }
    @Test fun brandFromPublicLabel() {
        val brand = InventoryNames.pageLabel("""<title>Opening...</title><img alt="TP-Link logo">""")
        assertEquals("TP-Link",brand)
        assertEquals("TP-Link",InventoryNames.pageLabel("""<img alt="logo"><p>Reliably Smart</p>"""))
        assertEquals("TP-Link device",client.copy(hostname=null,openPorts=listOf(PortFinding(80,"HTTP",pageBrand=brand))).displayName)
        assertNull(InventoryNames.pageLabel("""<input value="TP-Link">"""))
    }
    @Test fun unambiguousImportsOnly() {
        assertTrue(InventoryNames.importedNames(listOf(client,client.copy(hostname="Other"))).isEmpty())
        assertTrue(InventoryNames.importedNames(listOf(client.copy(mac=null))).isEmpty())
        assertEquals("Kitchen",InventoryNames.importedNames(listOf(client))[client.mac!!])
    }
    @Test fun earlierNamesAreGatewayScoped() {
        val old = ScanHistoryEntry("1", 1L, "192.168.1.0/24", devices=listOf(gateway,client))
        val seen = InventoryNames.previous(listOf(gateway), listOf(old)).single()
        assertEquals("Kitchen", seen.name)
        assertFalse(seen.ambiguous)
        assertEquals(1L,seen.lastSeen)
        assertTrue(InventoryNames.previous(listOf(gateway,client.copy(mac=null)), listOf(old)).single().ambiguous)
        val other = client.copy(ip="192.168.1.44",mac="00:11:22:33:44:66")
        assertEquals(2,InventoryNames.previous(listOf(gateway), listOf(old.copy(devices=listOf(gateway,client,other)))).size)
        assertTrue(InventoryNames.previous(listOf(gateway.copy(mac=null)), listOf(old)).isEmpty())
        assertTrue(InventoryNames.previous(listOf(gateway,client.copy(ip="192.168.1.22")), listOf(old)).isEmpty())
    }
}
