package io.github.sobakah.jewelcase.mobile.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Artists' pictures chosen from the phone's photos: a copy in the app's own storage (the photo
 * picker's permission doesn't last), at most [MAX_PX] on its longer side. Never in the music
 * folder.
 */
class OwnArtistPictures(context: Context) {
    private val folder = File(context.filesDir, "artist-pictures")
    private val resolver = context.contentResolver

    /** The copy of [photo] for [artistKey], as a `file:` URL; earlier copies go. */
    suspend fun save(artistKey: String, photo: Uri): String = withContext(Dispatchers.IO) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, photo)) { decoder, info, _ ->
            val longer = maxOf(info.size.width, info.size.height)
            if (longer > MAX_PX) {
                decoder.setTargetSize(info.size.width * MAX_PX / longer, info.size.height * MAX_PX / longer)
            }
        }
        folder.mkdirs()
        delete(artistKey)
        // A new name each time, so the image cache never shows the old one.
        val file = File(folder, "${prefix(artistKey)}-${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        Uri.fromFile(file).toString()
    }

    /** The copies kept for [artistKey]. */
    fun delete(artistKey: String) {
        val prefix = prefix(artistKey)
        folder.listFiles()?.filter { it.name.startsWith("$prefix-") }?.forEach { it.delete() }
    }

    private fun prefix(artistKey: String) = MessageDigest.getInstance("SHA-1")
        .digest(artistKey.toByteArray())
        .joinToString("") { "%02x".format(it) }
        .take(PREFIX_LENGTH)

    private companion object {
        const val MAX_PX = 1200
        const val QUALITY = 90
        const val PREFIX_LENGTH = 16
    }
}
