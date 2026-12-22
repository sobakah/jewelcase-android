package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.spotify.MemoryTokens
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyApi
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyAuth
import java.net.HttpURLConnection
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spotify removes playlist songs with a DELETE that has a JSON body (DESIGN.md §5.5); Android's
 * HttpURLConnection must send it for SpotifyApi (older HTTP stacks refused bodies on DELETE).
 */
@RunWith(AndroidJUnit4::class)
class HttpDeleteBodyTest {
    @Test
    fun aDeleteCarriesItsBody() {
        val server = ServerSocket(0)
        var request = ""
        val serving = thread {
            server.accept().use { socket ->
                val input = socket.getInputStream().bufferedReader()
                val head = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                val length = head.firstOrNull { it.startsWith("Content-Length:", true) }
                    ?.substringAfter(':')?.trim()?.toInt() ?: 0
                val body = CharArray(length).also { input.read(it) }.concatToString()
                request = head.first() + "\n" + body
                socket.getOutputStream().write(
                    "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray()
                )
            }
        }
        val api = SpotifyApi(MemoryTokens(), SpotifyAuth(), apiBase = "http://127.0.0.1:${server.localPort}")
        api.clientId = "client"
        api.removeItems("p", listOf("spotify:track:a"), null)
        serving.join()
        server.close()
        assertTrue(request, request.startsWith("DELETE /v1/playlists/p/items"))
        assertTrue(request, request.endsWith("""{"items":[{"uri":"spotify:track:a"}]}"""))
    }
}
