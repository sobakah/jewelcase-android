package io.github.sobakah.jewelcase.mobile.spotify

import io.github.sobakah.jewelcase.mobile.SealedFile
import java.io.File
import org.json.JSONObject

/** The Spotify tokens in a [SealedFile]. One that no longer decrypts (key gone) counts as logged out. */
class KeystoreTokenStore(file: File) : TokenStore {
    private val file = SealedFile(file, SealedFile.keystoreKey("spotify-tokens"))

    @Volatile
    private var cached: StoredTokens? = null

    @Synchronized
    override fun load(): StoredTokens? {
        cached?.let { return it }
        val json = JSONObject(file.read()?.decodeToString() ?: return null)
        return StoredTokens(json.getString("access"), json.getString("refresh"), json.getLong("expiresAt"))
            .also { cached = it }
    }

    @Synchronized
    override fun save(tokens: StoredTokens) {
        val json = JSONObject()
            .put("access", tokens.accessToken)
            .put("refresh", tokens.refreshToken)
            .put("expiresAt", tokens.expiresAt)
        file.write(json.toString().toByteArray())
        cached = tokens
    }

    @Synchronized
    override fun clear() {
        cached = null
        file.delete()
    }
}
