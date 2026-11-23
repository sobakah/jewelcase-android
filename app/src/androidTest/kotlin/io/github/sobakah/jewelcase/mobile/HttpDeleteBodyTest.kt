package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spotify removes playlist songs with a DELETE that has a JSON body (DESIGN.md §5.5); Android's
 * HttpURLConnection must send it, as SpotifyApi uses it (older HTTP stacks refused bodies on DELETE).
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
        val connection = URL(
            "http://127.0.0.1:${server.localPort}/v1/playlists/p/items"
        ).openConnection() as HttpURLConnection
        connection.requestMethod = "DELETE"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write("""{"items":[{"uri":"spotify:track:a"}]}""".toByteArray()) }
        assertEquals(200, connection.responseCode)
        serving.join()
        server.close()
        assertTrue(request, request.startsWith("DELETE /v1/playlists/p/items"))
        assertTrue(request, request.endsWith("""{"items":[{"uri":"spotify:track:a"}]}"""))
    }
}
