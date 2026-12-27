package io.github.sobakah.jewelcase.mobile.nas

import androidx.annotation.StringRes
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.plainMessage
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element

/** A file or folder on the NAS, below the folder it was listed from. */
data class DavEntry(
    /** "Artist/Album/01 Song.flac", relative to the listed folder. */
    val path: String,
    val folder: Boolean,
    val size: Long,
    /** Last change, Unix ms (0 when the server doesn't say). */
    val modified: Long
)

/** The NAS refused, didn't answer, or answered something that isn't WebDAV. */
class DavException(
    @StringRes text: Int,
    vararg args: Any,
    message: String,
    val status: Int = 0,
    /** Not even a refusal came: the NAS or the way to it is gone. */
    val noAnswer: Boolean = false
) : WordedException(text, *args, message = message)

/**
 * The NAS's files over WebDAV (HTTPS, Basic login; DESIGN.md §4.4): listing (`PROPFIND`, the
 * whole tree at once, or one level at a time where the server refuses that), downloading from an offset
 * (`Range`, with `If-Range` so a file changed meanwhile comes whole), and the sync files
 * (`PUT` to a temporary name, then `MOVE`). [certificates]: PEM text of certificates to trust
 * besides the system's (a home server's own authority, such as Caddy's).
 */
class WebDav(address: String, private val user: String, private val password: String, certificates: String? = null) {
    private val base: HttpUrl = normalize(address)
        ?: throw DavException(R.string.nas_error_address, address, message = "“$address” isn't an https:// address")
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .apply {
            val extra = parseCertificates(certificates.orEmpty())
            if (extra.isNotEmpty()) {
                val trust = trustWith(extra)
                val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
                sslSocketFactory(tls.socketFactory, trust)
            }
        }
        .build()

    /** The URL of [path] below the address (each segment encoded). */
    fun url(path: String): HttpUrl = base.newBuilder().apply {
        path.split('/').filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
    }.build()

    private fun folderUrl(path: String): HttpUrl {
        val url = url(path)
        return if (url.encodedPath.endsWith("/")) url else url.newBuilder().addPathSegment("").build()
    }

    private fun call(request: Request.Builder): Response {
        val response = try {
            http.newCall(request.header("Authorization", Credentials.basic(user, password, Charsets.UTF_8)).build())
                .execute()
        } catch (e: IOException) {
            throw DavException(
                R.string.nas_error_no_answer,
                e,
                message = "The NAS doesn't answer: ${plainMessage(e)}",
                noAnswer = true
            )
        }
        if (response.code in 200..299) return response
        response.close()
        val code = response.code
        val path = response.request.url.encodedPath
        throw when (code) {
            401 -> DavException(
                R.string.nas_error_login,
                message = "The NAS doesn't accept the user and password",
                status = code
            )

            403 -> DavException(R.string.nas_error_refused, message = "The NAS refused (403)", status = code)

            404 -> DavException(
                R.string.nas_error_not_found,
                path,
                message = "Not found on the NAS: $path",
                status = code
            )

            else -> DavException(R.string.nas_error_answered, code, message = "The NAS answered $code", status = code)
        }
    }

    /** The folder's direct children (not the folder itself). */
    fun list(folder: String): List<DavEntry> = propfind(folder, "1")

    /** What's below [folder] (not the folder itself) to [depth]: `1`, or `infinity` (all of it). */
    private fun propfind(folder: String, depth: String): List<DavEntry> {
        val url = folderUrl(folder)
        val body = PROPFIND_BODY.toRequestBody(XML)
        call(Request.Builder().url(url).method("PROPFIND", body).header("Depth", depth)).use { response ->
            val xml = response.body?.byteStream() ?: throw unreadable("it was empty")
            val asked = decode(url.encodedPath).trimEnd('/')
            return parseMultistatus(xml).mapNotNull { (href, entry) ->
                val path = decode(hrefPath(href)).trimEnd('/')
                when {
                    path == asked -> null

                    path.startsWith("$asked/") -> entry.copy(path = path.removePrefix("$asked/"))

                    // Behind a proxy that rewrites paths, say: every file would get a wrong path
                    // and the copies here would count as gone.
                    else -> throw unreadable("it names $path, outside $asked")
                }
            }
        }
    }

    /**
     * Every file below [folder]; names starting with a dot (and what's in such folders) are
     * left out, as the library's scan does. One `Depth: infinity` request (rclone answers it
     * with the whole tree); a server that refuses it, or answers only one level, is walked one
     * level at a time, a request per folder. What's in [excluded] (paths below [folder]) is left
     * out too, and passed over by the walk: it may be large, or not readable.
     */
    fun walk(folder: String, excluded: ExcludedFolders = ExcludedFolders()): List<DavEntry> {
        val all = try {
            propfind(folder, "infinity")
        } catch (e: DavException) {
            if (e.status !in INFINITY_REFUSED) throw e
            null
        }
        // An answer of one level only has folders but nothing below any of them.
        if (all != null && (all.none { it.folder } || all.any { '/' in it.path })) {
            return all.filter { entry ->
                !entry.folder && entry.path.split('/').none { it.startsWith(".") } && !excluded.has(entry.path)
            }
        }
        return walkByLevel(folder, excluded)
    }

    private fun walkByLevel(folder: String, excluded: ExcludedFolders): List<DavEntry> {
        val files = mutableListOf<DavEntry>()
        val pending = ArrayDeque(listOf(""))
        while (pending.isNotEmpty()) {
            val below = pending.removeFirst()
            val path = if (below.isEmpty()) folder else "$folder/$below"
            for (entry in list(path)) {
                val name = entry.path.substringAfterLast('/')
                if (name.startsWith(".")) continue
                val relative = if (below.isEmpty()) entry.path else "$below/${entry.path}"
                if (excluded.has(relative)) continue
                if (entry.folder) pending += relative else files += entry.copy(path = relative)
            }
        }
        return files
    }

    /** The folder exists and the login works. */
    fun check(folder: String) {
        list(folder)
    }

    /**
     * [path] from byte [from] on; [modified] (Unix ms) is the date the caller listed, so a file
     * changed since comes whole ([Download.partial] false) instead of a mix of two versions.
     */
    fun download(path: String, from: Long = 0, modified: Long = 0): Download {
        val request = Request.Builder().url(url(path))
        if (from > 0) {
            request.header("Range", "bytes=$from-")
            if (modified > 0) request.header("If-Range", httpDate(modified))
        }
        val response = call(request)
        val body = response.body ?: run {
            response.close()
            throw nothingFor(path)
        }
        return Download(body.byteStream(), partial = response.code == 206, response)
    }

    /** A download's stream: [partial] when it starts at the offset asked for. Close it. */
    class Download(val stream: InputStream, val partial: Boolean, private val response: Response) : AutoCloseable {
        override fun close() = response.close()
    }

    fun readText(path: String): String = call(Request.Builder().url(url(path))).use { response ->
        response.body?.string() ?: throw nothingFor(path)
    }

    fun put(path: String, bytes: ByteArray) {
        call(Request.Builder().url(url(path)).put(bytes.toRequestBody(OCTETS))).close()
    }

    /** Renames [from] to [to], replacing it. */
    fun move(from: String, to: String) {
        call(
            Request.Builder().url(url(from)).method("MOVE", null)
                .header("Destination", url(to).toString())
                .header("Overwrite", "T")
        ).close()
    }

    companion object {
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val OCTETS = "application/octet-stream".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"""

        /**
         * How servers refuse `Depth: infinity`: 403 (RFC 4918's `propfind-finite-depth`), 400,
         * or not at all (405, 501).
         */
        private val INFINITY_REFUSED = setOf(400, 403, 405, 501)

        /** Read: RFC 1123 as servers write it (a one-digit day too). */
        private val HTTP_DATE: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME

        /**
         * Written: HTTP's fixed form, the day always with two digits. RFC 1123's formatter
         * writes "Thu, 3 Dec", which Go's servers (rclone) don't take as a date: `If-Range`
         * then never matched from the 1st to the 9th, and a resumed download started over.
         */
        private val IMF_FIXDATE: DateTimeFormatter =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH)

        /** `https://nas.local:8447` with a trailing slash; plain http only for tests and debug builds' stand-ins. */
        fun normalize(address: String): HttpUrl? {
            val trimmed = address.trim().ifEmpty { return null }
            val full = if ("://" in trimmed) trimmed else "https://$trimmed"
            val url = full.toHttpUrlOrNull() ?: return null
            return if (url.encodedPath.endsWith("/")) url else url.newBuilder().addPathSegment("").build()
        }

        private fun unreadable(why: String) =
            DavException(R.string.nas_error_not_webdav, message = "The NAS's answer isn't WebDAV: $why")

        private fun nothingFor(path: String) =
            DavException(R.string.nas_error_nothing_sent, path, message = "The NAS sent nothing for $path")

        fun httpDate(millis: Long): String =
            IMF_FIXDATE.format(ZonedDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC))

        private fun parseDate(text: String): Long =
            runCatching { ZonedDateTime.parse(text.trim(), HTTP_DATE).toInstant().toEpochMilli() }.getOrDefault(0L)

        private fun decode(text: String): String = URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")

        /** An href is a path, or a whole URL. */
        private fun hrefPath(href: String): String = href.toHttpUrlOrNull()?.encodedPath ?: href

        /** (href, entry) for each `response` of a 207 Multi-Status. */
        fun parseMultistatus(xml: InputStream): List<Pair<String, DavEntry>> {
            val document = try {
                builder().parse(xml)
            } catch (e: Exception) {
                throw unreadable(plainMessage(e))
            }
            val responses = document.getElementsByTagNameNS("DAV:", "response")
            return (0 until responses.length).mapNotNull { i ->
                val response = responses.item(i) as Element
                val href = response.first("href")?.textContent?.trim() ?: return@mapNotNull null
                val folder = response.first("collection") != null
                val size = response.first("getcontentlength")?.textContent?.trim()?.toLongOrNull() ?: 0L
                val modified = response.first("getlastmodified")?.textContent?.let(::parseDate) ?: 0L
                href to DavEntry(href, folder, size, modified)
            }
        }

        /**
         * A namespace-aware parser that reads no external entities: the JDK's is told so (in the
         * tests); Android's doesn't know the feature and never loads them (it threw before, and
         * the check crashed the app).
         */
        private fun builder() = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            try {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            } catch (_: javax.xml.parsers.ParserConfigurationException) {
                // Android's parser: no such feature, no external entities either.
            }
        }.newDocumentBuilder()

        private fun Element.first(name: String): Element? =
            getElementsByTagNameNS("DAV:", name).let { if (it.length > 0) it.item(0) as Element else null }

        /** The certificates in PEM text; none for text without one. */
        fun parseCertificates(pem: String): List<X509Certificate> {
            val blocks = Regex("-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----").findAll(pem)
            val factory = CertificateFactory.getInstance("X.509")
            return blocks.mapNotNull { block ->
                runCatching {
                    factory.generateCertificate(ByteArrayInputStream(block.value.toByteArray())) as X509Certificate
                }.getOrNull()
            }.toList()
        }

        /** Only the certificate blocks of PEM text (a file may hold a key too, which isn't kept). */
        fun certificateBlocks(text: String): String =
            Regex("-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----").findAll(text)
                .joinToString("\n") { it.value }.let { if (it.isEmpty()) it else it + "\n" }

        /**
         * The platform's trust manager over the system's authorities and [extra] ones: a server
         * is trusted when either vouches for it (no trust logic of our own).
         */
        private fun trustWith(extra: List<X509Certificate>): X509TrustManager {
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null)
                trustManager(null).acceptedIssuers.forEachIndexed { i, cert -> setCertificateEntry("system-$i", cert) }
                extra.forEachIndexed { i, cert -> setCertificateEntry("extra-$i", cert) }
            }
            return trustManager(store)
        }

        private fun trustManager(store: KeyStore?): X509TrustManager {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(store)
            return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        }
    }
}
