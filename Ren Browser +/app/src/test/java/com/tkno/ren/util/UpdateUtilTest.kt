package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateUtilTest {

    @Test
    fun selectAssetForEdition_picksMatchingStandardAndTorApks() {
        val assets = listOf(
            UpdateUtil.AssetsItem(
                name = "ren-browser-v0.0.5-beta-standard-release.apk",
                browserDownloadUrl = "https://example.com/standard.apk"
            ),
            UpdateUtil.AssetsItem(
                name = "ren-browser-v0.0.5-beta-tor-release.apk",
                browserDownloadUrl = "https://example.com/tor.apk"
            )
        )

        val stdPick = UpdateUtil.selectAssetForEdition(assets, edition = "standard", supportedAbis = arrayOf("arm64-v8a"))
        assertNotNull(stdPick)
        assertEquals("ren-browser-v0.0.5-beta-standard-release.apk", stdPick?.name)

        val torPick = UpdateUtil.selectAssetForEdition(assets, edition = "tor", supportedAbis = arrayOf("arm64-v8a"))
        assertNotNull(torPick)
        assertEquals("ren-browser-v0.0.5-beta-tor-release.apk", torPick?.name)
    }

    @Test
    fun selectAssetForEdition_torDoesNotFallBackToStandardApk() {
        val standardOnly = listOf(
            UpdateUtil.AssetsItem(
                name = "ren-browser-v0.0.5-beta-standard-release.apk",
                browserDownloadUrl = "https://example.com/standard.apk"
            )
        )

        assertNull(UpdateUtil.selectAssetForEdition(standardOnly, edition = "tor", supportedAbis = arrayOf("arm64-v8a")))
        assertNotNull(UpdateUtil.selectAssetForEdition(standardOnly, edition = "standard", supportedAbis = arrayOf("arm64-v8a")))
    }

    @Test
    fun selectAssetForEdition_handlesLegacySingleApkForStandardOnly() {
        val legacyRelease = listOf(
            UpdateUtil.AssetsItem(
                name = "ren-browser-v0.0.3-beta-release.apk",
                browserDownloadUrl = "https://example.com/legacy.apk"
            )
        )

        assertEquals(
            "ren-browser-v0.0.3-beta-release.apk",
            UpdateUtil.selectAssetForEdition(legacyRelease, edition = "standard", supportedAbis = arrayOf("arm64-v8a"))?.name
        )
        assertNull(UpdateUtil.selectAssetForEdition(legacyRelease, edition = "tor", supportedAbis = arrayOf("arm64-v8a")))
    }

    @Test
    fun versionComparison_handlesMultiDigitPreReleasesWithoutCollisions() {
        with(UpdateUtil) {
            assertTrue("v0.1.0-beta.10".toVersion() > "v0.1.0-beta.2".toVersion())
            assertTrue("v0.1.0-beta.99".toVersion() < "v0.1.0-rc.0".toVersion())
            assertTrue("v0.1.0-rc.99".toVersion() < "v0.1.0".toVersion())
            assertTrue("v0.1.0".toVersion() < "v0.1.1-alpha.0".toVersion())
        }
    }

    @Test
    fun isTrustedHttpsUrl_allowsOnlyTrustedGithubHttpsHosts() {
        assertTrue(UpdateUtil.isTrustedHttpsUrl("https://github.com/hamzabellouch/ren-browser/releases/download/v1/app.apk"))
        assertTrue(UpdateUtil.isTrustedHttpsUrl("https://objects.githubusercontent.com/some/asset.apk"))
        assertFalse(UpdateUtil.isTrustedHttpsUrl("http://github.com/hamzabellouch/ren-browser/releases/download/v1/app.apk"))
        assertFalse(UpdateUtil.isTrustedHttpsUrl("https://evil.github.com.attacker.com/app.apk"))
    }
}
