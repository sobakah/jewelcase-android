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
        val source = ImageDecoder.createSource(resolver, picture)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val scale = MAX_PX.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) {
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        dir.mkdirs()
        val name = "$id-$at.jpg"
        val temp = File(dir, "$name.tmp")
        temp.outputStream().use {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException("not saved")
        }
        if (!temp.renameTo(File(dir, name))) throw IOException("not saved")
        name
    }

    /** Deletes the cover files not in [inUse] (a playlist deleted here or by the sync, a cover replaced). */
    suspend fun prune(inUse: Collection<String>) = withContext(Dispatchers.IO) {
        dir.listFiles()?.filter { it.name !in inUse }?.forEach { it.delete() }
        Unit
    }

    private companion object {
        const val MAX_PX = 640
        const val QUALITY = 90
    }
}
