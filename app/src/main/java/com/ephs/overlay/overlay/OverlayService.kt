package com.ephs.overlay.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ephs.overlay.R
import com.ephs.overlay.menu.ModMenuRegistry
import com.ephs.overlay.storage.OverlayStateStore
import com.ephs.overlay.storage.SettingsRepository
import com.ephs.overlay.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.ephs.overlay.action.START"
        const val ACTION_STOP = "com.ephs.overlay.action.STOP"
        const val ACTION_RESTART = "com.ephs.overlay.action.RESTART"
        const val ACTION_EXPAND_MENU = "com.ephs.overlay.action.EXPAND_MENU"
        const val ACTION_RESET_POSITION = "com.ephs.overlay.action.RESET_POSITION"

        private const val CHANNEL_ID = "ephs_mod_menu_service_v1"
        private const val NOTIFICATION_ID = 4101

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (OverlayStateStore.isServiceLiveInProcess()) {
                val intent = Intent(context, OverlayService::class.java).apply {
                    action = ACTION_STOP
                }
                runCatching { context.startService(intent) }
                    .onFailure { context.stopService(Intent(context, OverlayService::class.java)) }
            } else {
                context.stopService(Intent(context, OverlayService::class.java))
                OverlayStateStore.clearUnconfirmedIfStopped(context)
            }
        }

        fun resetPositionIfRunning(context: Context) {
            if (!OverlayStateStore.isServiceLiveInProcess()) return
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_RESET_POSITION
            }
            runCatching { context.startService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: OverlayController? = null
    private var sessionToken: String? = null
    private lateinit var registry: ModMenuRegistry

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        OverlayStateStore.ensureInitialized(this)
        SettingsRepository.load(this)
        registry = ModMenuRegistry.getInstance(this)
        registry.initialize()

        // Always enter foreground promptly so Android 12-16 never raises FGS timeout.
        startForegroundSpecialUse()

        // Only react to appearance changes (ignoring bubble coordinate saves) so dragging
        // the bubble or opacity slider does not cause redundant menu re-renders.
        serviceScope.launch {
            SettingsRepository.settings
                .distinctUntilChangedBy { Triple(it.bubbleVisible, it.menuOpacity, it.menuSize) }
                .drop(1)
                .collect { settings ->
                    controller?.applySettingsUpdate(settings)
                }
        }

        // React immediately when the authorized bridge connects, disconnects, or updates state.
        serviceScope.launch {
            registry.compatibility.collect { controller?.renderCurrentState() }
        }
        serviceScope.launch {
            registry.oneHitState.collect { controller?.renderCurrentState() }
        }
        serviceScope.launch {
            registry.gameSpeedState.collect { controller?.renderCurrentState() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopOverlay(error = null)
                return START_NOT_STICKY
            }
            ACTION_RESET_POSITION -> {
                controller?.resetPosition()
                return START_NOT_STICKY
            }
            ACTION_EXPAND_MENU -> {
                if (ensureOverlayAttached(restoreExpanded = true)) {
                    controller?.setExpanded(true)
                }
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                controller?.detach()
                controller = null
                registry.refreshCompatibility()
                val settings = SettingsRepository.load(this)
                val restoredExpanded = settings.lastExpanded || !settings.bubbleVisible
                if (!ensureOverlayAttached(restoreExpanded = restoredExpanded)) {
                    stopOverlay(error = "Unable to reattach floating overlay")
                }
                return START_NOT_STICKY
            }
            else -> {
                startForegroundSpecialUse()
                val settings = SettingsRepository.load(this)
                // Prevent launching into an invisible state if both bubble and menu were hidden.
                if (!settings.bubbleVisible && !settings.lastExpanded) {
                    SettingsRepository.setBubbleVisible(this, true)
                }
                val restoredExpanded = SettingsRepository.settings.value.lastExpanded
                if (!ensureOverlayAttached(restoreExpanded = restoredExpanded)) {
                    stopOverlay(error = "SYSTEM_ALERT_WINDOW permission missing or overlay attach failed")
                }
                return START_NOT_STICKY
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.reclampAndUpdate()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the floating overlay active when the user switches away from the dashboard.
        controller?.reclampAndUpdate()
        super.onTaskRemoved(rootIntent)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopOverlay(error = "Foreground service stopped by system timeout")
    }

    private fun ensureOverlayAttached(restoreExpanded: Boolean): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            OverlayStateStore.recordError(this, "Overlay permission (SYSTEM_ALERT_WINDOW) is not granted")
            return false
        }

        val existing = controller
        if (existing != null && existing.isAttached()) {
            existing.renderCurrentState()
            existing.reclampAndUpdate()
            if (sessionToken == null) {
                sessionToken = OverlayStateStore.markServiceLive(this, restoreExpanded)
            }
            return true
        }

        val ctrl = OverlayController(
            context = this,
            registry = registry,
            serviceScope = serviceScope,
            onRequestStop = { stopOverlay(error = null) },
            onRequestRestart = {
                val restartIntent = Intent(this, OverlayService::class.java).apply {
                    action = ACTION_RESTART
                }
                runCatching { startService(restartIntent) }
            }
        )
        controller = ctrl
        val attached = ctrl.attach(restoreExpanded = restoreExpanded)
        if (attached) {
            sessionToken = OverlayStateStore.markServiceLive(this, restoreExpanded)
        }
        return attached
    }

    private fun stopOverlay(error: String?) {
        controller?.detach()
        controller = null
        registry.shutdown()
        OverlayStateStore.markServiceStopped(this, token = sessionToken, error = error)
        sessionToken = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundSpecialUse() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "EPHS Mod Menu Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the EPHS floating mod menu active over games"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val expandMenuIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, OverlayService::class.java).apply { action = ACTION_EXPAND_MENU },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notification = builder
            .setContentTitle("EPHS Mod Menu active")
            .setContentText("Floating overlay ready for Oopsie Croco")
            .setSmallIcon(R.drawable.ic_notification_ephs)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Open Menu",
                    expandMenuIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    stopIntent
                ).build()
            )
            .build()

        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        controller?.detach()
        controller = null
        if (::registry.isInitialized) {
            registry.shutdown()
        }
        OverlayStateStore.markServiceStopped(this, token = sessionToken, error = null)
        sessionToken = null
        super.onDestroy()
    }
}
