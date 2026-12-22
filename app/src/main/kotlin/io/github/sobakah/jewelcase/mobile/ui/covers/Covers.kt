package io.github.sobakah.jewelcase.mobile.ui.covers

import android.content.ContentResolver
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.request.allowHardware
import coil3.size.Dimension
import coil3.toBitmap
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.library.embeddedCover
import io.github.sobakah.jewelcase.mobile.spotify.SpotifyImages
import okio.Buffer
import okio.FileSystem
import okio.buffer
import okio.source

/**
 * A cover as the library names it: "e:<audio document>" (its embedded picture, read in Rust)
 * or "f:<picture document>" (cover.jpg and friends in the album folder).
 */
data class CoverKey(val key: String)

/**
 * Loads [CoverKey]s for Coil. Only reads the library; an embedded picture asked for at a
 * thumbnail's size comes from [thumbnails].
 */
class CoverFetcher(
    private val key: CoverKey,
    private val resolver: ContentResolver,
    private val thumbnails: CoverThumbnails?,
    private val options: Options
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val (kind, uri) = key.key.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val embedded = { resolver.embeddedCover(uri, uri.substringAfterLast("%2F")) }
        val small = thumbnails?.takeIf {
            CoverThumbnails.fits(options.size.width.pxOrNull(), options.size.height.pxOrNull())
        }
        val source = when (kind) {
            "e" -> (if (small != null) small.thumbnail(key.key, embedded) else embedded())?.let { Buffer().write(it) }
            "f" -> resolver.openInputStream(uri.toUri())?.source()?.buffer()
            else -> null
        } ?: return null
        return SourceFetchResult(ImageSource(source, FileSystem.SYSTEM), null, DataSource.DISK)
    }

    class Factory(private val resolver: ContentResolver, private val thumbnails: () -> CoverThumbnails?) :
        Fetcher.Factory<CoverKey> {
        override fun create(data: CoverKey, options: Options, imageLoader: ImageLoader) =
            CoverFetcher(data, resolver, thumbnails(), options)
    }

    /** The memory cache's key: the cover key itself. */
    class CoverKeyer : Keyer<CoverKey> {
        override fun key(data: CoverKey, options: Options) = data.key
    }
}

/** The songs' covers ([keys]) changed or went: their small copies go, and what [memory] still shows of them. */
fun forgetCovers(keys: Collection<String>, thumbnails: CoverThumbnails, memory: MemoryCache?) {
    thumbnails.forget(keys)
    val gone = keys.toSet()
    memory?.keys?.filter { it.key in gone }?.forEach(memory::remove)
}

/**
 * A cover: the library's ([coverKey]), else Spotify's image ([imageUrl]; with [large], its 640 px
 * copy first, for the full player), else [placeholder]'s symbol (the album's by default) on a
 * tinted square, which also shows until the picture is there. Coil's plain [AsyncImage]: its
 * subcomposing version, used before, is slow in lazy lists (Coil's documentation), and every
 * grid tile and song row has a cover.
 */
@Composable
fun Cover(
    coverKey: String?,
    shape: Shape,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    @DrawableRes placeholder: Int = R.drawable.ic_album,
    large: Boolean = false
) {
    val larger = if (large && coverKey == null) SpotifyImages.large(imageUrl) else null
    val first: Any? = coverKey?.let(::CoverKey) ?: larger ?: imageUrl
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        // The larger copy failed: Spotify's usual one instead.
        var model by remember(first, imageUrl) { mutableStateOf(first) }
        var loaded by remember(model) { mutableStateOf(false) }
        if (!loaded) {
            Icon(
                painterResource(placeholder),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                onError = { if (larger != null && model == larger) model = imageUrl },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * A cover as a bitmap (a library cover by [coverKey], else Spotify's image at [url]), at most
 * [size] pixels: a playlist's cover chosen from its albums. `null` when it can't be loaded.
 */
suspend fun coverBitmap(context: android.content.Context, coverKey: String?, url: String?, size: Int = 640) =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val model: Any = coverKey?.let(::CoverKey) ?: url ?: return@withContext null
        val request = coil3.request.ImageRequest.Builder(context).data(model).size(size).allowHardware(false).build()
        val result = coil3.SingletonImageLoader.get(context).execute(request) as? coil3.request.SuccessResult
        result?.image?.toBitmap()
    }

private fun Dimension.pxOrNull() = (this as? Dimension.Pixels)?.px
