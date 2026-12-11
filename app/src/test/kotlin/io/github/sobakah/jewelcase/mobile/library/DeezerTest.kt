package io.github.sobakah.jewelcase.mobile.library

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Deezer's client against a stand-in on this machine: its answers, and its errors told apart. */
class DeezerTest {
    private val asked = mutableListOf<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val path = exchange.requestURI.toString()
            asked += path
            val body = when {
                path.startsWith("/album/upc:") ->
                    """{"error": {"type": "DataException", "message": "no data", "code": 800}}"""

                path.startsWith("/search/") -> "<html><body>Down for maintenance</body></html>"

                path.startsWith("/track/") ->
                    """{"error": {"type": "Exception", "message": "Quota limit exceeded", "code": 4}}"""

                else -> """{"data": [{"id": 1, "title": "Hello", "duration": 1}]}"""
            }.toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val deezer = Deezer("test", "http://127.0.0.1:${server.address.port}")

    @After
    fun stop() = server.stop(0)

    @Test
    fun noDataIsNotFoundAndTheQuotaIsARefusal() {
        assertEquals("Hello", DeezerTop.parse(deezer.artistTop(5, 5)).single().title)
        assertThrows(Deezer.NotFound::class.java) { deezer.albumByUpc("0602547") }
        assertThrows(Deezer.Refused::class.java) { deezer.track(3) }
        assertEquals(listOf("/artist/5/top?limit=5", "/album/upc:0602547", "/track/3"), asked)
    }

    /** An answer that isn't JSON (a page sent with 200) is trouble the callers handle, not a crash. */
    @Test
    fun anAnswerThatIsNotJsonIsAnIoException() {
        assertThrows(IOException::class.java) { deezer.searchArtists("Die Band") }
    }
}
