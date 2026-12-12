package io.github.sobakah.jewelcase.mobile.spotify

import androidx.annotation.StringRes
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import org.json.JSONObject

/**
 * Spotify login with Authorization Code and PKCE (DESIGN.md §5.2), in plain Kotlin so the JVM
 * tests can run it against a stand-in server. The base URLs are Spotify's unless a test says
 * otherwise. Tokens are never logged.
 */
class SpotifyAuth(
    /** Changed only by debug builds, for a stand-in server ([io.github.sobakah.jewelcase.mobile.AppContainer]). */
    @Volatile var accountsBase: String = ACCOUNTS_BASE,
    @Volatile var apiBase: String = API_BASE
) {
    /** What the app keeps while the browser is open: the verifier and the state it sent. */
    data class Pending(val clientId: String, val verifier: String, val state: String)

    data class Tokens(val accessToken: String, val refreshToken: String?, val expiresInSeconds: Long, val scope: String)

    /** [status]: the HTTP status, when Spotify answered. */
    class AuthException(@StringRes text: Int, vararg args: Any, message: String, val status: Int? = null) :
        WordedException(text, *args, message = message)

    fun start(clientId: String): Pending = Pending(clientId, Pkce.newVerifier(), Pkce.newState())

    /** The page the browser opens. */
    fun authorizeUrl(pending: Pending): String = "$accountsBase/authorize?" + form(
        "client_id" to pending.clientId,
        "response_type" to "code",
        "redirect_uri" to REDIRECT_URI,
        "code_challenge_method" to "S256",
        "code_challenge" to Pkce.challenge(pending.verifier),
        "scope" to SCOPES.joinToString(" "),
        "state" to pending.state
    )

    /**
     * The code from the redirect (`jewelcase-mobile://callback?code=…&state=…`), checked against
     * the pending request. Throws [AuthException] with Spotify's error or a mismatched state.
     */
    fun codeFromRedirect(redirect: String, pending: Pending): String {
        val query = URI(redirect).rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            val (key, value) = it.split('=', limit = 2).let { p -> p[0] to p.getOrElse(1) { "" } }
            URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
        }
        query["error"]?.let {
            throw AuthException(R.string.error_answered, "Spotify", it, message = "Spotify answered: $it")
        }
        if (query["state"] != pending.state) {
            throw AuthException(R.string.spotify_error_other_login, message = "The answer doesn't belong to this login")
        }
        return query["code"] ?: throw AuthException(
            R.string.spotify_error_incomplete,
            message = "Spotify sent no code"
        )
    }

    /** Exchanges the code for tokens (`POST /api/token`). Blocking: call it off the main thread. */
    fun exchange(code: String, pending: Pending): Tokens = tokens(
        form(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to REDIRECT_URI,
            "client_id" to pending.clientId,
            "code_verifier" to pending.verifier
        )
    )

    /** A new access token (and perhaps a new refresh token). Blocking. */
    fun refresh(clientId: String, refreshToken: String): Tokens = tokens(
        form("grant_type" to "refresh_token", "refresh_token" to refreshToken, "client_id" to clientId)
    )

    private fun tokens(body: String): Tokens {
        val json = request("$accountsBase/api/token", method = "POST", formBody = body)
        return Tokens(
            accessToken = json.getString("access_token"),
            refreshToken = json.optString("refresh_token").ifEmpty { null },
            expiresInSeconds = json.optLong("expires_in", 3600),
            scope = json.optString("scope")
        )
    }

    /** The account (`GET /v1/me`): one request from the account's allowance. */
    fun me(accessToken: String): SpotifyUser {
        val json = request("$apiBase/v1/me", bearer = accessToken)
        return SpotifyUser(json.getString("id"), json.optString("display_name").ifEmpty { json.getString("id") })
    }

    private fun request(
        url: String,
        method: String = "GET",
        formBody: String? = null,
        bearer: String? = null
    ): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            bearer?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (formBody != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.outputStream.use { it.write(formBody.toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val error = runCatching { JSONObject(text) }.getOrNull()
                val detail = error?.optString("error_description")?.ifEmpty { null }
                    ?: error?.optJSONObject("error")?.optString("message")?.ifEmpty { null }
                    ?: error?.optString("error")?.ifEmpty { null }
                val answer = "HTTP $status" + (detail?.let { ": $it" } ?: "")
                throw AuthException(R.string.error_answered, "Spotify", answer, message = answer, status = status)
            }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val REDIRECT_URI = "jewelcase-mobile://callback"
        const val ACCOUNTS_BASE = "https://accounts.spotify.com"
        const val API_BASE = "https://api.spotify.com"

        /** Which device Spotify plays on (DESIGN.md §6.1); added in phase 3, so older logins lack it. */
        const val PLAYBACK_STATE = "user-read-playback-state"

        /** The followed artists (CONCEPT.md §9.8); added after phase 5. */
        const val FOLLOW_READ = "user-follow-read"

        /** Following and unfollowing artists (`/me/library`, Jewelcase's); saving albums is `user-library-modify`. */
        const val FOLLOW_MODIFY = "user-follow-modify"

        /** Editing one's own playlists, their covers, removing them (DESIGN.md §5.5; Jewelcase's). */
        val EDITING =
            listOf("playlist-modify-private", "playlist-modify-public", "ugc-image-upload", "user-library-modify")

        /** Scopes added since the first logins: a login without one of them offers *Connect Again*. */
        val ADDED = listOf(PLAYBACK_STATE, FOLLOW_READ, FOLLOW_MODIFY) + EDITING

        /** A login [granted] these scopes (null: from before they were kept) lacks one of [ADDED]. */
        fun lacksAdded(granted: Set<String>?): Boolean = !granted.orEmpty().containsAll(ADDED)

        /** Reading, App Remote's own, and editing playlists (DESIGN.md §5.5). */
        val SCOPES = listOf(
            "playlist-read-private",
            "playlist-read-collaborative",
            "user-library-read",
            "app-remote-control",
            PLAYBACK_STATE,
            FOLLOW_READ,
            FOLLOW_MODIFY
        ) + EDITING

        private fun form(vararg pairs: Pair<String, String>) =
            pairs.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }
    }
}
