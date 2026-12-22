package io.github.sobakah.jewelcase.mobile.ui.search

import io.github.sobakah.jewelcase.mobile.spotify.SpotifyArtist
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyKind
import io.github.sobakah.jewelcase.mobile.spotify.SpotifySearch
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the Search tab shows of Spotify while queries, failures and further pages overlap. */
class SpotifySearchStateTest {
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val asks = MutableStateFlow(ask("rm"))
    private val searched = mutableListOf<String>()
    private var failing = false
    private val moreAnswer = CompletableDeferred<Unit>()
    private val state = SpotifySearchState(
        scope,
        asks,
        search = { query, _ ->
            searched += query
            if (failing) throw IOException("offline")
            found(query)
        },
        searchMore = { query, _ ->
            moreAnswer.await()
            found("$query, more")
        },
        words = { it.message.orEmpty() }
    )

    @After
    fun stop() = scope.cancel()

    private fun ask(query: String) = SpotifySearchState.Ask(query, connected = true, wanted = true, SpotifyKind.Artist)

    /** An answer told apart by its one artist's library key. */
    private fun found(key: String) = SpotifySearch.Found(
        emptyList(),
        emptyList(),
        listOf(SpotifySearch.ArtistResult(SpotifyArtist("a", "A", null, emptyList()), key))
    )

    private suspend fun shows(wanted: SpotifyResults) = withTimeout(5_000) { state.results.first { it == wanted } }

    @Test
    fun moreOfAnEarlierSearchDoesntReplaceTheOneShown() = runBlocking {
        shows(SpotifyResults.Done(found("rm")))
        state.more("rm", SpotifyKind.Artist)
        asks.value = ask("iu")
        shows(SpotifyResults.Done(found("iu")))
        moreAnswer.complete(Unit)
        delay(200)
        assertEquals(SpotifyResults.Done(found("iu")), state.results.value)
    }

    @Test
    fun theSearchKeyTriesAFailedSearchAgain() = runBlocking {
        failing = true
        asks.value = ask("jin")
        shows(SpotifyResults.Failed("offline"))
        failing = false
        state.askAgain()
        shows(SpotifyResults.Done(found("jin")))
        // One that worked isn't asked again.
        state.askAgain()
        delay(200)
        assertEquals(2, searched.count { it == "jin" })
    }
}
