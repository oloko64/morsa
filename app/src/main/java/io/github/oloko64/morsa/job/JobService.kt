package io.github.oloko64.morsa.job

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.util.Log
import io.github.oloko64.morsa.MainActivity
import io.github.oloko64.morsa.MorsaApplication
import io.github.oloko64.morsa.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal class UriAccess(val uris: List<Uri>, private val isFolder: Boolean, private val canWrite: Boolean = false) {
    fun toIntent(context: Context): Intent {
        var flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        if (isFolder) flags = flags or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        if (canWrite) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val clip = ClipData.newRawUri(null, uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        return Intent(context, JobService::class.java).addFlags(flags).apply { clipData = clip }
    }
}

/** Keeps the process alive and shows progress while a [Job] works. Only one job works at a time. */
class JobService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastStart = 0
    private var watcher: kotlinx.coroutines.Job? = null
    private val jobs get() = (application as MorsaApplication).jobs
    private val notifications get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(PROGRESS_ID, progress(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val job = jobs.firstOrNull { it.isBusy }
        if (intent?.action == ACTION_CANCEL) job?.cancel()
        lastStart = startId
        if (job == null) {
            stop()
        } else if (watcher?.isActive != true) {
            watcher = scope.launch { watch(job) }
        }
        return START_NOT_STICKY
    }

    private suspend fun watch(job: Job) {
        job.status.conflate().collect { status ->
            when (status) {
                is JobStatus.Running -> {
                    notifications.notify(PROGRESS_ID, progress(status))
                    delay(NOTIFICATION_INTERVAL_MS)
                }
                is JobStatus.Stopped -> {
                    if (!MainActivity.isVisible) announce(status)
                    stop()
                }
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        jobs.forEach(Job::cancel)
        stop()
    }

    // Stopping a service that still has a start request waiting would crash the app.
    private fun stop() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart)
    }

    override fun onDestroy() {
        scope.cancel()
    }

    private fun progress(status: JobStatus.Running?): Notification {
        val percent = status?.fraction?.let { (it * 100).roundToInt() }
        val cancel = PendingIntent.getService(
            this, 0, Intent(this, JobService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return builder(CHANNEL_PROGRESS)
            .setContentTitle(status?.title ?: getString(R.string.app_name))
            .setContentText(percent?.let { getString(R.string.percent, it) })
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.cancel), cancel).build())
            .build()
    }

    private fun announce(status: JobStatus.Stopped) {
        if (status.title == null) return
        val notification = builder(CHANNEL_RESULT).setContentTitle(status.title).setContentText(status.text)
        notifications.notify(RESULT_ID, notification.setAutoCancel(true).build())
    }

    private fun builder(channel: String): Notification.Builder {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
    }

    internal companion object {
        private const val ACTION_CANCEL = "io.github.oloko64.morsa.CANCEL_JOB"
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_RESULT = "result"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val NOTIFICATION_INTERVAL_MS = 500L

        /**
         * [access] lists what the job still has to read or write. The service keeps that access when the user closes the
         * screen that received it.
         */
        fun start(context: Context, access: List<UriAccess> = emptyList()) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannels(
                listOf(
                    NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(CHANNEL_RESULT, context.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT),
                ),
            )
            manager.cancel(RESULT_ID)
            val intents = access.filter { it.uris.isNotEmpty() }.map { it.toIntent(context) }
            (intents + Intent(context, JobService::class.java)).forEach { intent ->
                try {
                    context.startForegroundService(intent)
                } catch (_: IllegalStateException) {
                    // Android refuses when the app is no longer visible. The job still runs, without the notification.
                } catch (e: SecurityException) {
                    Log.w("Morsa", "Could not extend the access to the chosen files", e)
                }
            }
        }
    }
}
