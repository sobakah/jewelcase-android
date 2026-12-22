package io.github.sobakah.jewelcase.mobile.nas

import android.content.Context
import io.github.sobakah.jewelcase.mobile.SealedFile
import java.io.File

/** The NAS's password in a [SealedFile]. One that no longer decrypts counts as no password. */
class NasPassword(context: Context) {
    private val file =
        SealedFile(File(context.noBackupFilesDir, "nas-password.bin"), SealedFile.keystoreKey("nas-password"))

    @Volatile
    private var cached: String? = null

    /** Whether one is saved, without reading it. */
    val saved: Boolean get() = file.exists

    @Synchronized
    fun load(): String? = cached ?: file.read()?.decodeToString().also { cached = it }

    @Synchronized
    fun save(password: String?) {
        if (password.isNullOrEmpty()) file.delete() else file.write(password.toByteArray())
        cached = password?.ifEmpty { null }
    }
}
