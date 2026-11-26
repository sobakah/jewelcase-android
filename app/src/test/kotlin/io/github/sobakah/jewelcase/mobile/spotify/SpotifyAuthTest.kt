package io.github.sobakah.jewelcase.mobile.spotify

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The login against a stand-in for Spotify's accounts and API servers (no network). */
class SpotifyAuthTest {
    private lateinit var server: HttpServer
    private lateinit var auth: SpotifyAuth
    private val requests = mutableListOf<Pair<String, String>>() // path, body or Authorization

    private fun parse(form: String) = form.split('&').associate {
        val (k, v) = it.split('=', limit = 2)
        URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
    }

    @Before
    fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/token") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            requests += "/api/token" to body
            val form = parse(body)
            val (status, answer) = if (form["code"] == "good-code") {
                200 to
                    """{"access_token":"AT","token_type":"Bearer","expires_in":3600,"refresh_token":"RT","scope":"user-library-read"}"""
            } else {
                400 to """{"error":"invalid_grant","error_description":"Invalid authorization code"}"""
            }
            exchange.sendResponseHeaders(status, 0)
            exchange.responseBody.use { it.write(answer.toByteArray()) }
        }
        server.createContext("/v1/me") { exchange ->
            requests += "/v1/me" to exchange.requestHeaders.getFirst("Authorization").orEmpty()
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write("""{"id":"someone","display_name":"Some One"}""".toByteArray()) }
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        auth = SpotifyAuth(accountsBase = base, apiBase = base)
    }

    @After
    fun stopServer() = server.stop(0)

    @Test
    fun authorizeUrlCarriesClientRedirectChallengeAndState() {
        val pending = auth.start("abc123")
        val query = parse(URI(auth.authorizeUrl(pending)).rawQuery)
        assertEquals("abc123", query["client_id"])
        assertEquals("code", query["response_type"])
        assertEquals("jewelcase-mobile://callback", query["redirect_uri"])
        assertEquals("S256", query["code_challenge_method"])
        assertEquals(Pkce.challenge(pending.verifier), query["code_challenge"])
        assertEquals(pending.state, query["state"])
        assertTrue(
            query.getValue("scope").split(' ').containsAll(listOf("playlist-read-private", "app-remote-control"))
        )
    }

    @Test
    fun theRedirectsCodeIsExchangedWithTheVerifier() {
        val pending = auth.start("abc123")
        val code = auth.codeFromRedirect("jewelcase-mobile://callback?code=good-code&state=${pending.state}", pending)
        val tokens = auth.exchange(code, pending)
        assertEquals("AT", tokens.accessToken)
        assertEquals("RT", tokens.refreshToken)
        val sent = parse(requests.single().second)
        assertEquals("authorization_code", sent["grant_type"])
        assertEquals(pending.verifier, sent["code_verifier"])
        assertEquals("abc123", sent["client_id"])
        assertEquals("jewelcase-mobile://callback", sent["redirect_uri"])
    }

    @Test
    fun theAccountIsAskedWithTheToken() {
        assertEquals(SpotifyUser("someone", "Some One"), auth.me("AT"))
        assertEquals("/v1/me" to "Bearer AT", requests.single())
    }

    @Test
    fun spotifysErrorsAreShown() {
        val pending = auth.start("abc123")
        val error = assertThrows(SpotifyAuth.AuthException::class.java) { auth.exchange("bad-code", pending) }
        assertEquals("HTTP 400: Invalid authorization code", error.message)

        val denied = assertThrows(SpotifyAuth.AuthException::class.java) {
            auth.codeFromRedirect("jewelcase-mobile://callback?error=access_denied&state=${pending.state}", pending)
        }
        assertEquals("Spotify answered: access_denied", denied.message)
    }

    @Test
    fun anAnswerToAnotherLoginIsRefused() {
        val pending = auth.start("abc123")
        assertThrows(SpotifyAuth.AuthException::class.java) {
            auth.codeFromRedirect("jewelcase-mobile://callback?code=good-code&state=forged", pending)
        }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun aLoginWithoutAPermissionAddedSinceAsksToConnectAgain() {
        val all = (SpotifyAuth.SCOPES + SpotifyAuth.ADDED).toSet()
        assertFalse(SpotifyAuth.lacksAdded(all))
        // A login from before following artists was added (the 0.3.0 logins).
        assertTrue(SpotifyAuth.lacksAdded(all - SpotifyAuth.FOLLOW_MODIFY))
        // From before the scopes were kept.
        assertTrue(SpotifyAuth.lacksAdded(null))
    }
}
