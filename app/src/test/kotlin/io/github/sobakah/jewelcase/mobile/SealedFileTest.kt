package io.github.sobakah.jewelcase.mobile

import java.io.IOException
import java.nio.file.Files
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a stored secret is lost, and when it can only not be read right now (keys of the JVM's own). */
class SealedFileTest {
    private val folder = Files.createTempDirectory("sealed").toFile()
    private val file = folder.resolve("secret.bin")
    private var key: () -> SecretKey? = newKey().let { { it } }
    private val sealed = SealedFile(file) { key() }

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun aBusyKeystoreDoesntLoseTheSecret() {
        sealed.write("secret".toByteArray())
        val works = key
        key = { throw ProviderException("Keystore busy") }
        assertThrows(IOException::class.java) { sealed.read() }
        assertTrue(file.exists())
        key = works
        assertArrayEquals("secret".toByteArray(), sealed.read())
    }

    @Test
    fun withoutItsKeyTheSecretIsLost() {
        sealed.write("secret".toByteArray())
        key = { null }
        assertNull(sealed.read())
        assertFalse(file.exists())

        key = newKey().let { { it } }
        sealed.write("secret".toByteArray())
        key = newKey().let { { it } }
        assertNull("another key", sealed.read())
        assertFalse(file.exists())
    }
}
