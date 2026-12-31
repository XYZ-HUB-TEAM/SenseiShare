package com.senseishare.app

import com.senseishare.app.model.NearbyPeer
import com.senseishare.app.model.ShareMode
import com.senseishare.app.network.EmaSpeedTracker
import com.senseishare.app.network.PeerDeduplicator
import com.senseishare.app.network.RangeHeaderParser
import com.senseishare.app.network.TransferEngineUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.CRC32

class TransferEngineUtilsTest {

    @Test
    fun rangeHeaderParser_handlesClosedOpenSuffixAndInvalidRanges() {
        val closed = RangeHeaderParser.parse("bytes=100-199", 1000L)
        assertNotNull(closed)
        assertEquals(100L, closed!!.start)
        assertEquals(199L, closed.end)
        assertEquals(100L, closed.contentLength)
        assertEquals("bytes 100-199/1000", closed.contentRangeHeader)

        val open = RangeHeaderParser.parse("bytes=500-", 1000L)
        assertNotNull(open)
        assertEquals(500L, open!!.start)
        assertEquals(999L, open.end)

        val suffix = RangeHeaderParser.parse("bytes=-250", 1000L)
        assertNotNull(suffix)
        assertEquals(750L, suffix!!.start)
        assertEquals(999L, suffix.end)

        assertNull(RangeHeaderParser.parse("bytes=1200-", 1000L))
        assertNull(RangeHeaderParser.parse("bytes=500-200", 1000L))
        assertNull(RangeHeaderParser.parse("items=0-10", 1000L))
    }

    @Test
    fun emaSpeedTracker_smoothsThroughputSamples() {
        val tracker = EmaSpeedTracker(alpha = 0.5)
        tracker.reset(startBytes = 0L, nowNs = 0L)
        val first = tracker.update(currentBytes = 10_000_000L, nowNs = 1_000_000_000L)
        assertEquals(10_000_000L, first)

        // Second second drops to 20 MB/s -> EMA(0.5) should smooth to ~15 MB/s
        val second = tracker.update(currentBytes = 30_000_000L, nowNs = 2_000_000_000L)
        assertTrue("Expected smoothed ~15 MB/s, got $second", second in 14_500_000L..15_500_000L)
    }

    @Test
    fun peerDeduplicator_mergesNsdAndUdpSameDeviceAndPrunesStale() {
        val nsdPeer = NearbyPeer(
            id = "Sensei_Pixel_abc123",
            name = "Pixel",
            host = "192.168.1.40",
            port = 47561,
            mode = ShareMode.WIFI_LAN,
            lastSeenMs = 1_000L
        )
        val udpPeer = NearbyPeer(
            id = "abc123",
            name = "Pixel 9 Pro",
            host = "192.168.1.40",
            port = 47561,
            mode = ShareMode.WIFI_LAN,
            lastSeenMs = 2_000L
        )
        val merged = PeerDeduplicator.upsert(listOf(nsdPeer), udpPeer, nowMs = 2_000L)
        assertEquals(1, merged.size)
        assertEquals("Pixel 9 Pro", merged[0].name)

        val pruned = PeerDeduplicator.pruneStale(merged, maxAgeMs = 5_000L, nowMs = 10_000L)
        assertTrue(pruned.isEmpty())
    }

    @Test
    fun zipEntryNamingAndCrc32Format_areSafeAndDeterministic() {
        val used = mutableSetOf<String>()
        assertEquals("photo.jpg", TransferEngineUtils.uniqueZipEntryName("photo.jpg", used))
        assertEquals("photo (2).jpg", TransferEngineUtils.uniqueZipEntryName("photo.jpg", used))
        assertEquals("photo (3).jpg", TransferEngineUtils.uniqueZipEntryName("photo.jpg", used))

        val crc = CRC32().apply { update("sensei".toByteArray()) }
        assertEquals(8, TransferEngineUtils.formatCrc32Hex(crc).length)
        assertEquals(350L, TransferEngineUtils.retryDelayMs(1))
        assertEquals(800L, TransferEngineUtils.retryDelayMs(2))
        assertEquals(1600L, TransferEngineUtils.retryDelayMs(3))
    }

    @Test
    fun buildSubnetProbeHosts_excludesSelfPrioritizesGatewayAndRejectsPublicIps() {
        val hosts = TransferEngineUtils.buildSubnetProbeHosts("192.168.1.42")
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertTrue(!hosts.contains("192.168.1.42"))
        assertTrue(hosts.contains("192.168.1.41"))
        assertTrue(hosts.contains("192.168.1.254"))

        // Public, loopback, and blank IPs must not trigger a scan
        assertTrue(TransferEngineUtils.buildSubnetProbeHosts("8.8.8.8").isEmpty())
        assertTrue(TransferEngineUtils.buildSubnetProbeHosts("127.0.0.1").isEmpty())
        assertTrue(TransferEngineUtils.buildSubnetProbeHosts(null).isEmpty())
        assertTrue(TransferEngineUtils.buildSubnetProbeHosts("invalid").isEmpty())
    }
}
