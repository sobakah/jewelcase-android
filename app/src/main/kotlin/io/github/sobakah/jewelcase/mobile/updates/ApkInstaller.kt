package io.github.sobakah.jewelcase.mobile.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.sobakah.jewelcase.mobile.R
import io.github.sobakah.jewelcase.mobile.WordedException
import io.github.sobakah.jewelcase.mobile.plainMessage
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Android's package installer. It asks the user (and first for the permission to install apps,
 * the first time), and refuses an APK of another package or signed with another key, so only a
 * release of the owner's can replace the app.
 */
class ApkInstaller(private val context: Context) : Installer {
    private val installer get() = context.packageManager.packageInstaller

    override suspend fun install(size: Long, write: (OutputStream) -> Unit, ready: () -> Unit) {
        val id = withContext(Dispatchers.IO) {
            // Left over from a download the app didn't live to finish.
            installer.mySessions.forEach { abandon(it.sessionId) }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            params.setSize(size)
            params.setInstallReason(PackageManager.INSTALL_REASON_USER)
            installer.createSession(params)
        }
        var installed = false
        try {
            installer.openSession(id).use { session ->
                withContext(Dispatchers.IO) {
                    session.openWrite("base.apk", 0, size).use { out ->
                        write(out)
                        session.fsync(out)
                    }
                }
                // Android shows its question only over the app itself.
                ProcessLifecycleOwner.get().lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
                ready()
                commit(session, id)
            }
            installed = true
        } catch (e: SecurityException) {
            throw refused(plainMessage(e))
        } finally {
            if (!installed) withContext(NonCancellable + Dispatchers.IO) { abandon(id) }
        }
    }

    /** Hands the APK to Android and waits for its answer, showing its question on the way. */
    private suspend fun commit(session: PackageInstaller.Session, id: Int) {
        val action = "${context.packageName}.UPDATE_ANSWER"
        val answer = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != id) return
                when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION ->
                        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                            ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

                    PackageInstaller.STATUS_SUCCESS -> answer.complete(Unit)

                    PackageInstaller.STATUS_FAILURE_ABORTED -> answer.completeExceptionally(Installer.Declined())

                    else -> {
                        val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "$status"
                        answer.completeExceptionally(refused(why))
                    }
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            // Mutable: Android adds its answer to the intent, which goes to this app only.
            val pending = PendingIntent.getBroadcast(
                context,
                id,
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
            answer.await()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private fun refused(why: String): IOException =
        WordedException(R.string.update_error_refused, why, message = "Android didn't install the update: $why")

    private fun abandon(id: Int) {
        // Gone already, or finished meanwhile.
        runCatching { installer.abandonSession(id) }
    }
}
