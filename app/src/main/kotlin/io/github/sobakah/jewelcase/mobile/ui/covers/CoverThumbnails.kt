package io.github.sobakah.jewelcase.mobile.ui.covers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Small copies of the covers embedded in songs (`e:` keys), kept in [folder]: reading one means
 * opening the song's file and its tags, which shows when a grid of albums fills after a start.
 * A copy is at most [SIZE] pixels a side ([shrink]: the picture's bytes and the size, the copy's
 * bytes, or `null` if it can't be read); the scan forgets the copies of songs that changed.
 */
class CoverThumbnails(private val folder: File, private val shrink: (ByteArray, Int) -> ByteArray? = ::shrinkPicture) {
    /** The copy of [key]'s cover, made from [original] when there is none yet. */
    fun thumbnail(key: String, original: () -> ByteArray?): ByteArray? {
        val file = file(key)
        try {
            if (file.isFile) return file.readBytes()
        } catch (_: IOException) {
            // Read the song instead.
        }
        val picture = original() ?: return null
        val small = shrink(picture, SIZE) ?: return picture
        try {
            folder.mkdirs()
            val part = File(folder, "${file.name}.part")
            part.writeBytes(small)
            if (!part.renameTo(file)) part.delete()
        } catch (_: IOException) {
            // Shown all the same; made again next time.
        }
        return small
    }

    /** The songs' covers changed or went: their copies go. */
    fun forget(keys: Collection<String>) = keys.forEach { file(it).delete() }

    /** How many copies there are, and their bytes. */
    fun usage(): Pair<Int, Long> {
        val files = folder.listFiles()?.filter { it.isFile }.orEmpty()
        return files.size to files.sumOf { it.length() }
    }

    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
    }

    private fun file(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(folder, hash.joinToString("") { "%02x".format(it) })
    }

    companion object {
        /** Large enough for a grid's tile and the lists; the full player reads the song. */
        const val SIZE = 600

        /** Whether a picture asked for at this size is served by the copy (a side unknown: not). */
        fun fits(width: Int?, height: Int?) = width != null && height != null && width <= SIZE && height <= SIZE
    }
}

/** A picture at most [size] pixels a side, as JPEG; a small one as it is. `null`: not a picture. */
fun shrinkPicture(picture: ByteArray, size: Int): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(picture, 0, picture.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    if (bounds.outWidth <= size && bounds.outHeight <= size) return picture
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) sample *= 2
    val decoded =
        BitmapFactory.decodeByteArray(picture, 0, picture.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
    val scale = size.toFloat() / maxOf(decoded.width, decoded.height)
    val scaled = if (scale < 1f) {
        decoded.scale(
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1)
        )
    } else {
        decoded
    }
    return ByteArrayOutputStream().use { out ->
        scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        out.toByteArray()
    }
}

private const val QUALITY = 90
