package com.ephs.overlay.utils

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermissionSnapshot(
    val canDrawOverlays: Boolean,
    val notificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean
)

object PermissionManager {

    fun inspect(context: Context): PermissionSnapshot {
        val canDraw = Settings.canDrawOverlays(context)
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        return PermissionSnapshot(
            canDrawOverlays = canDraw,
            notificationsGranted = notifGranted,
            ignoringBatteryOptimizations = ignoringBattery
        )
    }

    fun needsNotificationRuntimePermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

    fun createOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun createAppDetailsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun createBatterySettingsIntent(context: Context): Intent {
        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        return if (batteryIntent.resolveActivity(context.packageManager) != null) {
            batteryIntent
        } else {
            createAppDetailsIntent(context)
        }
    }

    /**
     * Opens HyperOS/MIUI "Other permissions" screen when available (needed on Xiaomi/POCO
     * devices for "Display pop-up windows while running in the background"), falling back
     * safely to standard Android App Details.
     */
    fun createHyperOsPermissionsIntent(context: Context): Intent {
        val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            putExtra("extra_pkgname", context.packageName)
        }
        return if (miuiIntent.resolveActivity(context.packageManager) != null) {
            miuiIntent
        } else {
            createAppDetailsIntent(context)
        }
    }
}
