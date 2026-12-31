package com.senseishare.app

import com.senseishare.app.data.AppExtractor
import com.senseishare.app.model.ShareMode
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferProgress
import com.senseishare.app.model.TransferStatus
import com.senseishare.app.network.TransferForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppAndNotificationTest {

    @Test
    fun buildApkFileName_sanitizesLabelAndVersion() {
        assertEquals("Sensei_Share_v1.0.7.apk", AppExtractor.buildApkFileName("Sensei Share", "1.0.7"))
        assertEquals("My_App_v2.3-beta.apk", AppExtractor.buildApkFileName("My:App", "2.3-beta"))
        assertEquals("Cool_Game.apk", AppExtractor.buildApkFileName("Cool Game", ""))
    }

    @Test
    fun formatProgressText_includesFilePercentSpeedAndEta() {
        val progress = TransferProgress(
            direction = TransferDirection.SENT,
            peerName = "Pixel 9",
            mode = ShareMode.WIFI_LAN,
            currentFileName = "vacation_reel.mp4",
            currentFileIndex = 1,
            totalFiles = 2,
            transferredBytes = 50L * 1024L * 1024L,
            totalBytes = 100L * 1024L * 1024L,
            speedBytesPerSec = 10L * 1024L * 1024L,
            status = TransferStatus.ACTIVE
        )
        val text = TransferForegroundService.formatProgressText(progress)
        assertTrue(text.contains("vacation_reel.mp4"))
        assertTrue(text.contains("50%"))
        assertTrue(text.contains("10.0 MB/s"))
        assertTrue(text.contains("5s"))
    }
}
