package io.github.sobakah.jewelcase.mobile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/** Opens a web page in a tab of the browser over the app; says so, and gives false, when there's no browser. */
fun Context.openPage(url: String): Boolean =
    orSayNoApp { CustomTabsIntent.Builder().build().launchUrl(this, url.toUri()) }

/** Opens [uri] in whatever app takes it, the web page [orPage] when none does; as [openPage] without either. */
fun Context.openInApp(uri: String, orPage: String?): Boolean {
    val view = { target: String ->
        startActivity(Intent(Intent.ACTION_VIEW, target.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    return orSayNoApp {
        try {
            view(uri)
        } catch (e: ActivityNotFoundException) {
            view(orPage ?: throw e)
        }
    }
}

private fun Context.orSayNoApp(open: () -> Unit): Boolean = try {
    open()
    true
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, R.string.error_no_app, Toast.LENGTH_LONG).show()
    false
}
