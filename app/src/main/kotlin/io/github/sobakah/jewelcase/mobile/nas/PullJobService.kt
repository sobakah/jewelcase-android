package io.github.sobakah.jewelcase.mobile.nas

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Intent
import android.os.SystemClock
import android.text.format.Formatter
import io.github.sobakah.jewelcase.mobile.JewelcaseApplication
import io.github.sobakah.jewelcase.mobile.MainActivity
import io.github.sobakah.jewelcase.mobile.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The pull as a user-initiated data transfer job (Android 14+): started from Settings → NAS,
 * it goes on when the app is left and shows its progress in a notification. When Android
 * stops it (the Wi-Fi went), it's started again later and goes on where it stopped (the part
 * files); Stop ends it for good.
 */
class PullJobService : JobService() {
    private var work: Job? = null
    private var lastUpdate = 0L

    override fun onStartJob(params: JobParameters): Boolean {
        stopRequested = false
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.nas_pull_channel), NotificationManager.IMPORTANCE_LOW)
        )
        setNotification(params, NOTIFICATION_ID, notification(null), JOB_END_NOTIFICATION_POLICY_REMOVE)
        val container = (application as JewelcaseApplication).container
        work = container.scope.launch {
            container.nasPull.runInJob { progress ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= UPDATE_MS) {
                    lastUpdate = now
                    manager.notify(NOTIFICATION_ID, notification(progress))
                    updateTransferredNetworkBytes(params, progress.doneBytes, 0)
                }
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        (application as JewelcaseApplication).container.nasPull.stopped()
        // Stopped by Android: again later. Stopped by the user: not.
        return !stopRequested
    }

    private fun notification(progress: Puller.Progress?): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_library_music)
            .setContentTitle(getString(R.string.nas_pull_notification))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (progress == null || progress.totalBytes == 0L) {
            builder.setProgress(0, 0, true)
        } else {
            val permille = (progress.doneBytes * 1000 / progress.totalBytes).toInt()
            builder.setProgress(1000, permille, false)
            builder.setContentText(
                resources.getQuantityString(
                    R.plurals.nas_pull_progress,
                    progress.totalFiles,
                    progress.doneFiles,
                    progress.totalFiles,
                    Formatter.formatShortFileSize(this, progress.doneBytes),
                    Formatter.formatShortFileSize(this, progress.totalBytes)
                )
            )
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "nas_pull"
        private const val NOTIFICATION_ID = 4701
        private const val UPDATE_MS = 1000L

        /** Stop in Settings, not Android: the job isn't started again. */
        @Volatile
        var stopRequested = false
    }
}
