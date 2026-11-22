package io.github.sobakah.jewelcase.mobile.spotify

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * The Spotify tokens, encrypted with AES-GCM under a key that never leaves the Android
 * Keystore (DESIGN.md §5.2; AndroidX security-crypto is deprecated). The file sits in the
 * no-backup folder, so it never travels to another device, where the key wouldn't be. A file
 * that no longer decrypts (key gone) counts as logged out.
 */
class KeystoreTokenStore(context: Context) : TokenStore {
    private val file = File(context.noBackupFilesDir, "spotify-tokens.bin")

    @Volatile
    private var cached: StoredTokens? = null

    @Synchronized
    override fun load(): StoredTokens? {
        cached?.let { return it }
        if (!file.exists()) return null
        return runCatching {
            val bytes = file.readBytes()
            val ivLength = bytes[0].toInt()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 1, ivLength))
            val json = JSONObject(cipher.doFinal(bytes, 1 + ivLength, bytes.size - 1 - ivLength).decodeToString())
            StoredTokens(json.getString("access"), json.getString("refresh"), json.getLong("expiresAt"))
        }.onFailure { file.delete() }.getOrNull().also { cached = it }
    }

    @Synchronized
    override fun save(tokens: StoredTokens) {
        val json = JSONObject()
            .put("access", tokens.accessToken)
            .put("refresh", tokens.refreshToken)
            .put("expiresAt", tokens.expiresAt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val sealed = cipher.doFinal(json.toString().toByteArray())
        val temp = File(file.parentFile, file.name + ".new")
        temp.writeBytes(byteArrayOf(iv.size.toByte()) + iv + sealed)
        temp.renameTo(file)
        cached = tokens
    }

    @Synchronized
    override fun clear() {
        cached = null
        file.delete()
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
        const val ALIAS = "spotify-tokens"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
