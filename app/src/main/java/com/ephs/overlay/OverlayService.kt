package com.ephs.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat

class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.ephs.overlay.action.STOP"
        private const val CHANNEL_ID = "ephs_overlay_channel"
        private const val NOTIFICATION_ID = 4101
    }

    private var controller: OverlayController? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val persisted = OverlayStateStore.loadPersisted(this)
        startForegroundSpecialUse()
        val ctrl = OverlayController(this) {
            stopOverlay()
        }
        controller = ctrl
        if (!ctrl.attach(restoreExpanded = persisted.isExpanded)) {
            stopOverlay()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopOverlay()
            return START_NOT_STICKY
        }
        startForegroundSpecialUse()
        controller?.reclampAndUpdate()
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.reclampAndUpdate()
    }

    private fun stopOverlay() {
        OverlayStateStore.update(this) { it.copy(isRunning = false, isExpanded = false) }
        controller?.detach()
        controller = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundSpecialUse() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "EPHS Overlay Service",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setContentTitle("EPHS Overlay active")
            .setContentText("Floating panel ready")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()

        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
    }

    override fun onDestroy() {
        controller?.detach()
        controller = null
        OverlayStateStore.update(this) { it.copy(isRunning = false, isExpanded = false) }
        super.onDestroy()
    }
}
