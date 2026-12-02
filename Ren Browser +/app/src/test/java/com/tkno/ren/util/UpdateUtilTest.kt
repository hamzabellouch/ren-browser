package com.tkno.ren.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}
