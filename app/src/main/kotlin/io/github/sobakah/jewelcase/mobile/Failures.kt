package io.github.sobakah.jewelcase.mobile

import android.content.Context
import androidx.annotation.StringRes
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * A failure the app words itself: [text] with [args] is what the user reads, in the app's
 * language (an arg that is a failure is worded too); [message] is for the log, in English.
 */
open class WordedException(
    @param:StringRes val text: Int,
    vararg val args: Any,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

/** What the user reads about a failure. Others' messages (Android's, a server's) stay as they come. */
fun Throwable.words(context: Context): String = when (this) {
    is WordedException ->
        context.getString(text, *args.map { if (it is Throwable) it.words(context) else it }.toTypedArray())

    is UnknownHostException -> context.getString(R.string.error_no_connection)

    is SocketTimeoutException -> context.getString(R.string.error_timeout)

    else -> plainMessage(this)
}

/** A failure's own message, where there's no context to word it with (tests, the log). */
fun plainMessage(e: Throwable): String = e.message ?: e.javaClass.simpleName
