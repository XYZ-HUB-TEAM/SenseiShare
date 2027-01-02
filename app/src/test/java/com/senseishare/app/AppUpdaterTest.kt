package com.senseishare.app

import com.senseishare.app.network.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun versionComparisonHandlesPrefixAndMultiDigitSegments() {
        assertTrue(AppUpdater.isNewerVersion("1.0.13", "v1.0.14"))
        assertTrue(AppUpdater.isNewerVersion("1.0.9", "v1.0.10"))
        assertTrue(AppUpdater.isNewerVersion("1.0.13", "1.1"))
        assertFalse(AppUpdater.isNewerVersion("1.0.14", "v1.0.14"))
        assertFalse(AppUpdater.isNewerVersion("1.0.15", "v1.0.14"))
        assertEquals(0, AppUpdater.compareVersions("v1.0.14", "1.0.14.0"))
    }

    @Test
    fun parsesReleaseJsonAndStripsDownloadAndVerificationNoise() {
        val sample = """
            {
              "tag_name": "v1.0.14",
              "name": "Sensei Share v1.0.14",
              "html_url": "https://github.com/XYZ-HUB-TEAM/SenseiShare/releases/tag/v1.0.14",
              "published_at": "2027-01-02T07:50:00Z",
              "assets": [],
              "body": "## Sensei Share v1.0.14\n\n### Direct APK Download\n**[Download SenseiShare-v1.0.14.apk](https://github.com/XYZ-HUB-TEAM/SenseiShare/raw/main/releases/SenseiShare-v1.0.14.apk)** (`32,900,123` bytes)\n\n### What's New\n- **Auto Updater:** Checks GitHub Releases with a clean dialog.\n- **Smooth Motion Blur:** Directional slide blur between tabs.\n\n### Verification\n- Gradle succeeded"
            }
        """.trimIndent()

        val info = AppUpdater.parseReleaseJson(sample)
        assertNotNull(info)
        info!!
        assertEquals("v1.0.14", info.tagName)
        assertEquals("1.0.14", info.versionName)
        assertEquals("2027-01-02", info.publishedDate)
        assertEquals(
            "https://github.com/XYZ-HUB-TEAM/SenseiShare/raw/main/releases/SenseiShare-v1.0.14.apk",
            info.apkUrl
        )
        assertEquals(32900123L, info.expectedSizeBytes)
        assertEquals(1, info.changelogSections.size)
        assertEquals("What's New", info.changelogSections.first().heading)
        assertEquals(2, info.changelogSections.first().items.size)
        assertEquals("Auto Updater", info.changelogSections.first().items[0].title)
        assertEquals("Checks GitHub Releases with a clean dialog.", info.changelogSections.first().items[0].detail)
    }

    @Test
    fun prefersAttachedApkAssetWhenPresent() {
        val sample = """
            {
              "tag_name": "v2.0.0",
              "name": "Sensei Share v2.0.0",
              "assets": [
                {
                  "name": "SenseiShare-v2.0.0.apk",
                  "size": 34000000,
                  "browser_download_url": "https://github.com/XYZ-HUB-TEAM/SenseiShare/releases/download/v2.0.0/SenseiShare-v2.0.0.apk"
                }
              ],
              "body": "### Highlights\n- Faster transfers"
            }
        """.trimIndent()

        val info = AppUpdater.parseReleaseJson(sample)!!
        assertEquals(
            "https://github.com/XYZ-HUB-TEAM/SenseiShare/releases/download/v2.0.0/SenseiShare-v2.0.0.apk",
            info.apkUrl
        )
        assertEquals(34000000L, info.expectedSizeBytes)
    }

    @Test
    fun parsesStaticPagesVersionJsonFallback() {
        val sample = """
            {
              "tagName": "v2.0.0",
              "versionName": "2.0.0",
              "versionCode": 17,
              "title": "Sensei Share v2.0.0",
              "publishedDate": "2027-01-02",
              "apkUrl": "https://github.com/XYZ-HUB-TEAM/SenseiShare/raw/main/releases/SenseiShare-v2.0.0.apk",
              "expectedSizeBytes": 32967335,
              "releasePageUrl": "https://github.com/XYZ-HUB-TEAM/SenseiShare/releases/tag/v2.0.0",
              "changelog": [
                {
                  "heading": "New in v2.0.0",
                  "items": [
                    { "title": "APK Safety Inspector", "detail": "Checks permissions and signatures." }
                  ]
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdater.parsePagesVersionJson(sample)
        assertNotNull(info)
        info!!
        assertEquals("v2.0.0", info.tagName)
        assertEquals("2.0.0", info.versionName)
        assertEquals(32967335L, info.expectedSizeBytes)
        assertEquals(1, info.changelogSections.size)
        assertEquals("APK Safety Inspector", info.changelogSections.first().items.first().title)
    }
}
