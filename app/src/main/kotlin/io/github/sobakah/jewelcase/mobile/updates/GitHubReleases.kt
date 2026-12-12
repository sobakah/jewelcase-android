package io.github.sobakah.jewelcase.mobile.updates

import androidx.annotation.StringRes
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** GitHub answered, but not with what was asked for. */
class GitHubRefused(@StringRes text: Int, vararg args: Any, message: String) :
    WordedException(text, *args, message = message)

/** Jewelcase Mobile's releases on GitHub (a public repository, no login). Blocking. */
class GitHubReleases(private val userAgent: String, @Volatile var base: String = BASE) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var downloading: Call? = null

    /** The latest release's JSON as GitHub sends it (drafts and pre-releases aside). */
    fun latest(): String =
        answer(call("$base/repos/$REPOSITORY/releases/latest", "application/vnd.github+json")).use { response ->
            response.body?.string().orEmpty()
        }

    /**
     * Writes the APK to [out], telling [progress] the bytes so far. Throws when what came isn't
     * what the release lists (its size and SHA-256).
     */
    fun download(apk: Release.Apk, out: OutputStream, progress: (Long) -> Unit) {
        val call = call(apk.url, "application/octet-stream")
        downloading = call
        try {
            answer(call).use { response ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(BUFFER)
                var done = 0L
                response.body?.byteStream()?.let { stream ->
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        done += read
                        if (done > apk.size) break
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        progress(done)
                    }
                }
                val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
                if (done != apk.size || (apk.sha256 != null && apk.sha256 != sha256)) {
                    throw WordedException(
                        R.string.update_error_damaged,
                        message = "The APK isn't the one the release lists ($done of ${apk.size} bytes)"
                    )
                }
            }
        } finally {
            downloading = null
        }
    }

    /** Breaks the running download off, also while it waits for the network. */
    fun cancelDownload() {
        downloading?.cancel()
    }

    private fun call(url: String, accept: String): Call {
        val address = url.toHttpUrlOrNull() ?: throw WordedException(
            R.string.error_unreadable,
            "GitHub",
            message = "GitHub's answer has no address"
        )
        val request = Request.Builder().url(address)
            .header("User-Agent", userAgent)
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
        return http.newCall(request.build())
    }

    private fun answer(call: Call): Response {
        val response = call.execute()
        if (response.isSuccessful) return response
        response.close()
        val status = response.code
        throw GitHubRefused(
            R.string.error_answered,
            "GitHub",
            "HTTP $status",
            message = "GitHub answered $status"
        )
    }

    companion object {
        const val BASE = "https://api.github.com"
        const val REPOSITORY = "sobakah/jewelcase-android"
        private const val BUFFER = 64 * 1024
    }
}
