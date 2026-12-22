package io.github.sobakah.jewelcase.mobile.ui.search

import io.github.sobakah.jewelcase.mobile.spotify.SpotifyKind
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySearch
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Spotify's part of the Search tab. Spotify is asked 450 ms after typing stops (Jewelcase's
 * rule), each query once while the app runs, and not while only the library is shown: every kind
 * in one request, or only the kind chosen before searching (the owner, 2026-11-25). A chip chosen
 * afterwards narrows what is there without asking again ([SpotifySearch]).
 */
class SpotifySearchState(
    private val scope: CoroutineScope,
    asks: Flow<Ask>,
    private val search: suspend (String, SpotifyKind?) -> SpotifySearch.Found,
    private val searchMore: suspend (String, SpotifyKind) -> SpotifySearch.Found,
    /** A failure as the user reads it. */
    private val words: (Throwable) -> String
) {
    data class Ask(val query: String, val connected: Boolean, val wanted: Boolean, val kind: SpotifyKind?)

    private val _results = MutableStateFlow<SpotifyResults>(SpotifyResults.Idle)
    val results: StateFlow<SpotifyResults> = _results.asStateFlow()

    /** Raised to ask the same again. */
    private val round = MutableStateFlow(0)

    init {
        var lastQuery = ""
        scope.launch {
            combine(asks.distinctUntilChanged(), round) { ask, _ -> ask }.collectLatest { ask ->
                when {
                    ask.query.isEmpty() || !ask.wanted -> _results.value = SpotifyResults.Idle

                    !ask.connected -> _results.value = SpotifyResults.NotConnected

                    else -> {
                        // Only typing waits; a chip changed keeps what's shown until the answer.
                        val typed = ask.query != lastQuery
                        if (typed) delay(TYPING_PAUSE_MS)
                        lastQuery = ask.query
                        if (typed || _results.value !is SpotifyResults.Done) _results.value = SpotifyResults.Loading
                        _results.value = try {
                            SpotifyResults.Done(search(ask.query, ask.kind))
                        } catch (e: IOException) {
                            SpotifyResults.Failed(words(e))
                        }
                    }
                }
            }
        }
    }

    /** The keyboard's Search key: a search that failed is tried again. */
    fun askAgain() {
        if (_results.value is SpotifyResults.Failed) round.value++
    }

    /** *More From Spotify*: the next 10 of the kind chosen (one request). */
    fun more(query: String, kind: SpotifyKind) {
        val shown = _results.value as? SpotifyResults.Done ?: return
        if (shown.readingMore) return
        val asking = shown.copy(readingMore = true, moreFailed = null)
        _results.value = asking
        scope.launch {
            val answer = try {
                SpotifyResults.Done(searchMore(query, kind))
            } catch (e: IOException) {
                shown.copy(moreFailed = words(e))
            }
            // Only over what it was asked for: another search may show by now.
            _results.compareAndSet(asking, answer)
        }
    }

    private companion object {
        const val TYPING_PAUSE_MS = 450L
    }
}
