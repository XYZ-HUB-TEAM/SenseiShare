package com.senseishare.app

import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.HotspotCredentials
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharePayload
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferHistoryRecord
import com.senseishare.app.model.TransferStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShareModelsTest {

    @Test
    fun sharePayload_roundTripsJsonWithHotspotCredentials() {
        val original = SharePayload(
            url = "http://192.168.43.1:47561",
            deviceName = "Pixel 9 Pro",
            mode = ShareMode.HOTSPOT,
            sessionToken = "abc123",
            fileCount = 3,
            totalBytes = 12_345_678L,
            hotspotSsid = "DIRECT-SENSEI-42",
            hotspotPassword = "ninja-key-99"
        )
        val parsed = SharePayload.parse(original.toJsonString())
        assertNotNull(parsed)
        assertEquals(original.url, parsed!!.url)
        assertEquals(original.deviceName, parsed.deviceName)
        assertEquals(ShareMode.HOTSPOT, parsed.mode)
        assertEquals(3, parsed.fileCount)
        assertEquals("DIRECT-SENSEI-42", parsed.hotspotSsid)
        assertEquals("ninja-key-99", parsed.hotspotPassword)
    }

    @Test
    fun sharePayload_parsesDirectUrlAndShorthandIp() {
        val http = SharePayload.parse("http://192.168.1.44:47561/")
        assertNotNull(http)
        assertEquals("http://192.168.1.44:47561", http!!.url)

        val ipOnly = SharePayload.parse("192.168.43.1")
        assertNotNull(ipOnly)
        assertEquals("http://192.168.43.1:47561", ipOnly!!.url)

        assertNull(SharePayload.parse("not a valid share qr"))
    }

    @Test
    fun hotspotCredentials_escapesWifiQrSpecialChars() {
        val creds = HotspotCredentials(ssid = "Sensei:Net;1", password = "p@ss\\word;!")
        assertEquals("WIFI:T:WPA;S:Sensei\\:Net\\;1;P:p@ss\\\\word\\;!;;", creds.toWifiQrString())

        val parsed = HotspotCredentials.parseWifiQr(creds.toWifiQrString())
        assertNotNull(parsed)
        assertEquals("Sensei:Net;1", parsed!!.ssid)
        assertEquals("p@ss\\word;!", parsed.password)
        assertEquals("wpa2", parsed.security)

        val wpa3 = HotspotCredentials(ssid = "AndroidShare_99", password = "secret-password", security = "wpa3")
        assertEquals("WIFI:T:SAE;S:AndroidShare_99;P:secret-password;;", wpa3.toWifiQrString())
        assertEquals("wpa3", HotspotCredentials.parseWifiQr(wpa3.toWifiQrString())?.security)

        val open = HotspotCredentials(ssid = "SenseiOpen", password = "", security = "open")
        assertEquals("WIFI:T:nopass;S:SenseiOpen;;", open.toWifiQrString())
        assertEquals("open", HotspotCredentials.parseWifiQr(open.toWifiQrString())?.security)
        assertNull(HotspotCredentials.parseWifiQr("https://example.com"))
    }

    @Test
    fun sharePayload_roundTripsSecurityAndAllowsSsidWithoutUrl() {
        val original = SharePayload(
            url = "http://192.168.187.1:47561",
            deviceName = "OnePlus 12",
            mode = ShareMode.HOTSPOT,
            sessionToken = "xyz",
            fileCount = 2,
            totalBytes = 4096L,
            hotspotSsid = "AndroidShare_1234",
            hotspotPassword = "pass-value",
            hotspotSecurity = "wpa3"
        )
        val parsed = SharePayload.parse(original.toJsonString())
        assertNotNull(parsed)
        assertEquals("wpa3", parsed!!.hotspotSecurity)
        assertEquals("AndroidShare_1234", parsed.hotspotSsid)
        assertEquals("http://192.168.187.1:47561", parsed.url)
    }

    @Test
    fun historyRecords_roundTripJsonArray() {
        val list = listOf(
            TransferHistoryRecord(
                id = "r1",
                fileName = "tokyo_reel.mp4",
                sizeBytes = 52_428_800L,
                mimeType = "video/mp4",
                peerName = "Galaxy S24",
                direction = TransferDirection.RECEIVED,
                mode = ShareMode.WIFI_LAN,
                status = TransferStatus.COMPLETED,
                timestampMs = 1_700_000_000_000L,
                localUriString = "content://media/external/downloads/1"
            )
        )
        val restored = TransferHistoryRecord.listFromJson(TransferHistoryRecord.listToJson(list))
        assertEquals(1, restored.size)
        assertEquals("tokyo_reel.mp4", restored[0].fileName)
        assertEquals(TransferDirection.RECEIVED, restored[0].direction)
        assertEquals(ShareMode.WIFI_LAN, restored[0].mode)
    }

    @Test
    fun formatUtils_formatsSizesSpeedsAndFileNames() {
        assertEquals("512 B", FormatUtils.formatBytes(512))
        assertEquals("2.0 KB", FormatUtils.formatBytes(2048))
        assertEquals("10.0 MB", FormatUtils.formatBytes(10L * 1024L * 1024L))
        assertEquals("12.5 MB/s", FormatUtils.formatSpeed((12.5 * 1024 * 1024).toLong()))
        assertEquals("my_video_01.mp4", FormatUtils.sanitizeFileName("my:video/01.mp4"))
        assertEquals("APK", FormatUtils.fileCategoryLabel("application/octet-stream", "sensei.apk"))
    }
}
