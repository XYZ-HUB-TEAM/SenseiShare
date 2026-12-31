package com.senseishare.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.senseishare.app.model.HotspotCredentials
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.SharePayload
import com.senseishare.app.qr.QrStyleUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrStyleUtilsTest {

    private fun decodePixels(w: Int, h: Int, pixels: IntArray, useGlobal: Boolean = false): String {
        val source = RGBLuminanceSource(w, h, pixels)
        val binarizer = if (useGlobal) GlobalHistogramBinarizer(source) else HybridBinarizer(source)
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.CHARACTER_SET to "UTF-8"
                )
            )
        }
        return reader.decode(BinaryBitmap(binarizer)).text
    }

    @Test
    fun brandedQr_decodesSenseiPayloadWithCenterCutoutRemoved() {
        val payload = SharePayload(
            url = "http://192.168.187.1:47561",
            deviceName = "Pixel 9 Pro",
            mode = ShareMode.HOTSPOT,
            sessionToken = "abc123def456",
            fileCount = 4,
            totalBytes = 89_123_456L,
            hotspotSsid = "AndroidShare_4821",
            hotspotPassword = "sensei-pass-99",
            hotspotSecurity = "wpa3"
        ).toJsonString()

        val matrix = QrStyleUtils.encodeMatrix(payload)
        val cutout = QrStyleUtils.computeCenterCutoutModules(matrix.width)
        assertTrue("Cutout should stay <= 25% width", cutout.toFloat() / matrix.width <= 0.25f)

        val (w, h, pixels) = QrStyleUtils.renderTestPixelsWithCutout(matrix, scale = 6)
        assertEquals(payload, decodePixels(w, h, pixels, useGlobal = false))
        assertEquals(payload, decodePixels(w, h, pixels, useGlobal = true))
    }

    @Test
    fun brandedQr_decodesWifiQrWithCenterCutoutRemoved() {
        val wifi = HotspotCredentials(
            ssid = "DIRECT-SENSEI-88",
            password = "katana;key:42",
            security = "wpa2"
        ).toWifiQrString()

        val matrix = QrStyleUtils.encodeMatrix(wifi)
        val (w, h, pixels) = QrStyleUtils.renderTestPixelsWithCutout(matrix, scale = 6)
        assertEquals(wifi, decodePixels(w, h, pixels, useGlobal = false))
        assertEquals(wifi, decodePixels(w, h, pixels, useGlobal = true))
    }
}
