package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.nas.WebDav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The NAS's PROPFIND answers parsed with Android's XML parser, which the JVM tests don't use:
 * it doesn't know the JDK's feature for refusing DOCTYPEs and threw, and checking the NAS
 * crashed the app (seen on the emulator, 2026-12-01).
 */
@RunWith(AndroidJUnit4::class)
class WebDavParserTest {
    @Test
    fun aMultistatusParsesOnAndroid() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<D:multistatus xmlns:D="DAV:">
<D:response><D:href>/Music/</D:href><D:propstat><D:prop>
<D:resourcetype><D:collection/></D:resourcetype>
<D:getlastmodified>Tue, 01 Dec 2026 18:11:23 GMT</D:getlastmodified>
</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
<D:response><D:href>/Music/Bj%C3%B6rk%20%26%20Co/01%20Lied%20100%25.flac</D:href><D:propstat><D:prop>
<D:resourcetype/><D:getcontentlength>12345</D:getcontentlength>
<D:getlastmodified>Tue, 01 Dec 2026 18:11:24 GMT</D:getlastmodified>
</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
</D:multistatus>"""
        val entries = WebDav.parseMultistatus(xml.byteInputStream())
        assertEquals(2, entries.size)
        assertTrue(entries[0].second.folder)
        val song = entries[1].second
        assertEquals(12345L, song.size)
        assertEquals(1796148684000L, song.modified)
    }
}
