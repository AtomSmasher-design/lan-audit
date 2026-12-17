package com.lanaudit.app

import com.lanaudit.app.network.SignalDiagnosticsMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignalDiagnosticsMathTest {

    @Test
    fun convertsFrequenciesToChannelsAndBands() {
        assertEquals(1, SignalDiagnosticsMath.frequencyToChannel(2412))
        assertEquals(6, SignalDiagnosticsMath.frequencyToChannel(2437))
        assertEquals(11, SignalDiagnosticsMath.frequencyToChannel(2462))
        assertEquals(14, SignalDiagnosticsMath.frequencyToChannel(2484))
        assertEquals(36, SignalDiagnosticsMath.frequencyToChannel(5180))
        assertEquals(149, SignalDiagnosticsMath.frequencyToChannel(5745))
        assertEquals(5, SignalDiagnosticsMath.frequencyToChannel(5975))

        assertEquals("2.4 GHz", SignalDiagnosticsMath.frequencyToBandLabel(2437))
        assertEquals("5 GHz", SignalDiagnosticsMath.frequencyToBandLabel(5180))
        assertEquals("6 GHz", SignalDiagnosticsMath.frequencyToBandLabel(5975))
    }

    @Test
    fun calculatesJitterAndPacketLossAccurately() {
        // |4-2| + |8-4| + |6-8| = (2 + 4 + 2) / 3 = 2.67
        val jitter = SignalDiagnosticsMath.calculateJitterMs(listOf(2.0, 4.0, 8.0, 6.0))
        assertEquals(2.67, jitter!!, 0.01)
        assertNull(SignalDiagnosticsMath.calculateJitterMs(listOf(3.0)))

        val summary = SignalDiagnosticsMath.summariseLatency(
            gatewayIp = "192.168.1.1",
            sentCount = 8,
            samplesMs = listOf(2.0, 4.0, 6.0, 4.0, 2.0, 6.0),
            methodNote = "Test"
        )
        assertEquals(6, summary.receivedCount)
        assertEquals(25.0, summary.packetLossPercent, 0.01)
        assertEquals(2.0, summary.minMs!!, 0.01)
        assertEquals(4.0, summary.avgMs!!, 0.01)
        assertEquals(6.0, summary.maxMs!!, 0.01)
    }

    @Test
    fun mapsRssiToQualityLabels() {
        assertEquals("Excellent", SignalDiagnosticsMath.rssiToQualityLabel(-45))
        assertEquals("Very Good", SignalDiagnosticsMath.rssiToQualityLabel(-55))
        assertEquals("Good", SignalDiagnosticsMath.rssiToQualityLabel(-65))
        assertEquals("Fair", SignalDiagnosticsMath.rssiToQualityLabel(-72))
        assertEquals("Weak", SignalDiagnosticsMath.rssiToQualityLabel(-82))
        assertEquals("Very Weak", SignalDiagnosticsMath.rssiToQualityLabel(-91))
    }
}
