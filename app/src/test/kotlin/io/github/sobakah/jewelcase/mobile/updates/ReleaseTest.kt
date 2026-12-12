package io.github.sobakah.jewelcase.mobile.updates

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private fun json(tag: String = "1.4.0", more: String = "", apk: String = "jewelcase-mobile-1.4.0.apk") = JSONObject(
        """{"tag_name": "$tag", $more "assets": [{"name": "$apk", "url": "https://api.github.com/a", "size": 5}]}"""
    )

    @Test
    fun versionsCompareByNumberNotByText() {
        assertTrue(Version.parse("1.10.0")!! > Version.parse("1.9.3")!!)
        assertTrue(Version.parse("2.0.0")!! > Version.parse("1.99.99")!!)
        assertEquals(Version(1, 3, 0), Version.parse("1.3.0-debug"))
        for (text in listOf("", "1.4", "v1.4.0", "1.4.0-rc1", "99999999999.0.0")) assertNull(text, Version.parse(text))
    }

    @Test
    fun onlyAReleaseWithAnApkCanBeInstalled() {
        assertEquals(Release.Apk("https://api.github.com/a", 5, null), Release.parse(json())!!.apk)
        assertNull(Release.parse(json(more = """"draft": true,""")))
        assertNull(Release.parse(json(more = """"prerelease": true,""")))
        assertNull(Release.parse(json(tag = "nightly")))
        assertNull(Release.parse(json(apk = "jewelcase-mobile.zip")))
        assertNull(Release.parse(JSONObject("""{"message": "Not Found"}""")))
    }

    @Test
    fun aReleaseWithoutNotesHasNone() {
        assertEquals("", Release.parse(json(more = """"body": null,"""))!!.notes)
    }

    /** The CHANGELOG wraps its lines at 100 characters; the dialog wraps them itself. */
    @Test
    fun notesBecomePlainTextWithTheirLinesJoined() {
        val notes = """
            ### Added

            - **Jewelcase Mobile speaks German**, whenever the phone does. Settings →
              *Language* chooses `de`.
            - A [link](https://example.org) and 2 * 3 * 4


            ### Fixed

            - One thing
        """.trimIndent()
        assertEquals(
            """
            Added

            • Jewelcase Mobile speaks German, whenever the phone does. Settings → Language chooses de.
            • A link and 2 * 3 * 4

            Fixed

            • One thing
            """.trimIndent(),
            Release.plainNotes(notes)
        )
    }
}
