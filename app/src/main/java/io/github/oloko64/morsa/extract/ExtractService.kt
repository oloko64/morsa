package io.github.oloko64.morsa.extract

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.oloko64.morsa.MainActivity
import io.github.oloko64.morsa.MorsaApplication
import io.github.oloko64.morsa.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Keeps the process alive and shows progress while [ExtractController] works. */
class ExtractService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private val controller get() = (application as MorsaApplication).extractor
    private val notifications get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(PROGRESS_ID, progress(null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == ACTION_CANCEL) controller.cancel()
        if (watcher?.isActive != true) watcher = scope.launch { watch() }
        return START_NOT_STICKY
    }

    private suspend fun watch() {
        controller.state.collect { state ->
            if (state is ExtractState.Running) {
                notifications.notify(PROGRESS_ID, progress(state))
                delay(NOTIFICATION_INTERVAL_MS)
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (!MainActivity.isVisible) announce(state)
                stopSelf()
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        controller.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
    }

    private fun progress(state: ExtractState.Running?): Notification {
        val percent = state?.fraction?.let { (it * 100).roundToInt() }
        val cancel = PendingIntent.getService(
            this, 0, Intent(this, ExtractService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return builder(CHANNEL_PROGRESS)
            .setContentTitle(getString(R.string.extracting_title, state?.name.orEmpty()))
            .setContentText(percent?.let { getString(R.string.percent, it) })
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.cancel), cancel).build())
            .build()
    }

    private fun announce(state: ExtractState) {
        val title = when (state) {
            is ExtractState.Finished ->
                getString(
                    when {
                        state.location == null -> R.string.finished_nothing
                        state.isDamaged || state.skipped.isNotEmpty() -> R.string.finished_partly
                        else -> R.string.finished_title
                    },
                )
            is ExtractState.Failed -> getString(R.string.failed_title)
            is ExtractState.PasswordNeeded -> getString(R.string.password_title)
            else -> return
        }
        val text = when (state) {
            is ExtractState.Finished -> state.location ?: state.name
            is ExtractState.Failed -> state.name
            is ExtractState.PasswordNeeded -> state.name
        }
        notifications.notify(
            RESULT_ID, builder(CHANNEL_RESULT).setContentTitle(title).setContentText(text).setAutoCancel(true).build(),
        )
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
        private const val ACTION_CANCEL = "io.github.oloko64.morsa.CANCEL_EXTRACT"
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_RESULT = "result"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val NOTIFICATION_INTERVAL_MS = 500L

        fun start(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannels(
                listOf(
                    NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(CHANNEL_RESULT, context.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT),
                ),
            )
            manager.cancel(RESULT_ID)
            try {
                context.startForegroundService(Intent(context, ExtractService::class.java))
            } catch (_: IllegalStateException) {
                // Android refuses when the app is no longer visible. The job still runs, without the notification.
            }
        }
    }
}
