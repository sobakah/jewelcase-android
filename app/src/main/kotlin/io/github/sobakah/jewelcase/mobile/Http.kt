package io.github.sobakah.jewelcase.mobile

import java.net.HttpURLConnection
import java.net.URL

/** An answer to [httpGet]; [text] reads the body of a 200. */
class HttpAnswer(private val connection: HttpURLConnection) {
    val status: Int = connection.responseCode

    fun header(name: String): String? = connection.getHeaderField(name)

    fun text(): String = connection.inputStream.bufferedReader().use { it.readText() }
}

/**
 * Asks a service without a login for JSON (Deezer, LRCLIB, MusicBrainz, Wikimedia): 20 seconds
 * at most to connect and to answer, and a [userAgent] naming the app. [read] says what each
 * status means. Blocking.
 */
inline fun <T> httpGet(url: String, userAgent: String, read: (HttpAnswer) -> T): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 20_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", userAgent)
        connection.setRequestProperty("Accept", "application/json")
        return read(HttpAnswer(connection))
    } finally {
        connection.disconnect()
    }
}
