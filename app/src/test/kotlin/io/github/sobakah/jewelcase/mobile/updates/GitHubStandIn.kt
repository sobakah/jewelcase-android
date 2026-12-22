package io.github.sobakah.jewelcase.mobile.updates

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * GitHub's releases for the tests (no network): the latest release, its APK behind a redirect to
 * another server as GitHub's storage is. Records each request's path.
 */
class GitHubStandIn : AutoCloseable {
    val apk = ByteArray(300_000) { (it % 251).toByte() }
    val asked = mutableListOf<String>()

    @Volatile
    var version = "1.4.0"

    @Volatile
    var sha256 = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }

    /** A fixed answer to the question for the latest release: its status and text. */
    @Volatile
    var answer: Pair<Int, String>? = null

    /** The storage sends half the APK, then waits for this many milliseconds, or until [close]. */
    @Volatile
    var stallMs = 0L
    private val closing = CountDownLatch(1)

    private val storage: HttpServer = server { exchange ->
        exchange.sendResponseHeaders(200, apk.size.toLong())
        exchange.responseBody.write(apk, 0, apk.size / 2)
        exchange.responseBody.flush()
        if (stallMs > 0) closing.await(stallMs, TimeUnit.MILLISECONDS)
        exchange.responseBody.write(apk, apk.size / 2, apk.size - apk.size / 2)
    }
    private val api: HttpServer = server { exchange ->
        val path = exchange.requestURI.path
        when {
            path.endsWith("/releases/latest") -> answer.let { exchange.reply(it?.first ?: 200, it?.second ?: latest()) }

            path.endsWith("/releases/assets/7") -> {
                exchange.responseHeaders.add("Location", "http://127.0.0.1:${storagePort()}/apk")
                exchange.sendResponseHeaders(302, -1)
            }

            else -> exchange.reply(404, "{}")
        }
    }
    val base: String = "http://127.0.0.1:${api.address.port}"

    private fun storagePort() = storage.address.port

    fun latest(): String =
        """{"tag_name": "$version", "draft": false, "prerelease": false, "body": "### Added\n\n- **News**",
        "assets": [{"name": "notes.txt", "url": "$base/x", "size": 1},
        {"name": "jewelcase-mobile-$version.apk", "size": ${apk.size}, "digest": "sha256:$sha256",
        "url": "$base/repos/sobakah/jewelcase-android/releases/assets/7"}]}"""

    private fun HttpExchange.reply(status: Int, text: String) {
        val bytes = text.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private fun server(handle: (HttpExchange) -> Unit): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                synchronized(asked) { asked += exchange.requestURI.path }
                try {
                    handle(exchange)
                } finally {
                    exchange.close()
                }
            }
            start()
        }

    override fun close() {
        closing.countDown()
        api.stop(0)
        storage.stop(0)
    }
}
