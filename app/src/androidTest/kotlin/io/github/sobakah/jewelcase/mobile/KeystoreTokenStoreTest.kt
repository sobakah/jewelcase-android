package io.github.sobakah.jewelcase.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.spotify.KeystoreTokenStore
import io.github.sobakah.jewelcase.mobile.spotify.StoredTokens
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The tokens, encrypted under a Keystore key: kept, unreadable on disk, cleared. Test tokens only. */
@RunWith(AndroidJUnit4::class)
class KeystoreTokenStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.noBackupFilesDir, "spotify-tokens.bin")

    @Before
    @After
    fun clean() {
        KeystoreTokenStore(context).clear()
    }

    @Test
    fun tokensSurviveANewStoreAndAreNotPlainOnDisk() {
        val tokens = StoredTokens("access-for-test", "refresh-for-test", 1234)
        KeystoreTokenStore(context).save(tokens)
        assertEquals(tokens, KeystoreTokenStore(context).load())
        assertFalse(file.readBytes().decodeToString().contains("refresh-for-test"))
    }

    @Test
    fun aDamagedFileCountsAsLoggedOut() {
        KeystoreTokenStore(context).save(StoredTokens("a", "r", 1))
        file.writeBytes(byteArrayOf(12) + ByteArray(40) { 7 })
        assertNull(KeystoreTokenStore(context).load())
        assertFalse(file.exists())
    }

    @Test
    fun clearForgetsThem() {
        val store = KeystoreTokenStore(context)
        store.save(StoredTokens("a", "r", 1))
        store.clear()
        assertNull(store.load())
        assertNull(KeystoreTokenStore(context).load())
    }
}
