package cn.norlive.focus

import cn.norlive.focus.update.AppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun versionComparisonHandlesSemverAndPrefix() {
        assertTrue(AppUpdater.isNewerVersion("v3.4.10", "3.4.9"))
        assertTrue(AppUpdater.isNewerVersion("3.5.0", "3.4.99"))
        assertTrue(AppUpdater.isNewerVersion("4.0", "3.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v3.4.1", "3.4.1"))
        assertFalse(AppUpdater.isNewerVersion("3.3.1", "3.4.0"))
        assertFalse(AppUpdater.isNewerVersion("invalid-tag", "3.4.0"))
        assertFalse(AppUpdater.isNewerVersion("3.4.1", "not-a-version"))
    }

    @Test
    fun parseReleaseJsonSelectsSingleUploadedApk() {
        val json = """
            {
              "tag_name": "v3.4.25",
              "draft": false,
              "prerelease": false,
              "body": "新增应用内更新与固定签名覆盖安装",
              "html_url": "https://github.com/Norlive666/Todo/releases/tag/v3.4.25",
              "assets": [
                {
                  "name": "Focus_v3.4.25.apk",
                  "state": "uploaded",
                  "size": 12345678,
                  "browser_download_url": "https://github.com/Norlive666/Todo/releases/download/v3.4.25/Focus_v3.4.25.apk"
                }
              ]
            }
        """.trimIndent()

        val update = AppUpdater.parseReleaseJson(json, "3.4.10")
        assertNotNull(update)
        assertEquals("3.4.25", update!!.version)
        assertEquals("3.4.10", update.currentVersion)
        assertEquals("Focus_v3.4.25.apk", update.assetName)
        assertEquals(12345678L, update.assetSizeBytes)
        assertEquals(
            "https://github.com/Norlive666/Todo/releases/download/v3.4.25/Focus_v3.4.25.apk",
            update.downloadUrl
        )
        assertEquals("新增应用内更新与固定签名覆盖安装", update.notes)
    }

    @Test
    fun parseReleaseJsonIgnoresDraftPrereleaseAndOlder() {
        val baseAssets = """
            "assets": [
              {
                "name": "Focus_v3.4.25.apk",
                "state": "uploaded",
                "browser_download_url": "https://github.com/Norlive666/Todo/releases/download/v3.4.25/Focus_v3.4.25.apk"
              }
            ]
        """.trimIndent()

        assertNull(AppUpdater.parseReleaseJson("""{"tag_name":"v3.4.25","draft":true,"prerelease":false,$baseAssets}""", "3.4.0"))
        assertNull(AppUpdater.parseReleaseJson("""{"tag_name":"v3.4.25","draft":false,"prerelease":true,$baseAssets}""", "3.4.0"))
        assertNull(AppUpdater.parseReleaseJson("""{"tag_name":"v3.4.25","draft":false,"prerelease":false,$baseAssets}""", "3.4.25"))
        assertNull(AppUpdater.parseReleaseJson("""{"tag_name":"v3.4.24","draft":false,"prerelease":false,$baseAssets}""", "3.4.25"))
    }

    @Test
    fun parseReleaseJsonHandlesNullBodyAndPrefersUniversalApk() {
        val json = """
            {
              "tag_name": "v3.5.0",
              "draft": false,
              "prerelease": false,
              "body": null,
              "html_url": "https://github.com/Norlive666/Todo/releases/tag/v3.5.0",
              "assets": [
                {
                  "name": "Focus_v3.5.0-arm64.apk",
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/Norlive666/Todo/releases/download/v3.5.0/Focus_v3.5.0-arm64.apk"
                },
                {
                  "name": "Focus_v3.5.0-universal.apk",
                  "state": "uploaded",
                  "browser_download_url": "https://github.com/Norlive666/Todo/releases/download/v3.5.0/Focus_v3.5.0-universal.apk"
                }
              ]
            }
        """.trimIndent()

        val update = AppUpdater.parseReleaseJson(json, "3.4.0")
        assertNotNull(update)
        assertEquals("", update!!.notes)
        assertEquals("Focus_v3.5.0-universal.apk", update.assetName)
    }

    @Test
    fun urlAllowlistAndMirrorConversionEnforceHttpsHosts() {
        val githubApk = "https://github.com/Norlive666/Todo/releases/download/v3.4.25/Focus_v3.4.25.apk"
        assertEquals(githubApk, AppUpdater.githubUrl(githubApk))
        assertNull(AppUpdater.githubUrl("http://github.com/Norlive666/Todo"))
        assertNull(AppUpdater.githubUrl("https://evil.example.com/Focus.apk"))
        assertNull(AppUpdater.githubUrl("https://user:pass@github.com/Norlive666/Todo"))

        val mirrored = AppUpdater.toMirrorUrl(githubApk)
        assertEquals("https://ghfast.top/$githubApk", mirrored)
        assertEquals(mirrored, AppUpdater.isAllowedUrl(mirrored))
        assertNull(AppUpdater.isAllowedUrl("https://untrusted.host/$githubApk"))
    }

    @Test
    fun apkHeaderAndFilenameSanitization() {
        assertTrue(AppUpdater.isValidApkHeader(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00), 5))
        assertFalse(AppUpdater.isValidApkHeader("<html>error</html>".toByteArray(), 18))
        assertFalse(AppUpdater.isValidApkHeader(byteArrayOf(0x50, 0x4B), 2))

        assertEquals("Focus_v3.4.25.apk", AppUpdater.sanitizeApkFileName("Focus_v3.4.25.apk", "3.4.25"))
        assertEquals("Focus_v3.4.25.apk", AppUpdater.sanitizeApkFileName("../evil.exe", "3.4.25"))
    }
}
