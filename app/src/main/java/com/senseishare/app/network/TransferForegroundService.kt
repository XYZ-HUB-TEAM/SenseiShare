package com.senseishare.app.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.senseishare.app.MainActivity
import com.senseishare.app.R
import com.senseishare.app.data.FormatUtils
import com.senseishare.app.model.TransferDirection
import com.senseishare.app.model.TransferProgress
import com.senseishare.app.model.TransferStatus

/**
 * Keeps large LAN/hotspot transfers alive when switching apps or locking the screen,
 * with a silent live progress bar and Cancel action inside the notification shade.
 */
class TransferForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        when (intent?.action) {
            ACTION_CANCEL -> {
                onCancelAction?.invoke()
                stopForegroundCompat(removeNotification = true)
                stopSelf()
            }

            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Sensei Share"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Transferring…"
                val pct = intent.getIntExtra(EXTRA_PERCENT, -1)
                val indeterminate = pct !in 0..100
                val notif = buildProgressNotification(title, text, pct.coerceIn(0, 100), indeterminate)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                            NOTIF_PROGRESS_ID,
                            notif,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                        )
                    } else {
                        startForeground(NOTIF_PROGRESS_ID, notif)
                    }
                } catch (_: Exception) {
                    // Android 12+ may restrict FGS start from background; fall back to normal notification
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.notify(NOTIF_PROGRESS_ID, notif)
                }
            }

            ACTION_FINISH -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "Transfer complete"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: ""
                val ok = intent.getBooleanExtra(EXTRA_OK, true)
                stopForegroundCompat(removeNotification = true)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.notify(NOTIF_RESULT_ID, buildResultNotification(title, text, ok))
                stopSelf()
            }

            ACTION_STOP -> {
                stopForegroundCompat(removeNotification = true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundCompat(removeNotification: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(removeNotification)
            }
        } catch (_: Exception) {
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val mutability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getActivity(this, 10, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or mutability)
    }

    private fun cancelPendingIntent(): PendingIntent {
        val cancelIntent = Intent(this, TransferForegroundService::class.java).apply {
            action = ACTION_CANCEL
        }
        val mutability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getService(this, 11, cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT or mutability)
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        percent: Int,
        indeterminate: Boolean
    ): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sensei_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, percent, indeterminate)
            .setContentIntent(openAppPendingIntent())
            .addAction(0, "Cancel", cancelPendingIntent())
            .build()
    }

    private fun buildResultNotification(title: String, text: String, ok: Boolean): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sensei_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setSilent(!ok)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPendingIntent())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sensei_transfer_channel"
        private const val NOTIF_PROGRESS_ID = 4701
        private const val NOTIF_RESULT_ID = 4702

        private const val ACTION_UPDATE = "com.senseishare.app.action.FGS_UPDATE"
        private const val ACTION_FINISH = "com.senseishare.app.action.FGS_FINISH"
        private const val ACTION_CANCEL = "com.senseishare.app.action.FGS_CANCEL"
        private const val ACTION_STOP = "com.senseishare.app.action.FGS_STOP"

        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PERCENT = "percent"
        private const val EXTRA_OK = "ok"

        @Volatile
        var onCancelAction: (() -> Unit)? = null

        @Volatile
        private var lastUpdateMs: Long = 0L

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Active Transfers",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Live progress and controls for local file transfers"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun formatProgressText(progress: TransferProgress): String {
            val pct = (progress.fraction * 100f).toInt().coerceIn(0, 100)
            val speed = if (progress.speedBytesPerSec > 0L) FormatUtils.formatSpeed(progress.speedBytesPerSec) else null
            val eta = if (progress.etaSeconds > 0L) FormatUtils.formatEta(progress.etaSeconds) else null
            return buildList {
                add(progress.currentFileName.take(26))
                add("$pct%")
                speed?.let(this::add)
                eta?.let(this::add)
            }.joinToString(" • ")
        }

        fun startOrUpdate(context: Context, progress: TransferProgress, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastUpdateMs < 450L) return
            lastUpdateMs = now

            val title = when (progress.direction) {
                TransferDirection.SENT -> "Sending to ${progress.peerName}"
                TransferDirection.RECEIVED -> "Receiving from ${progress.peerName}"
            }
            val pct = if (progress.status == TransferStatus.CONNECTING || progress.totalBytes <= 0L) {
                -1
            } else {
                (progress.fraction * 100f).toInt().coerceIn(0, 100)
            }
            val intent = Intent(context.applicationContext, TransferForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, if (progress.status == TransferStatus.CONNECTING) progress.statusNote ?: "Connecting…" else formatProgressText(progress))
                putExtra(EXTRA_PERCENT, pct)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(intent)
                } else {
                    context.applicationContext.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun finish(context: Context, progress: TransferProgress) {
            lastUpdateMs = 0L
            val ok = progress.status == TransferStatus.COMPLETED
            val title = when (progress.status) {
                TransferStatus.COMPLETED -> if (progress.direction == TransferDirection.SENT) "Sent to ${progress.peerName}" else "Saved from ${progress.peerName}"
                TransferStatus.CANCELLED -> "Transfer cancelled"
                else -> "Transfer failed"
            }
            val text = when {
                ok && progress.verified -> "${progress.totalFiles} file${if (progress.totalFiles == 1) "" else "s"} • CRC32 verified"
                ok -> "${progress.totalFiles} file${if (progress.totalFiles == 1) "" else "s"} • ${FormatUtils.formatBytes(progress.transferredBytes)}"
                else -> progress.errorMessage ?: progress.currentFileName
            }
            val intent = Intent(context.applicationContext, TransferForegroundService::class.java).apply {
                action = ACTION_FINISH
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_OK, ok)
            }
            try {
                context.applicationContext.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun startWormholeWaiting(context: Context, code: String, peerStatus: String = "Waiting for receiver…") {
            lastUpdateMs = System.currentTimeMillis()
            val formatted = code.chunked(3).joinToString(" ")
            val intent = Intent(context.applicationContext, TransferForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, "Wormhole $formatted active")
                putExtra(EXTRA_TEXT, "$peerStatus • Tap to return")
                putExtra(EXTRA_PERCENT, -1)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(intent)
                } else {
                    context.applicationContext.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            lastUpdateMs = 0L
            try {
                val intent = Intent(context.applicationContext, TransferForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                context.applicationContext.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
