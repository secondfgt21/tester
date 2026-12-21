package com.ephs.overlay.bridge

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build

data class TargetDiagnosticSnapshot(
    val targetGameName: String,
    val targetPackage: String,
    val targetInstalled: Boolean,
    val versionName: String?,
    val versionCode: Long?,
    val targetSdkVersion: Int?,
    val minSdkVersion: Int?,
    val isDebuggable: Boolean,
    val hasAuthorizedBridgeService: Boolean,
    val exportedServices: List<String>,
    val bridgeStatus: BridgeStatus,
    val oneHitUnavailableReason: String,
    val gameSpeedUnavailableReason: String,
    val whatCanWork: List<String>,
    val whatCannotWork: List<String>
)

object TargetDiagnostics {

    fun inspect(
        context: Context,
        bridgeReport: TargetCompatibilityReport
    ): TargetDiagnosticSnapshot {
        val pkgInfo = queryPackageWithServices(context, GameCompatibility.TARGET_PACKAGE)
        val hasAuthorizedService = hasExportedAuthorizedAction(context, GameCompatibility.TARGET_PACKAGE)

        if (pkgInfo == null) {
            return buildSnapshot(
                targetInstalled = false,
                versionName = null,
                versionCode = null,
                targetSdkVersion = null,
                minSdkVersion = null,
                isDebuggable = false,
                hasAuthorizedBridgeService = false,
                exportedServices = emptyList(),
                bridgeStatus = BridgeStatus.TARGET_NOT_INSTALLED
            )
        }

        val appInfo = pkgInfo.applicationInfo
        val isDebuggable = appInfo != null &&
            (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
        val minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            appInfo?.minSdkVersion
        } else {
            null
        }
        val exportedServices = pkgInfo.services
            ?.filter { it.exported }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()

        return buildSnapshot(
            targetInstalled = true,
            versionName = pkgInfo.versionName,
            versionCode = versionCode,
            targetSdkVersion = appInfo?.targetSdkVersion,
            minSdkVersion = minSdk,
            isDebuggable = isDebuggable,
            hasAuthorizedBridgeService = hasAuthorizedService,
            exportedServices = exportedServices,
            bridgeStatus = bridgeReport.bridgeStatus
        )
    }

    internal fun buildSnapshot(
        targetInstalled: Boolean,
        versionName: String?,
        versionCode: Long?,
        targetSdkVersion: Int?,
        minSdkVersion: Int?,
        isDebuggable: Boolean,
        hasAuthorizedBridgeService: Boolean,
        exportedServices: List<String>,
        bridgeStatus: BridgeStatus
    ): TargetDiagnosticSnapshot {
        val oneHitReason = when {
            !targetInstalled ->
                "Target package (${GameCompatibility.TARGET_PACKAGE}) is not installed on this device."
            !hasAuthorizedBridgeService ->
                "UNAVAILABLE: The installed Oopsie Croco APK does not export an authorized bridge service " +
                    "(${GameCompatibility.AUTHORIZED_BRIDGE_ACTION}). Android isolates app processes, so a " +
                    "separate non-root overlay app cannot read or modify enemy health or combat damage inside " +
                    "the game process."
            bridgeStatus != BridgeStatus.CONNECTED ->
                "UNAVAILABLE: Bridge service is not connected (${bridgeStatus.label})."
            else ->
                "Connected through an authorized bridge interface."
        }

        val speedReason = when {
            !targetInstalled ->
                "Target package (${GameCompatibility.TARGET_PACKAGE}) is not installed on this device."
            !hasAuthorizedBridgeService ->
                "UNAVAILABLE: The installed Oopsie Croco APK does not expose an authorized time-scale or " +
                    "game-speed service. A separate non-root Android app cannot safely alter another app's " +
                    "frame clock or game loop speed."
            bridgeStatus != BridgeStatus.CONNECTED ->
                "UNAVAILABLE: Bridge service is not connected (${bridgeStatus.label})."
            else ->
                "Connected through an authorized bridge interface."
        }

        return TargetDiagnosticSnapshot(
            targetGameName = GameCompatibility.TARGET_GAME_NAME,
            targetPackage = GameCompatibility.TARGET_PACKAGE,
            targetInstalled = targetInstalled,
            versionName = versionName,
            versionCode = versionCode,
            targetSdkVersion = targetSdkVersion,
            minSdkVersion = minSdkVersion,
            isDebuggable = isDebuggable,
            hasAuthorizedBridgeService = hasAuthorizedBridgeService,
            exportedServices = exportedServices,
            bridgeStatus = bridgeStatus,
            oneHitUnavailableReason = oneHitReason,
            gameSpeedUnavailableReason = speedReason,
            whatCanWork = listOf(
                "Floating EPHS bubble and draggable overlay on top of Oopsie Croco",
                "Expandable 4-tab menu (HOME, MODS, SETTINGS, INFO) with opacity, size, and saved position",
                "Foreground overlay service lifecycle (LIVE / STOPPED / UNCONFIRMED) and HyperOS shortcuts",
                "Read-only package inspection, launcher shortcut, and exported-service diagnostics"
            ),
            whatCannotWork = listOf(
                "One Hit Damage on a retail APK without an authorized game-side bridge",
                "Game Speed (1x / 2x / 4x / Max) on a retail APK without an authorized time-scale interface",
                "Reading or writing another app's process memory from a separate non-root Android app"
            )
        )
    }

    private fun queryPackageWithServices(context: Context, packageName: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SERVICES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, PackageManager.GET_SERVICES)
            }
        }.getOrNull()
    }

    private fun hasExportedAuthorizedAction(context: Context, packageName: String): Boolean {
        val intent = Intent(GameCompatibility.AUTHORIZED_BRIDGE_ACTION).setPackage(packageName)
        val services = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentServices(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentServices(intent, 0)
            }
        }.getOrDefault(emptyList())
        return services.any { it.serviceInfo?.exported == true }
    }
}
