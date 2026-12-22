package io.github.sobakah.jewelcase.mobile.library

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Local playlists' own covers (Jewelcase's *Change Cover…*): a picture the user picked, scaled to
 * at most [MAX_PX] and kept as a JPEG in the app's [dir], never in the music folder. Not synced
 * (the sync files carry no covers).
 */
class PlaylistCovers(private val dir: File, private val resolver: ContentResolver) {
    /** A cover file's address for the image loader. */
    fun uri(name: String?): String? = name?.let { Uri.fromFile(File(dir, it)).toString() }

    /** Makes a cover from [picture] for playlist [id]; its file name. Throws [IOException]. */
    suspend fun make(id: Long, picture: Uri, at: Long): String = withContext(Dispatchers.IO) {
        save(id, resolver.decodeScaled(picture, MAX_PX), at)
    }

    /** Makes a cover from [bitmap] (an album's cover, *Change Cover…*) for playlist [id]; its file name. */
    suspend fun make(id: Long, bitmap: Bitmap, at: Long): String = withContext(Dispatchers.IO) {
        save(id, fitted(bitmap), at)
    }

    private fun save(id: Long, bitmap: Bitmap, at: Long): String {
        dir.mkdirs()
        val name = "$id-$at.jpg"
        val temp = File(dir, "$name.tmp")
        temp.outputStream().use {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException("not saved")
        }
        if (!temp.renameTo(File(dir, name))) throw IOException("not saved")
        return name
    }

    /** [bitmap] at most [MAX_PX] on its longer side. */
    private fun fitted(bitmap: Bitmap): Bitmap {
        val scale = MAX_PX.toFloat() / maxOf(bitmap.width, bitmap.height)
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(bitmap, scaled(bitmap.width, scale), scaled(bitmap.height, scale), true)
    }

    /** [bitmap] (an album's cover) as Spotify takes a cover. */
    suspend fun forSpotify(bitmap: Bitmap): ByteArray = withContext(Dispatchers.IO) { spotifyJpeg(fitted(bitmap)) }

    /** [picture] (the photo picker's) as Spotify takes a cover: a JPEG of at most 640 px and [MAX_SPOTIFY_BYTES]. */
    suspend fun forSpotify(picture: Uri): ByteArray =
        withContext(Dispatchers.IO) { spotifyJpeg(resolver.decodeScaled(picture, MAX_PX)) }

    /** This app's cover [name] as Spotify takes it. */
    suspend fun forSpotify(name: String): ByteArray = withContext(Dispatchers.IO) {
        spotifyJpeg(
            android.graphics.BitmapFactory.decodeFile(File(dir, name).path) ?: throw IOException("no cover $name")
        )
    }

    /** Quality lowered from 90 until it fits (Jewelcase's way). */
    private fun spotifyJpeg(bitmap: Bitmap): ByteArray {
        var quality = QUALITY
        while (true) {
            val bytes = java.io.ByteArrayOutputStream().also {
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)
            }
                .toByteArray()
            if (bytes.size <= MAX_SPOTIFY_BYTES || quality <= MIN_QUALITY) return bytes
            quality -= QUALITY_STEP
        }
    }

    /**
     * Deletes the cover files not in [inUse] (a playlist deleted here or by the sync, a cover
     * replaced), but those of the last [FRESH_MS]: a cover being made isn't in use yet.
     */
    suspend fun prune(inUse: Collection<String>, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        dir.listFiles()?.filter { it.name !in inUse && now - it.lastModified() > FRESH_MS }?.forEach { it.delete() }
        Unit
    }

    companion object {
        /** How long a new cover file is kept without a playlist (it's being made). */
        const val FRESH_MS = 10 * 60_000L
        private const val MAX_PX = 640
        private const val QUALITY = 90
        private const val MIN_QUALITY = 40
        private const val QUALITY_STEP = 10
        private const val MAX_SPOTIFY_BYTES = 190_000
    }
}

/**
 * [picture] (the photo picker's), at most [maxPx] on its longer side, for keeping a copy. Throws
 * [IOException].
 */
internal fun ContentResolver.decodeScaled(picture: Uri, maxPx: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(this, picture)) { decoder, info, _ ->
        val scale = maxPx.toFloat() / maxOf(info.size.width, info.size.height)
        if (scale < 1f) decoder.setTargetSize(scaled(info.size.width, scale), scaled(info.size.height, scale))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }

/** A side scaled, at least a pixel (a picture 3000 × 2 is 640 × 1, not 640 × 0). */
private fun scaled(side: Int, scale: Float) = (side * scale).toInt().coerceAtLeast(1)
