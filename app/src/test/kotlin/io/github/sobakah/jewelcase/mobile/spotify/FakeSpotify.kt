package io.github.sobakah.jewelcase.mobile.spotify

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * A stand-in for Spotify's accounts and Web API servers (no network), which refuses what the real
 * one does ([refusal]): playlists, their items
 * and Liked Songs, paged by [pageSize]; a token endpoint that refreshes "RT"; 401 for any
 * other access token than [validToken]; 403 for [hidden] playlists; and answers queued in
 * [interrupts] (429 with a Retry-After, say) for the next requests.
 */
class FakeSpotify(
    /** Answers requests side by side (a request held by [hold] doesn't stop the others). */
    parallel: Boolean = false
) : AutoCloseable {
    val playlists = mutableListOf<JSONObject>()
    val items = mutableMapOf<String, List<JSONObject>>()
    val liked = mutableListOf<JSONObject>()
    val hidden = mutableSetOf<String>()
    var pageSize = 2
    var validToken = "AT"

    /** Saved albums (`/me/albums`, newest first), followed artists (`/me/following`, by cursor). */
    val savedAlbums = mutableListOf<JSONObject>()
    val followed = mutableListOf<JSONObject>()

    /** `GET /search?type=artist`: the artists found. */
    val foundArtists = mutableListOf<JSONObject>()

    /** `GET /albums/{id}`: the album and its songs; `/artists/{id}/albums`: the releases. */
    val albums = mutableMapOf<String, Pair<JSONObject, List<JSONObject>>>()
    val releases = mutableMapOf<String, List<JSONObject>>()

    /** `GET /tracks/{id}`: a song with its album and artists. */
    val tracks = mutableMapOf<String, JSONObject>()

    /** `GET /me/player`: the device Spotify plays on; `null` answers 204 (nothing plays). */
    var device: JSONObject? = null

    /** `GET /search?type=track`: the songs found, whatever the query. */
    val found = mutableListOf<JSONObject>()

    /** `GET /search?type=…,album`: the albums found. */
    val foundAlbums = mutableListOf<JSONObject>()

    /** The last search's parameters as sent. */
    @Volatile
    var lastSearch: Map<String, String> = emptyMap()

    /** Status and Retry-After for the next requests, first come first served. */
    val interrupts = ArrayDeque<Pair<Int, Long?>>()

    /** Status and Retry-After for every request to a path. */
    val interruptsFor = mutableMapOf<String, Pair<Int, Long?>>()

    /** "GET /v1/me/playlists?offset=0", … */
    val requests = mutableListOf<String>()

    /** Changes asked for: "POST /v1/playlists/p/items" and the body. */
    val changes = mutableListOf<Pair<String, JSONObject>>()

    /** Songs liked together land in the other order (Spotify promises none). */
    @Volatile
    var likesReversed = false

    /** Covers uploaded: playlist to the base64 JPEG. */
    val covers = mutableMapOf<String, String>()

    /**
     * Called on the server's thread midway through an answer, to hold it there: "GET
     * /v1/me/library/contains" once the answer is known (as Spotify had it), "PUT
     * /v1/me/library" (or DELETE) before the change is made, "GET /v1/albums/<id>", "GET
     * /v1/playlists/<id>/items" once a page is known.
     */
    @Volatile
    var hold: (String) -> Unit = {}

    /** Answers given to `GET /me/library/contains` instead of the real one (a broken answer, say). */
    var containsBody: String? = null

    /** URIs whose saving or following Spotify refuses (403), as for a login without the permission. */
    val refusingLibrary = mutableSetOf<String>()

    /** Playlists whose changes Spotify refuses (403), as for others' playlists. */
    val refusing = mutableSetOf<String>()

    /** "DELETE /v1/playlists/p/items": refused (403) this once, as for a position that's gone. */
    val refusingOnce = mutableSetOf<String>()
    private var snapshots = 0

    /** The URIs of a playlist's songs, in order. */
    fun uris(id: String) = items[id].orEmpty().map { it.getJSONObject("item").getString("uri") }

    /** A change made elsewhere (the desktop): the playlist gets [uris] and a new snapshot. */
    fun changeElsewhere(id: String, uris: List<String>) {
        items[id] = uris.map(::songOf)
        newSnapshot(id)
    }

    private fun songOf(uri: String) = tracks[uri.substringAfterLast(':')]?.let { JSONObject().put("item", it) }
        ?: song(uri.substringAfterLast(':'))

    private fun newSnapshot(id: String): String {
        val snapshot = "$id-s${++snapshots}"
        playlists.firstOrNull { it.getString("id") == id }?.put("snapshot_id", snapshot)
        return snapshot
    }

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val base: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.createContext("/") { exchange -> exchange.use { handle(it) } }
        if (parallel) server.executor = Executors.newCachedThreadPool()
        server.start()
    }

    /** A client of this stand-in, logged in unless [tokens] say otherwise. */
    fun api(
        tokens: TokenStore = MemoryTokens(),
        clock: () -> Long = System::currentTimeMillis,
        sleep: (Long) -> Unit = {},
        onBlock: (String, Long) -> Unit = { _, _ -> }
    ) = SpotifyApi(
        tokens,
        SpotifyAuth(accountsBase = base, apiBase = base),
        apiBase = base,
        clock = clock,
        sleep = sleep,
        onBlock = onBlock
    ).apply { clientId = "client" }

    override fun close() = server.stop(0)

    /** Requests to the Web API, not counting the token endpoint. */
    fun apiRequests() = synchronized(requests) { requests.filter { "/v1/" in it } }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val query = exchange.requestURI.rawQuery.orEmpty().split('&').filter { it.contains('=') }.associate {
            val (k, v) = it.split('=', limit = 2)
            k to URLDecoder.decode(v, "UTF-8")
        }
        synchronized(requests) {
            requests += "${exchange.requestMethod} $path" + (query["offset"]?.let { "?offset=$it" } ?: "")
        }
        if (path == "/api/token") {
            val form = exchange.requestBody.readBytes().decodeToString().split('&').associate {
                val (k, v) = it.split('=', limit = 2)
                k to URLDecoder.decode(v, "UTF-8")
            }
            if (form["grant_type"] == "refresh_token" && form["refresh_token"] == "RT") {
                validToken = "AT2"
                send(exchange, 200, """{"access_token":"AT2","token_type":"Bearer","expires_in":3600}""")
            } else {
                send(exchange, 400, """{"error":"invalid_grant","error_description":"Refresh token revoked"}""")
            }
            return
        }
        (interruptsFor[path] ?: interrupts.removeFirstOrNull())?.let { (status, retryAfter) ->
            retryAfter?.let { exchange.responseHeaders.add("Retry-After", it.toString()) }
            send(exchange, status, """{"error":{"status":$status,"message":"interrupted"}}""")
            return
        }
        if (exchange.requestHeaders.getFirst("Authorization") != "Bearer $validToken") {
            send(exchange, 401, """{"error":{"status":401,"message":"The access token expired"}}""")
            return
        }
        refusal(path, query)?.let {
            send(exchange, 400, """{"error":{"status":400,"message":"$it"}}""")
            return
        }
        val offset = query["offset"]?.toInt() ?: 0
        if (path == "/v1/search") lastSearch = query
        when {
            path == "/v1/me" -> send(exchange, 200, """{"id":"me","display_name":"Me"}""")

            path == "/v1/me/player" -> device?.let {
                send(exchange, 200, JSONObject().put("device", it).put("is_playing", true).toString())
            } ?: run {
                exchange.sendResponseHeaders(204, -1)
            }

            path == "/v1/search" && query["type"] == "artist" -> {
                val artists = JSONObject().put("items", JSONArray(foundArtists))
                send(exchange, 200, JSONObject().put("artists", artists).toString())
            }

            path == "/v1/search" -> {
                val types = query["type"].orEmpty().split(',')

                // Ten a page from the offset, with `next` while there are more (as Spotify does).
                fun page(all: List<JSONObject>) = JSONObject()
                    .put("items", JSONArray(all.drop(offset).take(10)))
                    .put(
                        "next",
                        if (all.size >
                            offset + 10
                        ) {
                            "$base/v1/search?offset=${offset + 10}"
                        } else {
                            JSONObject.NULL
                        }
                    )
                val answer = JSONObject()
                if ("track" in types) answer.put("tracks", page(found.map { it.getJSONObject("item") }))
                if ("album" in types) answer.put("albums", page(foundAlbums))
                if ("artist" in types) answer.put("artists", page(foundArtists))
                send(exchange, 200, answer.toString())
            }

            path == "/v1/me/playlists" && exchange.requestMethod == "POST" -> {
                val name = JSONObject(exchange.requestBody.readBytes().decodeToString()).getString("name")
                val id = "made${playlists.size + 1}"
                synchronized(requests) { changes += "POST $path" to JSONObject().put("name", name) }
                playlists += playlist(id, "$id-s0").put("name", name)
                items[id] = emptyList()
                send(exchange, 200, JSONObject().put("id", id).put("snapshot_id", "$id-s0").toString())
            }

            path == "/v1/me/playlists" -> send(exchange, 200, page(path, playlists, offset))

            path == "/v1/me/tracks" -> send(exchange, 200, page(path, liked, offset))

            path == "/v1/me/albums" -> send(
                exchange,
                200,
                page(
                    path,
                    savedAlbums.map {
                        JSONObject().put("album", it)
                    },
                    offset
                )
            )

            path == "/v1/me/following" -> {
                // A cursor: the index of the next artist.
                val after = query["after"]?.toInt() ?: 0
                val slice = followed.drop(after).take(pageSize)
                val next = if (after + pageSize <
                    followed.size
                ) {
                    "$base$path?type=artist&after=${after + pageSize}"
                } else {
                    null
                }
                val artists = JSONObject().put("items", JSONArray(slice)).put("total", followed.size)
                    .put("next", next ?: JSONObject.NULL)
                send(exchange, 200, JSONObject().put("artists", artists).toString())
            }

            path.startsWith("/v1/tracks/") -> {
                val track = tracks[path.removePrefix("/v1/tracks/")] ?: return send(exchange, 404, "{}")
                send(exchange, 200, track.toString())
            }

            path.startsWith("/v1/albums/") && path.count { it == '/' } == 3 -> {
                hold("GET $path")
                val id = path.removePrefix("/v1/albums/")
                val (album, tracks) = albums[id] ?: return send(exchange, 404, "{}")
                send(
                    exchange,
                    200,
                    JSONObject(
                        album.toString()
                    ).put("tracks", JSONObject(page("/v1/albums/$id/tracks", tracks, 0))).toString()
                )
            }

            path.startsWith("/v1/albums/") && path.endsWith("/tracks") -> {
                val id = path.removePrefix("/v1/albums/").removeSuffix("/tracks")
                send(exchange, 200, page(path, albums.getValue(id).second, offset))
            }

            path.startsWith("/v1/artists/") && path.endsWith("/albums") -> {
                val id = path.removePrefix("/v1/artists/").removeSuffix("/albums")
                send(exchange, 200, page(path, releases[id].orEmpty(), offset))
            }

            path.startsWith("/v1/artists/") -> {
                val id = path.removePrefix("/v1/artists/")
                followed.firstOrNull { it.getString("id") == id }?.let { send(exchange, 200, it.toString()) }
                    ?: send(exchange, 200, artist(id, "Artist $id").toString())
            }

            exchange.requestMethod == "PUT" && path.startsWith("/v1/playlists/") && path.endsWith("/images") -> {
                val id = path.removePrefix("/v1/playlists/").removeSuffix("/images")
                if (id in refusing) return send(exchange, 403, """{"error":{"status":403,"message":"Forbidden"}}""")
                covers[id] = exchange.requestBody.readBytes().decodeToString()
                exchange.sendResponseHeaders(202, -1)
            }

            path == "/v1/me/library/contains" -> {
                val uri = query.getValue("uris")
                val id = uri.substringAfterLast(':')
                val on = when {
                    uri.startsWith("spotify:album:") -> savedAlbums.any { it.getString("id") == id }
                    uri.startsWith("spotify:artist:") -> followed.any { it.getString("id") == id }
                    else -> false
                }
                hold("GET $path")
                send(exchange, 200, containsBody ?: JSONArray().put(on).toString())
            }

            path == "/v1/me/library" && (exchange.requestMethod == "PUT" || exchange.requestMethod == "DELETE") -> {
                val uris = query.getValue("uris").split(',')
                val uri = uris.first()
                val id = uri.substringAfterLast(':')
                if (uris.any { it in refusingLibrary }) {
                    return send(exchange, 403, """{"error":{"status":403,"message":"Insufficient client scope"}}""")
                }
                if (uris.size > 40) return send(exchange, 400, """{"error":{"status":400,"message":"Too many"}}""")
                hold("${exchange.requestMethod} $path")
                val on = exchange.requestMethod == "PUT"
                when {
                    uri.startsWith("spotify:track:") -> {
                        val here = liked.map { it.getJSONObject("item").getString("uri") }
                        if (on) {
                            val new = uris.filter { it !in here }.map(::songOf)
                            liked.addAll(0, if (likesReversed) new.reversed() else new)
                        } else {
                            liked.removeAll { it.getJSONObject("item").getString("uri") in uris }
                        }
                    }

                    uri.startsWith("spotify:playlist:") && !on -> {
                        playlists.removeAll { it.getString("id") == id }
                        items.remove(id)
                    }

                    uri.startsWith("spotify:album:") -> {
                        savedAlbums.removeAll { it.getString("id") == id }
                        if (on) savedAlbums.add(0, albums[id]?.first ?: album(id))
                    }

                    uri.startsWith("spotify:artist:") -> {
                        followed.removeAll { it.getString("id") == id }
                        if (on) followed.add(0, artist(id, "Artist $id"))
                    }
                }
                exchange.sendResponseHeaders(200, -1)
            }

            exchange.requestMethod != "GET" && path.startsWith("/v1/playlists/") -> {
                val body = JSONObject(exchange.requestBody.readBytes().decodeToString().ifEmpty { "{}" })
                synchronized(requests) { changes += "${exchange.requestMethod} $path" to body }
                val id = path.removePrefix("/v1/playlists/").substringBefore('/')
                if (tooMany(body)) return send(exchange, 400, """{"error":{"status":400,"message":"Too many"}}""")
                if (id in refusing || refusingOnce.remove("${exchange.requestMethod} $path")) {
                    return send(exchange, 403, """{"error":{"status":403,"message":"Forbidden"}}""")
                }
                val list = items[id]?.toMutableList() ?: mutableListOf()
                when {
                    !path.endsWith("/items") -> playlists.first {
                        it.getString("id") == id
                    }.put("name", body.getString("name"))

                    exchange.requestMethod == "POST" -> {
                        val add = body.getJSONArray("uris").let { a ->
                            (0 until a.length()).map { songOf(a.getString(it)) }
                        }
                        val at = if (body.has("position")) body.getInt("position").coerceIn(0, list.size) else list.size
                        list.addAll(at, add)
                    }

                    exchange.requestMethod == "DELETE" -> {
                        val gone = body.getJSONArray("items").let { a ->
                            (0 until a.length()).map { a.getJSONObject(it).getString("uri") }
                        }
                        list.removeAll { it.getJSONObject("item").getString("uri") in gone }
                    }

                    body.has("range_start") -> {
                        val start = body.getInt("range_start")
                        val length = body.optInt("range_length", 1)
                        val before = body.getInt("insert_before")
                        val moved = list.subList(start, start + length).toList()
                        repeat(length) { list.removeAt(start) }
                        list.addAll(if (before > start) before - length else before, moved)
                    }

                    else -> {
                        val all = body.getJSONArray("uris").let { a ->
                            (0 until a.length()).map { songOf(a.getString(it)) }
                        }
                        list.clear()
                        list.addAll(all)
                    }
                }
                items[id] = list
                send(exchange, 200, JSONObject().put("snapshot_id", newSnapshot(id)).toString())
            }

            path.startsWith("/v1/playlists/") && !path.endsWith("/items") -> {
                val id = path.removePrefix("/v1/playlists/")
                val playlist = playlists.firstOrNull { it.getString("id") == id } ?: return send(exchange, 404, "{}")
                send(exchange, 200, JSONObject().put("snapshot_id", playlist.getString("snapshot_id")).toString())
            }

            path.startsWith("/v1/playlists/") && path.endsWith("/items") -> {
                val id = path.removePrefix("/v1/playlists/").removeSuffix("/items")
                when {
                    id in hidden -> send(exchange, 403, """{"error":{"status":403,"message":"Forbidden"}}""")

                    id !in items -> send(exchange, 404, """{"error":{"status":404,"message":"Not found"}}""")

                    else -> {
                        val page = page(path, items.getValue(id), offset)
                        hold("GET $path")
                        send(exchange, 200, page)
                    }
                }
            }

            else -> send(exchange, 404, """{"error":{"status":404,"message":"No such endpoint"}}""")
        }
    }

    /** What Spotify answers 400 to: pages that are too large (searches and releases: 10, DESIGN.md §5.1). */
    private fun refusal(path: String, query: Map<String, String>): String? {
        val most = if (path == "/v1/search" || Regex("/v1/artists/[^/]+/albums").matches(path)) 10 else 50
        return "Invalid limit".takeIf { (query["limit"]?.toInt() ?: 1) !in 1..most }
    }

    /** At most 100 songs in one change to a playlist. */
    private fun tooMany(body: JSONObject) = listOf("uris", "items").any { (body.optJSONArray(it)?.length() ?: 0) > 100 }

    private fun page(path: String, all: List<JSONObject>, offset: Int): String {
        val slice = all.drop(offset).take(pageSize)
        val next = if (offset + pageSize < all.size) "$base$path?offset=${offset + pageSize}&limit=$pageSize" else null
        return JSONObject()
            .put("items", JSONArray(slice))
            .put("total", all.size)
            .put("next", next ?: JSONObject.NULL)
            .toString()
    }

    private fun send(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    companion object {
        fun playlist(id: String, snapshot: String, owner: String = "me", total: Int? = null) = JSONObject()
            .put("id", id)
            .put("name", "Playlist $id")
            .put("owner", JSONObject().put("id", owner).put("display_name", owner.uppercase()))
            .put("collaborative", false)
            .put("snapshot_id", snapshot)
            .put("items", JSONObject().apply { total?.let { put("total", it) } })
            .put("images", JSONArray().put(JSONObject().put("url", "https://i.scdn.co/$id").put("width", 640)))

        fun album(
            id: String,
            name: String = "Album $id",
            artist: String = "Artist",
            year: Int = 2024,
            tracks: Int = 10,
            upc: String? = null
        ) = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("album_type", "album")
            .put("release_date", "$year-01-02")
            .put("total_tracks", tracks)
            .put("artists", JSONArray().put(JSONObject().put("id", "a-$artist").put("name", artist)))
            .put("images", JSONArray().put(JSONObject().put("url", "https://i.scdn.co/$id").put("width", 640)))
            .put("external_ids", JSONObject().apply { upc?.let { put("upc", it) } })

        fun artist(id: String, name: String) = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("genres", JSONArray().put("k-pop"))
            .put("images", JSONArray().put(JSONObject().put("url", "https://i.scdn.co/$id").put("width", 320)))

        /** An album's song (simplified: no ISRC, no album). */
        fun albumTrack(id: String, title: String, number: Int, disc: Int = 1) = JSONObject()
            .put("type", "track")
            .put("uri", "spotify:track:$id")
            .put("name", title)
            .put("duration_ms", 200_000)
            .put("disc_number", disc)
            .put("track_number", number)
            .put("artists", JSONArray().put(JSONObject().put("name", "Artist")))

        /** A playlist row in 2026's shape ("item"), or the old one ("track") when [oldShape]. */
        fun song(
            id: String,
            title: String = "Song $id",
            artist: String = "Artist",
            durationMs: Long = 200_000,
            isrc: String? = null,
            addedAt: String = "2026-01-02T03:04:05Z",
            oldShape: Boolean = false
        ): JSONObject {
            val track = JSONObject()
                .put("type", "track")
                .put("uri", "spotify:track:$id")
                .put("name", title)
                .put("duration_ms", durationMs)
                .put("artists", JSONArray().put(JSONObject().put("name", artist)))
                .put(
                    "album",
                    JSONObject().put("name", "Album").put(
                        "images",
                        JSONArray()
                            .put(JSONObject().put("url", "https://i.scdn.co/640").put("width", 640))
                            .put(JSONObject().put("url", "https://i.scdn.co/300").put("width", 300))
                            .put(JSONObject().put("url", "https://i.scdn.co/64").put("width", 64))
                    )
                )
                .put("external_ids", JSONObject().apply { isrc?.let { put("isrc", it) } })
            return JSONObject().put("added_at", addedAt).put(if (oldShape) "track" else "item", track)
        }
    }
}
