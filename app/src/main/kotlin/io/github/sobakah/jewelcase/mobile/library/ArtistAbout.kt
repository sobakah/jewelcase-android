package io.github.sobakah.jewelcase.mobile.library

import android.util.Log
import io.github.sobakah.jewelcase.mobile.httpGet
import io.github.sobakah.jewelcase.mobile.library.db.ArtistAboutEntity
import io.github.sobakah.jewelcase.mobile.matching.MusicBrainz
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.json.JSONArray
import org.json.JSONObject

/**
 * An artist's short text and links (the desktop's artist page, CONCEPT.md §4.2; the owner,
 * 2026-11-25: shown only when *About* under the name is opened). Ported from Jewelcase's
 * `metadata/src/lib.rs` at 99252fe: `parse_artist_links`, `parse_wikidata`,
 * `parse_wikidata_search`, `artist_from_release`, `parse_search` + `pick_candidate`,
 * `path_segment`, and `links_and_bio`'s order. The parsing is apart from the requests, so it's
 * tested offline (`ArtistAboutTest`).
 */
object AboutParse {
    data class Links(
        val wikidataId: String? = null,
        val spotifyId: String? = null,
        val website: String? = null,
        val wikipediaUrl: String? = null
    )

    data class Wikidata(val spotifyId: String?, val musicBrainzId: String?, val wikipediaUrl: String?)

    data class Candidate(val mbid: String, val name: String, val score: Int, val otherNames: List<String>)

    private fun JSONObject.text(key: String): String? = optString(key, "").trim().takeIf { it.isNotEmpty() }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** Jewelcase's `parse_artist_links`: MusicBrainz's URL relations of an artist. */
    fun artistLinks(artist: JSONObject): Links {
        var links = Links()
        for (relation in artist.optJSONArray("relations").objects()) {
            val url = relation.optJSONObject("url")?.text("resource") ?: continue
            if (relation.optBoolean("ended", false)) continue
            links = when (relation.optString("type")) {
                "wikidata" -> links.copy(wikidataId = url.substringAfterLast('/'))

                "official homepage" -> links.copy(website = links.website ?: url)

                "wikipedia" -> links.copy(wikipediaUrl = links.wikipediaUrl ?: url)

                else -> url.removePrefix("https://open.spotify.com/artist/").takeIf { it != url }
                    ?.substringBefore('?')?.substringBefore('/')
                    ?.let { links.copy(spotifyId = links.spotifyId ?: it) } ?: links
            }
        }
        return links
    }

    /** Jewelcase's `parse_wikidata`: the Spotify ID (P1902), the MusicBrainz ID (P434), Wikipedia in [language] else English. */
    fun wikidata(json: JSONObject, qid: String, language: String): Wikidata? {
        val entities = json.optJSONObject("entities") ?: return null
        // A merged item is given under the ID of the one it went into.
        val entity = entities.optJSONObject(qid)
            ?: entities.keys().asSequence().firstNotNullOfOrNull { entities.optJSONObject(it) } ?: return null
        fun claim(property: String): String? = entity.optJSONObject("claims")?.optJSONArray(property)
            ?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.opt("value") as? String

        fun sitelink(lang: String): String? {
            val link = entity.optJSONObject("sitelinks")?.optJSONObject("${lang}wiki") ?: return null
            return link.text("url")
                ?: link.text("title")?.let { "https://$lang.wikipedia.org/wiki/${it.replace(' ', '_')}" }
        }
        return Wikidata(claim("P1902"), claim("P434"), sitelink(language) ?: sitelink("en"))
    }

    /** Jewelcase's `parse_wikidata_search`: the single item a search found, or none (none, or several). */
    fun wikidataSearch(json: JSONObject): String? {
        val hits = json.optJSONObject("query")?.optJSONArray("search").objects()
        return hits.singleOrNull()?.text("title")?.takeIf { it.startsWith('Q') }
    }

    /** Jewelcase's `artist_from_release`: the credited artist of [name], or the only one. */
    fun artistFromRelease(release: JSONObject, name: String): String? {
        val artists = release.optJSONArray("artist-credit").objects().mapNotNull { credit ->
            val artist = credit.optJSONObject("artist") ?: return@mapNotNull null
            Triple(
                artist.text("id") ?: return@mapNotNull null,
                artist.text("name") ?: return@mapNotNull null,
                credit.text("name")
            )
        }
        val wanted = name.lowercase()
        artists.firstOrNull { (_, artistName, credited) ->
            artistName.lowercase() == wanted ||
                credited?.lowercase() == wanted
        }
            ?.let { return it.first }
        return artists.singleOrNull()?.first
    }

    /** Jewelcase's `parse_search`. */
    fun search(json: JSONObject): List<Candidate> = json.optJSONArray("artists").objects().mapNotNull { artist ->
        Candidate(
            mbid = artist.text("id") ?: return@mapNotNull null,
            name = artist.text("name") ?: return@mapNotNull null,
            score = artist.optInt("score", 0),
            otherNames = listOfNotNull(artist.text("sort-name")?.let(::unsort)) +
                artist.optJSONArray("aliases").objects().mapNotNull { it.text("name") }
        )
    }

    /** Jewelcase's `pick_candidate`: the best-ranked artist of exactly that name (or alias), if MusicBrainz is sure. */
    fun pick(name: String, candidates: List<Candidate>): String? {
        val wanted = name.lowercase()
        val first = candidates.firstOrNull { c ->
            c.name.lowercase() == wanted || c.otherNames.any { it.lowercase() == wanted }
        }
        return first?.takeIf { it.score >= CONFIDENT }?.mbid
    }

    /** "Ushio, Kensuke" as "Kensuke Ushio". */
    fun unsort(sortName: String): String {
        val parts = sortName.split(", ", limit = 2)
        return if (parts.size == 2 && ',' !in parts[1]) "${parts[1]} ${parts[0]}" else sortName
    }

    /** Jewelcase's `path_segment`: a Wikipedia title as one path segment ("AC/DC" is "AC%2FDC"). */
    fun pathSegment(title: String): String = buildString {
        val bytes = title.toByteArray(Charsets.UTF_8)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            val encodedAlready = b == '%'.code && bytes.size > i + 2 &&
                bytes[i + 1].toInt().toChar().isHex() && bytes[i + 2].toInt().toChar().isHex()
            val c = b.toChar()
            if ((b < 0x80 && c.isLetterOrDigit()) || c in "-._~" ||
                encodedAlready
            ) {
                append(c)
            } else {
                append("%%%02X".format(b))
            }
            i++
        }
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** Wikipedia's summary: the `extract` (`/api/rest_v1/page/summary`). */
    fun summary(json: JSONObject): String? = json.text("extract")

    private const val CONFIDENT = 95
}

/**
 * Who the artist is, for [ArtistAboutLookup]: a library artist (by name, the MusicBrainz IDs
 * of the tags, their releases), or a Spotify artist (by Spotify ID).
 */
data class AboutQuery(
    val key: String,
    val name: String,
    val mbid: String? = null,
    val releaseIds: List<String> = emptyList(),
    val spotifyId: String? = null
)

/**
 * Wikidata and Wikipedia, read with the app's User-Agent (Wikimedia asks for one). [wikidata]
 * and [wikipedia] change for the stand-in server (debug builds, tests). Blocking.
 */
class Wikimedia(
    private val userAgent: String,
    @Volatile var wikidata: String = "https://www.wikidata.org",
    /** A Wikipedia page's host ("de.wikipedia.org") to the address to ask. */
    @Volatile var wikipedia: (String) -> String = { "https://$it" }
) {
    /** `null`: not there, or refused (4xx but 429), which asking again won't change. */
    fun json(url: String): JSONObject? = httpGet(url, userAgent) {
        when (it.status) {
            200 -> JSONObject(it.text())
            429 -> throw IOException("$url answered ${it.status}")
            in 400..499 -> null
            else -> throw IOException("$url answered ${it.status}")
        }
    }

    fun searchByClaim(statement: String): JSONObject? = json(
        "$wikidata/w/api.php?action=query&list=search&srlimit=2&format=json&srsearch=" +
            URLEncoder.encode("haswbstatement:$statement", "UTF-8")
    )

    fun entity(qid: String): JSONObject? = json("$wikidata/wiki/Special:EntityData/$qid.json")

    /** The summary of the page at [url] (`https://<host>/wiki/<title>`). */
    fun summary(url: String): JSONObject? {
        val rest = url.removePrefix("https://").takeIf { it != url } ?: return null
        val host = rest.substringBefore("/wiki/", "").ifEmpty { return null }
        val title = rest.substringAfter("/wiki/")
        return json("${wikipedia(host)}/api/rest_v1/page/summary/${AboutParse.pathSegment(title)}")
    }
}

/** Where [ArtistAboutLookup] keeps what it found (Room in the app). */
interface AboutStore {
    suspend fun aboutNow(key: String): ArtistAboutEntity?

    suspend fun saveAbout(about: ArtistAboutEntity)
}

/**
 * Looks an artist up (Jewelcase's `links_and_bio`) when their page opens: the MusicBrainz ID
 * (the tags', else their releases' credits, else a confident search; a Spotify artist's
 * through Wikidata's P1902), MusicBrainz's links, Wikidata's (the Spotify ID, Wikipedia in
 * [language], else English) and Wikipedia's summary. Kept 30 days, a miss 7; nothing is kept
 * when MusicBrainz can't be asked (offline, busy), so it's asked again next time. As on the
 * desktop, while Wikidata or Wikipedia doesn't answer, what was known of the artist stays, and
 * they're asked again after a day.
 *
 * A lookup runs in [scope] (the app's), one per artist at a time: leaving the page doesn't
 * throw away what it finds, and opening the page again waits for the same lookup.
 */
class ArtistAboutLookup(
    private val store: AboutStore,
    private val musicBrainz: MusicBrainz,
    private val wikimedia: Wikimedia,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = { Log.i(TAG, it) }
) {
    private val running = mutableMapOf<String, Deferred<ArtistAboutEntity>>()

    /** What's kept for [query], or a new lookup when there's none, it's old, or [force]. Throws [IOException]. */
    suspend fun about(query: AboutQuery, language: String, force: Boolean = false): ArtistAboutEntity {
        val lookup = synchronized(running) {
            running[query.key] ?: scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
                try {
                    keptOrLookUp(query, language, force)
                } finally {
                    synchronized(running) { running.remove(query.key) }
                }
            }.also { running[query.key] = it }
        }
        lookup.start()
        return lookup.await()
    }

    private suspend fun keptOrLookUp(query: AboutQuery, language: String, force: Boolean): ArtistAboutEntity {
        val kept = store.aboutNow(query.key)
        val age = kept?.let { clock() - it.checkedAt }
        val fresh = kept != null && kept.language == language &&
            age!! < lifetime(kept)
        if (fresh && !force) return kept!!
        val (found, complete) = lookUp(query, language)
        val about = if (complete) found else found.withKnown(kept)
        return about.also { store.saveAbout(it) }
    }

    private fun lifetime(about: ArtistAboutEntity) =
        if (about.mbid != null || about.wikidataId != null) FOUND_MS else MISSED_MS

    /** With what was [kept] of the same artist where nothing came now, due again in [INCOMPLETE_MS]. */
    private fun ArtistAboutEntity.withKnown(kept: ArtistAboutEntity?): ArtistAboutEntity {
        val known = kept?.takeIf { it.mbid == mbid && it.language == language }
        val all = copy(
            wikidataId = wikidataId ?: known?.wikidataId,
            spotifyId = spotifyId ?: known?.spotifyId,
            wikipediaUrl = known?.wikipediaUrl?.takeIf { bio == null } ?: wikipediaUrl,
            bio = bio ?: known?.bio
        )
        return all.copy(checkedAt = clock() - lifetime(all) + INCOMPLETE_MS)
    }

    /** What's found now, and whether everyone answered. */
    private fun lookUp(query: AboutQuery, language: String): Pair<ArtistAboutEntity, Boolean> {
        var complete = true
        fun <T> tolerant(request: () -> T?): T? = try {
            request()
        } catch (e: IOException) {
            log("Wikimedia failed: ${e.message ?: e.javaClass.simpleName}")
            complete = false
            null
        } catch (e: org.json.JSONException) {
            log("Wikimedia answered no JSON: ${e.message}")
            complete = false
            null
        }
        fun wikidata(qid: String) = tolerant { wikimedia.entity(qid)?.let { AboutParse.wikidata(it, qid, language) } }
        var qid: String? = null
        var spotifyId = query.spotifyId
        var mbid = query.mbid?.takeIf { MusicBrainz.MBID.matches(it) }
        if (mbid == null && spotifyId != null) {
            qid = tolerant { wikimedia.searchByClaim("P1902=$spotifyId")?.let(AboutParse::wikidataSearch) }
        }
        var wikidata = qid?.let(::wikidata)
        mbid = mbid ?: wikidata?.musicBrainzId?.takeIf { MusicBrainz.MBID.matches(it) }
        var links = mbid?.let(::links)
        if (links == null) {
            // No ID, or one MusicBrainz refuses (mistyped, or deleted there).
            mbid = identify(query)
            links = mbid?.let(::links)
        }
        if (mbid != null) {
            // MusicBrainz often lacks the Wikidata link Wikidata has (its P434).
            qid = qid ?: links?.wikidataId
                ?: tolerant { wikimedia.searchByClaim("P434=$mbid")?.let(AboutParse::wikidataSearch) }
            if (wikidata == null) wikidata = qid?.let(::wikidata)
        }
        spotifyId = spotifyId ?: links?.spotifyId ?: wikidata?.spotifyId
        val wikipedia = wikidata?.wikipediaUrl ?: links?.wikipediaUrl
        val bio = wikipedia?.let { url -> tolerant { wikimedia.summary(url)?.let(AboutParse::summary) } }
        val about = ArtistAboutEntity(
            key = query.key,
            mbid = mbid,
            wikidataId = qid,
            spotifyId = spotifyId,
            website = links?.website,
            wikipediaUrl = wikipedia,
            bio = bio,
            language = language,
            checkedAt = clock()
        )
        return about to complete
    }

    private fun links(mbid: String) = musicBrainz.json("artist/$mbid", "inc=url-rels")?.let(AboutParse::artistLinks)

    /** The MBID through the artist's releases (exact), else a confident search. */
    private fun identify(query: AboutQuery): String? {
        for (release in query.releaseIds.filter { MusicBrainz.MBID.matches(it) }.take(RELEASES_TRIED)) {
            val json = musicBrainz.json("release/$release", "inc=artist-credits") ?: continue
            AboutParse.artistFromRelease(json, query.name)?.let { return it }
        }
        val search = musicBrainz.json(
            "artist",
            "query=" + URLEncoder.encode("\"${query.name.replace('"', ' ')}\"", "UTF-8") + "&limit=8"
        ) ?: return null
        return AboutParse.pick(query.name, AboutParse.search(search))
    }

    companion object {
        const val FOUND_MS = 30 * 24 * 3600_000L

        /** Someone didn't answer. */
        const val INCOMPLETE_MS = 24 * 3600_000L
        const val MISSED_MS = 7 * 24 * 3600_000L
        private const val RELEASES_TRIED = 3
        private const val TAG = "JcAbout"
    }
}
