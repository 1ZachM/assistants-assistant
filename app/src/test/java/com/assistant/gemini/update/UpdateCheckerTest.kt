package com.assistant.gemini.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    private val checker = UpdateChecker()

    @Test
    fun comparesSemanticVersionsCorrectly() {
        assertTrue(UpdateChecker.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("v1.2.0", "1.1.9"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("v0.9.5", "1.0.0"))
    }

    @Test
    fun parsesGithubLatestReleaseWithApkAsset() {
        val sample = """
            {
              "tag_name": "v1.1.0",
              "name": "v1.1.0 - OpenRouter & Setup Wizard",
              "body": "Added OpenRouter support.",
              "html_url": "https://github.com/1ZachM/gemini-phone-assistant/releases/tag/v1.1.0",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://example.com/checksums.txt"
                },
                {
                  "name": "gemini-phone-assistant-v1.1.0-arm64.apk",
                  "browser_download_url": "https://github.com/1ZachM/gemini-phone-assistant/releases/download/v1.1.0/gemini-phone-assistant-v1.1.0-arm64.apk"
                }
              ]
            }
        """.trimIndent()

        val info = checker.parseReleaseJson(sample)
        assertNotNull(info)
        assertEquals("v1.1.0", info!!.tagName)
        assertEquals(
            "https://github.com/1ZachM/gemini-phone-assistant/releases/download/v1.1.0/gemini-phone-assistant-v1.1.0-arm64.apk",
            info.apkDownloadUrl
        )
    }
}
