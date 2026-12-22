package io.github.sobakah.jewelcase.mobile

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A secret in a file, encrypted with AES-GCM under a key that never leaves the Android Keystore
 * (DESIGN.md §5.2; AndroidX security-crypto is deprecated). The files sit in the no-backup
 * folder, so they never travel to another device, where the key wouldn't be.
 */
class SealedFile(
    private val file: File,
    /** The key; made when there is none only if asked to, else `null`. */
    private val key: (make: Boolean) -> SecretKey?
) {
    val exists: Boolean get() = file.exists()

    /**
     * What was written; `null` when there's nothing, or nothing that can ever be read again (the
     * key is gone, the file damaged), which is then deleted. Throws [IOException] when it can't
     * be read right now (a busy Keystore, say): the file stays.
     */
    fun read(): ByteArray? {
        if (!file.exists()) return null
        try {
            val bytes = file.readBytes()
            val iv = bytes.firstOrNull()?.toInt() ?: 0
            val key = key(false)
            if (key == null || iv != IV_BYTES || bytes.size <= 1 + iv) return lost()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 1, iv))
            return cipher.doFinal(bytes, 1 + iv, bytes.size - 1 - iv)
        } catch (_: AEADBadTagException) {
            return lost()
        } catch (e: GeneralSecurityException) {
            throw notNow(e)
        } catch (e: ProviderException) {
            throw notNow(e)
        }
    }

    fun write(secret: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val iv = cipher.iv
        val sealed = cipher.doFinal(secret)
        val temp = File(file.parentFile, file.name + ".new")
        temp.writeBytes(byteArrayOf(iv.size.toByte()) + iv + sealed)
        temp.renameTo(file)
    }

    fun delete() {
        file.delete()
    }

    private fun lost(): ByteArray? {
        file.delete()
        return null
    }

    private fun notNow(e: Exception) =
        WordedException(R.string.error_secret_unread, message = "${file.name} can't be decrypted now: $e", cause = e)

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128

        /** What the Keystore makes for GCM. */
        private const val IV_BYTES = 12

        /** The Keystore's key called [alias]. */
        fun keystoreKey(alias: String): (Boolean) -> SecretKey? = { make ->
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: if (make) newKey(alias) else null
        }

        private fun newKey(alias: String): SecretKey {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        }
    }
}
