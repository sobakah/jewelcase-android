package io.github.sobakah.jewelcase.mobile.nas

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The NAS's password, encrypted like the Spotify tokens (KeystoreTokenStore): AES-GCM under a
 * key that never leaves the Android Keystore, in the no-backup folder. A file that no longer
 * decrypts counts as no password.
 */
class NasPassword(context: Context) {
    private val file = File(context.noBackupFilesDir, "nas-password.bin")

    @Volatile
    private var cached: String? = null

    @Synchronized
    fun load(): String? {
        cached?.let { return it }
        if (!file.exists()) return null
        return runCatching {
            val bytes = file.readBytes()
            val ivLength = bytes[0].toInt()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 1, ivLength))
            cipher.doFinal(bytes, 1 + ivLength, bytes.size - 1 - ivLength).decodeToString()
        }.onFailure { file.delete() }.getOrNull().also { cached = it }
    }

    @Synchronized
    fun save(password: String?) {
        if (password.isNullOrEmpty()) {
            cached = null
            file.delete()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val sealed = cipher.doFinal(password.toByteArray())
        val temp = File(file.parentFile, file.name + ".new")
        temp.writeBytes(byteArrayOf(iv.size.toByte()) + iv + sealed)
        temp.renameTo(file)
        cached = password
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "nas-password"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
