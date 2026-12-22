package io.github.sobakah.jewelcase.mobile.spotify

/** The login in memory: one that holds, unless told otherwise. */
class MemoryTokens(@Volatile var tokens: StoredTokens? = StoredTokens("AT", "RT", Long.MAX_VALUE)) : TokenStore {
    override fun load() = tokens

    override fun save(tokens: StoredTokens) {
        this.tokens = tokens
    }

    override fun clear() {
        tokens = null
    }
}
