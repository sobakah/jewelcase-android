package io.github.sobakah.jewelcase.mobile

import android.content.Context
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.nas.DavException
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyException
import java.io.IOException
import java.net.UnknownHostException
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The German texts as Android reads them, and failures worded in the app's language. */
@RunWith(AndroidJUnit4::class)
class GermanTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val german = speaking(Locale.GERMANY)

    private fun speaking(locale: Locale): Context =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(locale) })

    @Test
    fun textsKeepTheirNoBreakSpaceAndPlurals() {
        assertEquals("Umbenennen …", german.getString(R.string.local_playlist_rename))
        assertEquals("1 Album", german.resources.getQuantityString(R.plurals.library_album_count, 1, 1))
        assertEquals("2 Alben", german.resources.getQuantityString(R.plurals.library_album_count, 2, 2))
    }

    @Test
    fun failuresAreWordedInTheAppsLanguage() {
        val offline = UnknownHostException("Unable to resolve host")
        val nas = DavException(R.string.nas_error_no_answer, offline, message = "The NAS doesn't answer")
        assertEquals("Das NAS antwortet nicht: Keine Verbindung; prüfen Sie das Netzwerk", nas.words(german))
        assertEquals(
            "The NAS doesn't answer: No connection; check the network",
            nas.words(speaking(Locale.UK))
        )
        assertEquals("Spotify bittet, 2 min zu warten", SpotifyException.RateLimited(90).words(german))
        assertEquals("Spotify hat geantwortet: HTTP 404", SpotifyException.Status(404, null).words(german))
        // Others' messages stay as they come.
        assertEquals("EPERM", IOException("EPERM").words(german))
    }
}
