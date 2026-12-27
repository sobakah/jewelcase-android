package io.github.sobakah.jewelcase.mobile.nas

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * A WebDAV server over [root] for the tests (no network): PROPFIND (Depth 1, and infinity as
 * [infinity] says), GET with
 * Range/If-Range, PUT, MOVE, behind Basic login [user]/[password]; over HTTPS with the test
 * authority's certificate when [tls]. Records each request's method and path.
 */
class DavStandIn(
    val root: File,
    private val user: String = "phone",
    private val password: String = "secret",
    tls: Boolean = false
) : AutoCloseable {
    val requests = mutableListOf<String>()

    /** The offset each GET started at (0 without a Range or when If-Range didn't match). */
    val starts = mutableListOf<Int>()

    /** How `Depth: infinity` is answered: the whole tree (as rclone does), refused, or one level only. */
    enum class Infinity { Whole, Refused, OneLevel }

    @Volatile
    var infinity = Infinity.Whole

    /** Folders (their paths in [root]) the server refuses to list. */
    val unreadable = mutableSetOf<String>()

    /** Breaks each GET off after this many bytes (a lost connection), when set. */
    @Volatile
    var cutAfter: Long? = null

    private val server: HttpServer = if (tls) {
        HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            httpsConfigurator =
                HttpsConfigurator(tlsContext())
        }
    } else {
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    }

    val address: String = "${if (tls) "https" else "http"}://127.0.0.1:${server.address.port}/dav"

    init {
        server.createContext("/dav") { exchange ->
            try {
                handle(exchange)
            } catch (e: Exception) {
                // A handler that throws gets its connection closed: the client sees it break off.
                if (cutAfter != null) throw e
                runCatching { exchange.sendResponseHeaders(500, -1) }
            } finally {
                exchange.close()
            }
        }
        server.start()
    }

    override fun close() = server.stop(0)

    private fun file(path: String): File {
        val relative = URLDecoder.decode(path.removePrefix("/dav").replace("+", "%2B"), "UTF-8").trim('/')
        val file = File(root, relative).canonicalFile
        require(file.path.startsWith(root.canonicalPath)) { "outside the root" }
        return file
    }

    private fun handle(exchange: HttpExchange) {
        val method = exchange.requestMethod
        val path = exchange.requestURI.rawPath
        synchronized(requests) { requests += "$method $path" }
        val expected = "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())
        if (exchange.requestHeaders.getFirst("Authorization") != expected) {
            exchange.responseHeaders.add("WWW-Authenticate", "Basic realm=\"nas\"")
            return exchange.sendResponseHeaders(401, -1)
        }
        val file = file(path)
        when (method) {
            "PROPFIND" -> propfind(exchange, file, path)

            "GET" -> get(exchange, file)

            "PUT" -> {
                file.parentFile.mkdirs()
                file.writeBytes(exchange.requestBody.readBytes())
                exchange.sendResponseHeaders(201, -1)
            }

            "MOVE" -> {
                val to = file(URI(exchange.requestHeaders.getFirst("Destination")).rawPath)
                if (!file.exists()) return exchange.sendResponseHeaders(404, -1)
                to.delete()
                file.renameTo(to)
                exchange.sendResponseHeaders(201, -1)
            }

            else -> exchange.sendResponseHeaders(405, -1)
        }
    }

    private fun propfind(exchange: HttpExchange, file: File, path: String) {
        if (!file.exists()) return exchange.sendResponseHeaders(404, -1)
        if (file.relativeTo(root).invariantSeparatorsPath in unreadable) return exchange.sendResponseHeaders(403, -1)
        val whole = exchange.requestHeaders.getFirst("Depth") == "infinity"
        if (whole && infinity == Infinity.Refused) return exchange.sendResponseHeaders(403, -1)
        val below = when {
            !file.isDirectory -> emptyList()
            whole && infinity == Infinity.Whole -> file.walk().drop(1).sortedBy { it.path }.toList()
            else -> file.listFiles().orEmpty().sortedBy { it.name }
        }
        val entries = listOf(file) + below
        val xml = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?><D:multistatus xmlns:D="DAV:">""")
            for (entry in entries) {
                val relative = entry.relativeTo(root).invariantSeparatorsPath
                val href = "/dav/" + relative.split('/').filter { it.isNotEmpty() }
                    .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") } +
                    if (entry.isDirectory) "/" else ""
                append("<D:response><D:href>$href</D:href><D:propstat><D:prop>")
                if (entry.isDirectory) {
                    append("<D:resourcetype><D:collection/></D:resourcetype>")
                } else {
                    append("<D:resourcetype/><D:getcontentlength>${entry.length()}</D:getcontentlength>")
                }
                append("<D:getlastmodified>${fixdate(entry.lastModified())}</D:getlastmodified>")
                append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>")
            }
            append("</D:multistatus>")
        }.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/xml; charset=utf-8")
        exchange.sendResponseHeaders(207, xml.size.toLong())
        exchange.responseBody.use { it.write(xml) }
    }

    private fun get(exchange: HttpExchange, file: File) {
        if (!file.isFile) return exchange.sendResponseHeaders(404, -1)
        val bytes = file.readBytes()
        val range = exchange.requestHeaders.getFirst("Range")?.let { Regex("bytes=(\\d+)-").find(it) }
        val ifRange = exchange.requestHeaders.getFirst("If-Range")
        // As Go's servers (rclone) do: a date not in HTTP's fixed form doesn't match.
        val unchanged = ifRange == null || ifRange == fixdate(file.lastModified())
        val from = if (range != null && unchanged) range.groupValues[1].toInt() else 0
        synchronized(starts) { starts += from }
        val body = bytes.copyOfRange(from, bytes.size)
        if (from > 0) exchange.responseHeaders.add("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
        exchange.sendResponseHeaders(if (from > 0) 206 else 200, body.size.toLong())
        val out = exchange.responseBody
        val cut = cutAfter
        if (cut != null && cut < body.size) {
            out.write(body, 0, cut.toInt())
            out.flush()
            // The exchange closes with the body short. Not `out.use`: closed first, the body would
            // keep the connection open, and the client would wait out its time limit.
            throw IllegalStateException("cut off")
        }
        out.use { it.write(body) }
    }

    companion object {
        /** HTTP's fixed date form, written here apart from the client's. */
        fun fixdate(millis: Long): String = java.time.format.DateTimeFormatter
            .ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", java.util.Locale.ENGLISH)
            .format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC))

        val authority: String = DavStandIn::class.java.getResource("/nas/test-authority.crt")!!.readText()

        private fun tlsContext(): SSLContext {
            val keys = KeyStore.getInstance("PKCS12").apply {
                DavStandIn::class.java.getResourceAsStream("/nas/server.p12")!!.use {
                    load(it, "test-only".toCharArray())
                }
            }
            val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, "test-only".toCharArray())
            }
            return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        }
    }
}
