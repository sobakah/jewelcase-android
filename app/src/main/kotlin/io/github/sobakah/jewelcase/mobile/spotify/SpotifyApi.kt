package io.github.sobakah.jewelcase.mobile.spotify

import androidx.annotation.StringRes
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The account (`GET /v1/me`). */
data class SpotifyUser(val id: String, val displayName: String)

/** One of the account's playlists (`GET /me/playlists`). */
data class PlaylistSummary(
    val id: String,
    val name: String,
    val ownerId: String?,
    val ownerName: String?,
    val collaborative: Boolean,
    val snapshotId: String,
    /** `null` when Spotify doesn't say (others' playlists in Development Mode). */
    val total: Int?,
    val imageUrl: String?
)

/** A song as Spotify describes it (from a playlist or Liked Songs). */
data class SpotifySong(
    val uri: String,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val isrc: String?,
    val imageUrl: String?,
    val isLocal: Boolean,
    val isPlayable: Boolean
)

/** A position in a playlist; [song] is `null` for episodes and other non-songs. */
data class PlaylistEntry(val position: Int, val song: SpotifySong?, val addedAt: Long?)

/** A Spotify song's album and its artists (ID and name), from `GET /tracks/{id}`. */
data class SpotifyTrackLinks(val album: SpotifyAlbum?, val artists: List<Pair<String, String>>)

/** An album on Spotify (saved, or an artist's release; CONCEPT.md §9.8). */
data class SpotifyAlbum(
    val id: String,
    val name: String,
    val artists: List<String>,
    val artistIds: List<String>,
    val year: Int?,
    /** "album", "single" or "compilation". */
    val albumType: String,
    val trackCount: Int,
    /** About 300 px, for tiles. */
    val imageUrl: String?,
    /** About 640 px, for the album page. */
    val largeImageUrl: String?,
    val upc: String?
)

/** An artist on Spotify (followed, or opened from a Spotify album). */
data class SpotifyArtist(val id: String, val name: String, val imageUrl: String?, val genres: List<String>)

/** What a search found ([SpotifyApi.search]), in Spotify's order. */
data class SpotifyFound(
    val songs: List<SpotifySong>,
    val albums: List<SpotifyAlbum>,
    val artists: List<SpotifyArtist>,
    /** The kinds Spotify has more of (a `next` page). */
    val more: Set<SpotifyKind> = emptySet()
)

/** What a search asks Spotify for (`type`). */
enum class SpotifyKind(val type: String) {
    Song("track"),
    Album("album"),
    Artist("artist")
}

/** One of an album's songs (`GET /albums/{id}`: no ISRC in these). */
data class SpotifyAlbumSong(val song: SpotifySong, val disc: Int, val number: Int)

/** The device Spotify plays on (`GET /me/player`): "Pixel 11 Pro", "Smartphone". */
data class SpotifyDevice(val name: String, val type: String)

/** A page of a list: its entries, the list's length, and the next page's URL. */
data class Page<T>(val items: List<T>, val total: Int, val next: String?)

/** What went wrong with a request. Network trouble stays a plain [IOException]. */
sealed class SpotifyException(@StringRes text: Int, vararg args: Any, message: String) :
    WordedException(text, *args, message = message) {
    /** Spotify asks to wait; for longer waits, requests of that kind fail here until then. */
    class RateLimited(val waitSeconds: Long) :
        SpotifyException(
            R.string.spotify_wait_minutes,
            waitSeconds / 60 + 1,
            message = "Spotify asks to wait $waitSeconds s"
        )

    /** The login is gone (revoked, or the refresh token no longer works). */
    class LoggedOut :
        SpotifyException(R.string.spotify_logged_out, message = "The Spotify login is no longer valid")

    class Status(val status: Int, detail: String?) :
        SpotifyException(
            R.string.error_answered,
            "Spotify",
            "HTTP $status" + (detail?.let { ": $it" } ?: ""),
            message = "Spotify answered $status" + (detail?.let { ": $it" } ?: "")
        )
}

/** The tokens as kept: the access token's end in Unix milliseconds. */
data class StoredTokens(val accessToken: String, val refreshToken: String, val expiresAt: Long)

/** Where the tokens live ([KeystoreTokenStore] in the app). */
interface TokenStore {
    fun load(): StoredTokens?

    fun save(tokens: StoredTokens)

    fun clear()
}

/**
 * The Web API (DESIGN.md §5.3), as far as reading playlists goes. Blocking: call it off the
 * main thread. Follows Jewelcase's `spotify` crate: the token is refreshed once on 401, short
 * rate limits (up to 10 s) are waited out once, a longer one blocks that kind of request
 * ([requestKind]) until it's over, so asking again can't make it longer (the allowance is the
 * account's, shared with the desktop). Requests are counted for the log; tokens never are.
 */
class SpotifyApi(
    private val tokens: TokenStore,
    private val auth: SpotifyAuth,
    @Volatile var apiBase: String = SpotifyAuth.API_BASE,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = Thread::sleep,
    /** Told about each new long block (kind, until in Unix ms), to keep it across restarts. */
    private val onBlock: (String, Long) -> Unit = { _, _ -> },
    /** The blocks kept from before (kind → until, Unix ms); read once, before the first request. */
    private val keptBlocks: () -> Map<String, Long> = { emptyMap() },
    private val log: (String) -> Unit = {}
) {
    /** Needed to refresh the token. */
    @Volatile
    var clientId: String? = null

    private val blocked = mutableMapOf<String, Long>()
    private var keptBlocksRead = false
    private val counts = sortedMapOf<String, Int>()
    private val lock = Any()

    /** The latest end of a block now in force, if any (Unix ms). */
    fun blockedUntil(): Long? = synchronized(lock) { blocked.values.filter { it > clock() }.maxOrNull() }

    /** "me/playlists 1, playlists 3" since the last call, for the log; `null` if none. */
    fun takeRequestCounts(): String? = synchronized(lock) {
        if (counts.isEmpty()) return null
        counts.entries.joinToString(", ") { "${it.key} ${it.value}" }.also { counts.clear() }
    }

    fun me(): SpotifyUser {
        val json = get("$apiBase/v1/me")
        return SpotifyUser(json.getString("id"), json.optString("display_name").ifEmpty { json.getString("id") })
    }

    fun playlists(): List<PlaylistSummary> = getAll("$apiBase/v1/me/playlists?limit=50").mapNotNull(::parsePlaylist)

    /** A playlist's songs; [SpotifyException.Status] 403 for others' playlists in Development Mode. */
    fun playlistItems(id: String): List<PlaylistEntry> =
        getAll("$apiBase/v1/playlists/${encode(id)}/items?limit=50&market=from_token")
            .mapIndexed { position, row -> parseEntry(row, position) }

    /**
     * Where Spotify plays now, `null` when it plays nowhere (204). Asked once when the queue
     * starts a Spotify song after starting or resuming, never polled (DESIGN.md §6.1); needs
     * `user-read-playback-state`.
     */
    fun player(): SpotifyDevice? {
        val device = get("$apiBase/v1/me/player").optJSONObject("device") ?: return null
        return SpotifyDevice(device.optString("name"), device.optString("type"))
    }

    // Editing one's own playlists (DESIGN.md §5.5; Jewelcase's `spotify/src/lib.rs`) ----------

    /** A playlist's snapshot now (one small request). */
    fun playlistSnapshot(id: String): String =
        get("$apiBase/v1/playlists/${encode(id)}?fields=snapshot_id").getString("snapshot_id")

    /** Adds [uris] at [position] (the end when null), at most 100 a request; the new snapshot. */
    fun addItems(id: String, uris: List<String>, position: Int?): String {
        var snapshot = ""
        uris.chunked(MAX_ITEMS).forEachIndexed { i, chunk ->
            val body = JSONObject().put("uris", JSONArray(chunk))
            position?.let { body.put("position", it + i * MAX_ITEMS) }
            snapshot = send("POST", "$apiBase/v1/playlists/${encode(id)}/items", body).optString("snapshot_id")
        }
        return snapshot
    }

    /** Removes every copy of [uris] (Spotify's way); the new snapshot. */
    fun removeItems(id: String, uris: List<String>, snapshot: String?): String {
        var current = snapshot
        for (chunk in uris.distinct().chunked(MAX_ITEMS)) {
            val body = JSONObject().put("items", JSONArray(chunk.map { JSONObject().put("uri", it) }))
            current?.let { body.put("snapshot_id", it) }
            current = send("DELETE", "$apiBase/v1/playlists/${encode(id)}/items", body).optString("snapshot_id")
        }
        return current.orEmpty()
    }

    /** Moves [length] songs from [start] to before [before] (indices before the move); the new snapshot. */
    fun moveItems(id: String, start: Int, before: Int, length: Int, snapshot: String?): String {
        val body = JSONObject().put("range_start", start).put("insert_before", before).put("range_length", length)
        snapshot?.let { body.put("snapshot_id", it) }
        return send("PUT", "$apiBase/v1/playlists/${encode(id)}/items", body).optString("snapshot_id")
    }

    /** A new private playlist of the account's (Jewelcase's *Create on Spotify*): its id and snapshot. */
    fun createPlaylist(name: String): Pair<String, String> {
        val body = JSONObject().put("name", name).put("description", "Made with Jewelcase").put("public", false)
        val json = send("POST", "$apiBase/v1/me/playlists", body)
        return json.getString("id") to json.optString("snapshot_id")
    }

    /** A new cover for one's own playlist: a JPEG of at most 256 KB as base64 (Spotify's rule). */
    fun uploadCover(id: String, jpegBase64: String) {
        request("PUT", "$apiBase/v1/playlists/${encode(id)}/images", jpegBase64.toByteArray(), "image/jpeg")
    }

    /**
     * Deletes one's own playlist, unfollows someone else's (Jewelcase's way,
     * `DELETE /me/library`; needs `user-library-modify`).
     */
    fun removeFromLibrary(playlistId: String) {
        request("DELETE", "$apiBase/v1/me/library?uris=${encode("spotify:playlist:$playlistId")}", null, null)
    }

    /**
     * Saves an album or follows an artist (`PUT /me/library`, since February 2026; needs
     * `user-library-modify`, for artists `user-follow-modify`), or takes it out again
     * (`DELETE /me/library`). [uri]: `spotify:album:…` or `spotify:artist:…`.
     */
    fun setInLibrary(uri: String, on: Boolean) {
        request(if (on) "PUT" else "DELETE", "$apiBase/v1/me/library?uris=${encode(uri)}", null, null)
    }

    /** Whether an album is saved, an artist followed (`GET /me/library/contains`). */
    fun inLibrary(uri: String): Boolean {
        val text = requestText("GET", "$apiBase/v1/me/library/contains?uris=${encode(uri)}", null, null)
        return readable(text) { JSONArray(it) }.optBoolean(0)
    }

    fun renamePlaylist(id: String, name: String) {
        send("PUT", "$apiBase/v1/playlists/${encode(id)}", JSONObject().put("name", name))
    }

    /** Up to 10 songs for [query] (Development Mode's most, and no `market=from_token`; DESIGN.md §5.1). */
    fun searchSongs(query: String): List<SpotifySong> {
        val json = get("$apiBase/v1/search?type=track&limit=10&q=${encode(query)}")
        return json.optJSONObject("tracks")?.optJSONArray("items").objects().mapNotNull { parseSong(it, false) }
    }

    /**
     * The Search tab's one request (Jewelcase's *Spotify in search*): up to 10 songs, albums and
     * artists for [query] (Development Mode's most each), or only the [kinds] chosen, from
     * [offset] on (*More From Spotify*).
     */
    fun search(query: String, kinds: Collection<SpotifyKind> = SpotifyKind.entries, offset: Int = 0): SpotifyFound {
        val types = kinds.joinToString(",") { it.type }
        val json =
            get(
                "$apiBase/v1/search?type=$types&limit=10${if (offset > 0) "&offset=$offset" else ""}&q=${encode(query)}"
            )
        fun more(key: String) =
            json.optJSONObject(key)?.let { !it.isNull("next") && it.optString("next").isNotEmpty() } == true
        return SpotifyFound(
            songs = json.optJSONObject("tracks")?.optJSONArray("items").objects().mapNotNull { parseSong(it, false) },
            albums = json.optJSONObject("albums")?.optJSONArray("items").objects().mapNotNull { parseAlbum(it) },
            artists = json.optJSONObject("artists")?.optJSONArray("items").objects().mapNotNull { parseArtist(it) },
            more = setOfNotNull(
                SpotifyKind.Song.takeIf { more("tracks") },
                SpotifyKind.Album.takeIf { more("albums") },
                SpotifyKind.Artist.takeIf { more("artists") }
            )
        )
    }

    /**
     * Artists of exactly this name (case aside) among Spotify's first 10 for it: one request,
     * only when asked for (choosing an artist's picture).
     */
    fun searchArtists(name: String): List<SpotifyArtist> {
        val json = get("$apiBase/v1/search?type=artist&limit=10&q=${encode(name)}")
        return json.optJSONObject("artists")?.optJSONArray("items").objects().mapNotNull { parseArtist(it) }
            .filter { it.name.trim().equals(name.trim(), ignoreCase = true) }
    }

    /** Saved albums' first page (the newest): enough to tell whether anything changed. */
    fun savedAlbumsFirstPage(): Page<SpotifyAlbum> = albumPage(get("$apiBase/v1/me/albums?limit=50"))

    /** The rest of the saved albums after [first]. */
    fun savedAlbumsRest(first: Page<SpotifyAlbum>): List<SpotifyAlbum> {
        val rest = mutableListOf<SpotifyAlbum>()
        var next = first.next
        while (!next.isNullOrEmpty()) {
            sleep(PAGE_PAUSE_MS)
            val page = albumPage(get(next))
            rest += page.items
            next = page.next
        }
        return rest
    }

    private fun albumPage(json: JSONObject): Page<SpotifyAlbum> {
        val items = json.optJSONArray("items").objects().mapNotNull { row ->
            row.optJSONObject("album")?.let(::parseAlbum)
        }
        return Page(
            items,
            json.optInt("total", items.size),
            json.optString("next").takeIf {
                it.isNotEmpty() &&
                    it != "null"
            }
        )
    }

    /**
     * The followed artists (`GET /me/following`, paged by a cursor) and their number; needs
     * `user-follow-read` (older logins answer 403).
     */
    fun followedArtists(): Pair<Int, List<SpotifyArtist>> {
        val artists = mutableListOf<SpotifyArtist>()
        var page = get("$apiBase/v1/me/following?type=artist&limit=50").optJSONObject("artists") ?: return 0 to artists
        val total = page.optInt("total")
        while (true) {
            artists += page.optJSONArray("items").objects().mapNotNull(::parseArtist)
            val next = page.optString("next").takeIf { it.isNotEmpty() && it != "null" } ?: return total to artists
            sleep(PAGE_PAUSE_MS)
            page = get(next).optJSONObject("artists") ?: return total to artists
        }
    }

    /** A song (`GET /tracks/{id}`), for the image and length of another device's play. */
    fun song(id: String): SpotifySong? = parseSong(get("$apiBase/v1/tracks/${encode(id)}"), false)

    /**
     * A song's album and artists (`GET /tracks/{id}`), for *Go to Album* and *Go to Artist* on
     * a Spotify song: one request when chosen, as on the desktop.
     */
    fun trackLinks(id: String): SpotifyTrackLinks {
        val json = get("$apiBase/v1/tracks/${encode(id)}")
        val artists = json.optJSONArray("artists").objects().mapNotNull { artist ->
            val artistId = artist.optString("id").ifEmpty { return@mapNotNull null }
            artistId to artist.optString("name")
        }
        return SpotifyTrackLinks(json.optJSONObject("album")?.let(::parseAlbum), artists)
    }

    /** An album and its songs (`GET /albums/{id}`, more pages for albums of over 50 songs). */
    fun album(id: String): Pair<SpotifyAlbum, List<SpotifyAlbumSong>> {
        val json = get("$apiBase/v1/albums/${encode(id)}")
        val album = parseAlbum(json) ?: throw SpotifyException.Status(404, "no album")
        val songs = mutableListOf<SpotifyAlbumSong>()
        var tracks = json.optJSONObject("tracks")
        while (tracks != null) {
            songs += tracks.optJSONArray("items").objects().mapNotNull { track ->
                val song =
                    parseSong(track, false)?.copy(album = album.name, imageUrl = album.imageUrl)
                        ?: return@mapNotNull null
                SpotifyAlbumSong(song, track.optInt("disc_number", 1), track.optInt("track_number"))
            }
            val next = tracks.optString("next").takeIf { it.isNotEmpty() && it != "null" } ?: break
            sleep(PAGE_PAUSE_MS)
            tracks = get(next)
        }
        return album to songs
    }

    /**
     * An artist's albums, EPs and singles from [offset], 10 at a time (Development Mode's most;
     * Spotify lists albums first). Each page is a request against the account's allowance:
     * Jewelcase's rule, one page when a page opens (CONCEPT.md §9.8).
     */
    fun artistReleases(id: String, offset: Int): Page<SpotifyAlbum> {
        if (offset > 0) sleep(PAGE_PAUSE_MS)
        val json = get("$apiBase/v1/artists/${encode(id)}/albums?include_groups=album,single&limit=10&offset=$offset")
        val items = json.optJSONArray("items").objects().mapNotNull(::parseAlbum)
        return Page(
            items,
            json.optInt("total", items.size),
            json.optString("next").takeIf {
                it.isNotEmpty() &&
                    it != "null"
            }
        )
    }

    fun artist(id: String): SpotifyArtist =
        parseArtist(get("$apiBase/v1/artists/${encode(id)}")) ?: throw SpotifyException.Status(404, "no artist")

    /** Liked Songs' first page (the newest songs): enough to tell whether anything changed. */
    fun likedFirstPage(): Page<PlaylistEntry> = page(get("$apiBase/v1/me/tracks?limit=50"), 0)

    /** The rest of Liked Songs after [first]. */
    fun likedRest(first: Page<PlaylistEntry>): List<PlaylistEntry> {
        val rest = mutableListOf<PlaylistEntry>()
        var next = first.next
        var offset = first.items.size
        while (!next.isNullOrEmpty()) {
            sleep(PAGE_PAUSE_MS)
            val page = page(get(next), offset)
            rest += page.items
            offset += page.items.size
            next = page.next
        }
        return rest
    }

    private fun page(json: JSONObject, offset: Int): Page<PlaylistEntry> {
        val items = json.optJSONArray("items").objects().mapIndexed { i, row -> parseEntry(row, offset + i) }
        return Page(
            items,
            json.optInt("total", items.size),
            json.optString("next").takeIf {
                it.isNotEmpty() &&
                    it != "null"
            }
        )
    }

    /** All pages of a paged list (`items` and `next`), gently. */
    private fun getAll(url: String): List<JSONObject> {
        val items = mutableListOf<JSONObject>()
        var page = get(url)
        while (true) {
            items += page.optJSONArray("items").objects()
            val next = page.optString("next")
            if (next.isEmpty() || next == "null") return items
            sleep(PAGE_PAUSE_MS)
            page = get(next)
        }
    }

    private fun get(url: String): JSONObject = request("GET", url, null, null)

    /** A change (POST, PUT, DELETE with a JSON body): a request kind of its own, so a long wait on changes doesn't stop reading. */
    private fun send(method: String, url: String, body: JSONObject): JSONObject =
        request(method, url, body.toString().toByteArray(), "application/json")

    private fun request(method: String, url: String, body: ByteArray?, contentType: String?): JSONObject =
        readable(requestText(method, url, body, contentType).ifEmpty { "{}" }) { JSONObject(it) }

    /**
     * Spotify's answer parsed; one that isn't JSON (a captive portal's page, a cut-off answer)
     * is an [IOException] as network trouble is, which the callers handle, not a crash.
     */
    private fun <T> readable(text: String, parse: (String) -> T): T = try {
        parse(text)
    } catch (e: JSONException) {
        throw WordedException(
            R.string.error_unreadable,
            "Spotify",
            message = "Spotify's answer couldn't be read",
            cause = e
        )
    }

    /** The answer's text (an object, or an array as `/me/library/contains` gives); empty: none. */
    private fun requestText(method: String, url: String, body: ByteArray?, contentType: String?): String {
        val kind = if (method == "GET") requestKind(url) else "${requestKind(url)} changes"
        // (The account's library: "me/library changes", playlists' changes: "playlists changes".)
        synchronized(lock) {
            if (!keptBlocksRead) {
                keptBlocksRead = true
                blocked.putAll(keptBlocks())
            }
            val until = blocked[kind]
            if (until != null && until > clock()) throw SpotifyException.RateLimited((until - clock() + 999) / 1000)
        }
        var refreshed = false
        var waited = false
        while (true) {
            val token = accessToken(force = false)
            synchronized(lock) { counts[kind] = (counts[kind] ?: 0) + 1 }
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.requestMethod = method
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    connection.doOutput = true
                    contentType?.let { connection.setRequestProperty("Content-Type", it) }
                    connection.outputStream.use { it.write(body) }
                }
                val status = connection.responseCode
                if (status == 401 && !refreshed) {
                    refreshed = true
                    accessToken(force = true)
                    continue
                }
                if (status == 429) {
                    val wait = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 5
                    if (!waited && wait <= MAX_RETRY_WAIT_S) {
                        waited = true
                        sleep(wait * 1000)
                        continue
                    }
                    if (wait > MAX_RETRY_WAIT_S) {
                        val until = clock() + wait * 1000
                        synchronized(lock) { blocked[kind] = until }
                        log("Spotify asks to wait $wait s before asking for $kind again (requests: ${countsNow()})")
                        onBlock(kind, until)
                    }
                    throw SpotifyException.RateLimited(wait)
                }
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status == 401) throw SpotifyException.LoggedOut()
                if (status !in 200..299) {
                    val detail = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }
                        .getOrNull()?.ifEmpty { null }
                    throw SpotifyException.Status(status, detail)
                }
                return text
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun countsNow() = synchronized(lock) { counts.entries.joinToString(", ") { "${it.key} ${it.value}" } }

    /** The access token, refreshed when it's (nearly) expired or [force]d. */
    private fun accessToken(force: Boolean): String = synchronized(this) {
        val current = tokens.load() ?: throw SpotifyException.LoggedOut()
        if (!force && current.expiresAt - EXPIRY_MARGIN_MS > clock()) return current.accessToken
        val id = clientId ?: throw SpotifyException.LoggedOut()
        val fresh = try {
            auth.refresh(id, current.refreshToken)
        } catch (e: SpotifyAuth.AuthException) {
            // 400 invalid_grant: revoked or expired. Anything else may pass.
            if (e.status == 400 || e.status == 401) {
                tokens.clear()
                throw SpotifyException.LoggedOut()
            }
            throw e
        }
        val stored = StoredTokens(
            accessToken = fresh.accessToken,
            refreshToken = fresh.refreshToken ?: current.refreshToken,
            expiresAt = clock() + fresh.expiresInSeconds * 1000
        )
        tokens.save(stored)
        return stored.accessToken
    }

    companion object {
        const val PAGE_PAUSE_MS = 100L

        /** Songs one add or remove takes (Spotify's limit). */
        const val MAX_ITEMS = 100
        const val MAX_RETRY_WAIT_S = 10L
        private const val TIMEOUT_MS = 20_000
        private const val EXPIRY_MARGIN_MS = 60_000L

        /**
         * What a request asks for, as far as Spotify's rate limits go (Jewelcase's
         * `request_kind`): the first part of its path ("playlists"), two for the account's
         * ("me/playlists", "me/tracks").
         */
        fun requestKind(url: String): String {
            val path = url.substringBefore('?').substringBefore('#').let { p ->
                if ("/v1/" in p) p.substringAfter("/v1/") else p
            }
            val parts = path.trimStart('/').split('/')
            return when {
                parts.size >= 2 && parts[0] == "me" -> "me/${parts[1]}"
                else -> parts.firstOrNull().orEmpty()
            }
        }

        fun parsePlaylist(json: JSONObject): PlaylistSummary? {
            val id = json.optString("id").ifEmpty { return null }
            val owner = json.optJSONObject("owner")
            // Renamed from "tracks" in 2026; both are accepted.
            val items = json.optJSONObject("items") ?: json.optJSONObject("tracks")
            return PlaylistSummary(
                id = id,
                name = json.optString("name"),
                ownerId = owner?.optString("id")?.ifEmpty { null },
                ownerName = owner?.optString("display_name")?.takeIf { it.isNotEmpty() && it != "null" }
                    ?: owner?.optString("id")?.ifEmpty { null },
                collaborative = json.optBoolean("collaborative"),
                snapshotId = json.optString("snapshot_id"),
                total = items?.takeIf { it.has("total") && !it.isNull("total") }?.optInt("total"),
                imageUrl = json.optJSONArray("images").objects().firstOrNull()?.optString("url")?.ifEmpty { null }
            )
        }

        /**
         * A playlist row or a saved song. The object moved from "track" to "item" in 2026 (and
         * "track" may be a boolean then). A song relinked for the account's country comes as
         * the replacement; the URI kept is the original's, which the playlist holds.
         */
        fun parseEntry(row: JSONObject, position: Int): PlaylistEntry {
            val obj = row.optJSONObject("item") ?: row.optJSONObject("track")
            val addedAt = row.optString("added_at").ifEmpty { null }
                ?.let { runCatching { Instant.parse(it).epochSecond }.getOrNull() }
            return PlaylistEntry(position, obj?.let { parseSong(it, row.optBoolean("is_local")) }, addedAt)
        }

        fun parseSong(obj: JSONObject, rowIsLocal: Boolean): SpotifySong? {
            if (obj.optString("type", "track") != "track") return null
            val uri = obj.optJSONObject("linked_from")?.optString("uri")?.ifEmpty { null }
                ?: obj.optString("uri").ifEmpty { return null }
            val album = obj.optJSONObject("album")
            return SpotifySong(
                uri = uri,
                title = obj.optString("name"),
                artists = obj.optJSONArray("artists").objects().mapNotNull { it.optString("name").ifEmpty { null } },
                album = album?.optString("name")?.ifEmpty { null },
                durationMs = obj.optLong("duration_ms"),
                isrc = obj.optJSONObject("external_ids")?.optString("isrc")?.ifEmpty { null }?.uppercase(),
                imageUrl = image(album?.optJSONArray("images")),
                isLocal = rowIsLocal || obj.optBoolean("is_local"),
                isPlayable = obj.optBoolean("is_playable", true)
            )
        }

        /** The image closest to [width] px wide (300: rows are about 130 px; the header uses it too). */
        private fun image(images: JSONArray?, width: Int = 300): String? = images.objects()
            .minByOrNull { kotlin.math.abs(it.optInt("width", width) - width) }
            ?.optString("url")?.ifEmpty { null }

        fun parseAlbum(json: JSONObject): SpotifyAlbum? {
            val id = json.optString("id").ifEmpty { return null }
            val artists = json.optJSONArray("artists").objects()
            return SpotifyAlbum(
                id = id,
                name = json.optString("name"),
                artists = artists.mapNotNull { it.optString("name").ifEmpty { null } },
                artistIds = artists.mapNotNull { it.optString("id").ifEmpty { null } },
                year = json.optString("release_date").take(4).toIntOrNull(),
                albumType = json.optString("album_type", "album").lowercase(),
                trackCount = json.optInt("total_tracks"),
                imageUrl = image(json.optJSONArray("images")),
                largeImageUrl = image(json.optJSONArray("images"), 640),
                upc = json.optJSONObject("external_ids")?.optString("upc")?.ifEmpty { null }
            )
        }

        fun parseArtist(json: JSONObject): SpotifyArtist? {
            val id = json.optString("id").ifEmpty { return null }
            val genres = json.optJSONArray("genres")
            return SpotifyArtist(
                id = id,
                name = json.optString("name"),
                imageUrl = image(json.optJSONArray("images"), 320),
                genres = if (genres == null) emptyList() else (0 until genres.length()).map { genres.optString(it) }
            )
        }

        private fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
    }
}
