package com.lanaudit.app.ui.screens
import org.junit.Assert.*
import org.junit.Test

class Nearby497Test {
    @Test fun hiddenAndBlank() {
        assertEquals("Hidden network", radioName(null))
        assertEquals("Hidden network", radioName("<unknown ssid>"))
        assertEquals("Hidden network", radioName(" "))
        assertEquals("FixtureA", radioName("Fix\ntureA"))
    }
    @Test fun keepsRepeatersAndSortsBySignal() {
        val a = Radio("TestSSID-A",2412,-80,1,true)
        val b = Radio("TestSSID-A",5180,-40,2,false)
        val c = Radio("TestSSID-B",2412,-65,2,false)
        assertEquals(listOf(a,b,c),orderRadios(listOf(c,b,a)))
    }
}
