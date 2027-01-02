package com.senseishare.app

import com.senseishare.app.data.ApkSafetyInspector
import com.senseishare.app.data.ApkSignatureStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkSafetyInspectorTest {

    @Test
    fun classifiesSensitivePermissionsWithoutDuplicates() {
        val perms = arrayOf(
            "android.permission.INTERNET",
            "android.permission.CAMERA",
            "android.permission.READ_SMS",
            "android.permission.SEND_SMS",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION"
        )
        val (total, labels) = ApkSafetyInspector.classifyPermissions(perms)
        assertEquals(7, total)
        assertTrue(labels.contains("Camera"))
        assertTrue(labels.contains("SMS"))
        assertTrue(labels.contains("Install APKs"))
        assertTrue(labels.contains("Location"))
        assertEquals(4, labels.size)
        assertFalse(labels.contains("Microphone"))
    }

    @Test
    fun handlesEmptyPermissionsSafely() {
        val (total, labels) = ApkSafetyInspector.classifyPermissions(null)
        assertEquals(0, total)
        assertTrue(labels.isEmpty())
    }

    @Test
    fun comparesArchiveAndInstalledSignaturesAccurately() {
        assertEquals(
            ApkSignatureStatus.UNSIGNED,
            ApkSafetyInspector.compareSignatures(emptySet(), setOf("abc"))
        )
        assertEquals(
            ApkSignatureStatus.NOT_INSTALLED,
            ApkSafetyInspector.compareSignatures(setOf("abc"), null)
        )
        assertEquals(
            ApkSignatureStatus.MATCHES_INSTALLED,
            ApkSafetyInspector.compareSignatures(setOf("abc", "def"), setOf("def"))
        )
        assertEquals(
            ApkSignatureStatus.MISMATCH,
            ApkSafetyInspector.compareSignatures(setOf("abc"), setOf("xyz"))
        )
    }

    @Test
    fun shortensLongSha256Fingerprints() {
        val hex = "7db23f2ec18ed215b5c7ac39c182c2a751a8909e73371476d8016e3ead87bab8"
        assertEquals("7DB23F2E…AD87BAB8", ApkSafetyInspector.shortenDigest(hex))
    }
}
