package io.github.sobakah.jewelcase.mobile.updates

import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The requests to GitHub against a stand-in: refusals, and the APK's check. */
class GitHubReleasesTest {
    private val server = GitHubStandIn()
    private val github = GitHubReleases("test", server.base)

    @After
    fun stop() = server.close()

    private fun release() = Release.parse(JSONObject(github.latest()))!!

    @Test
    fun theApkComesThroughTheRedirect() {
        val out = ByteArrayOutputStream()
        var last = 0L
        github.download(release().apk, out) { last = it }
        assertArrayEquals(server.apk, out.toByteArray())
        assertEquals(server.apk.size.toLong(), last)
        assertEquals("/apk", server.asked.last())
    }

    @Test
    fun aRefusalIsToldApart() {
        server.answer = 403 to "{}"
        assertThrows(GitHubRefused::class.java) { github.latest() }
    }

    @Test
    fun anotherFileThanTheReleaseListsIsRefused() {
        val apk = release().apk
        for (wrong in listOf(apk.copy(sha256 = "0".repeat(64)), apk.copy(size = 10), apk.copy(size = 400_000))) {
            val e = assertThrows(WordedException::class.java) { github.download(wrong, ByteArrayOutputStream()) {} }
            assertEquals(R.string.update_error_damaged, e.text)
        }
    }
}
