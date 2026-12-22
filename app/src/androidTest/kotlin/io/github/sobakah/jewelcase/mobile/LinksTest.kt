package io.github.sobakah.jewelcase.mobile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Links on a phone without an app for them: said, never a crash. */
@RunWith(AndroidJUnit4::class)
class LinksTest {
    /** A phone where only addresses with one of [schemes] have an app; notes what was opened. */
    private class Phone(context: Context, private vararg val schemes: String) : ContextWrapper(context) {
        val opened = mutableListOf<String>()

        override fun startActivity(intent: Intent, options: Bundle?) = startActivity(intent)

        override fun startActivity(intent: Intent) {
            if (intent.data?.scheme !in schemes) throw ActivityNotFoundException()
            opened += intent.dataString.orEmpty()
        }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** On the main thread: a toast needs one. */
    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    @Test
    fun withoutABrowserAPageIsntOpened() {
        assertFalse(onMain { Phone(instrumentation.targetContext).openPage("https://example.invalid") })
    }

    @Test
    fun withoutTheAppItsWebPageOpens() {
        val phone = Phone(instrumentation.targetContext, "https")
        assertTrue(onMain { phone.openInApp("market://details?id=x", orPage = "https://example.invalid/x") })
        assertEquals(listOf("https://example.invalid/x"), phone.opened)
        assertFalse(onMain { Phone(instrumentation.targetContext).openInApp("market://x", orPage = null) })
    }
}
