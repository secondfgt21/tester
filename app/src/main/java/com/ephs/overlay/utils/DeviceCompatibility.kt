package com.ephs.overlay.utils

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build

data class TargetPackageInfo(
    val packageName: String,
    val installed: Boolean,
    val versionName: String?,
    val versionCode: Long?
)

data class DeviceEnvironmentReport(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val isXiaomiFamily: Boolean,
    val hyperOsVersion: String?,
    val miuiVersion: String?
) {
    val osDisplayLabel: String
        get() = when {
            !hyperOsVersion.isNullOrBlank() -> "HyperOS $hyperOsVersion (Android $androidRelease / API $sdkInt)"
            !miuiVersion.isNullOrBlank() -> "MIUI $miuiVersion (Android $androidRelease / API $sdkInt)"
            else -> "Android $androidRelease (API $sdkInt)"
        }
}

object DeviceCompatibility {

    fun inspectDevice(): DeviceEnvironmentReport {
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val brand = Build.BRAND.orEmpty()
        val model = Build.MODEL.orEmpty()
        val isXiaomi = listOf(manufacturer, brand).any {
            it.equals("xiaomi", ignoreCase = true) ||
                it.equals("poco", ignoreCase = true) ||
                it.equals("redmi", ignoreCase = true)
        }
        val hyperOs = readSystemProperty("ro.mi.os.version.name")
        val miui = readSystemProperty("ro.miui.ui.version.name")

        return DeviceEnvironmentReport(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            isXiaomiFamily = isXiaomi || !hyperOs.isNullOrBlank() || !miui.isNullOrBlank(),
            hyperOsVersion = hyperOs,
            miuiVersion = miui
        )
    }

    fun inspectPackage(context: Context, packageName: String): TargetPackageInfo {
        val info: PackageInfo? = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
        }.getOrNull()

        if (info == null) {
            return TargetPackageInfo(
                packageName = packageName,
                installed = false,
                versionName = null,
                versionCode = null
            )
        }

        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

        return TargetPackageInfo(
            packageName = packageName,
            installed = true,
            versionName = info.versionName,
            versionCode = code
        )
    }

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(key: String): String? {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val get = clazz.getMethod("get", String::class.java, String::class.java)
            val value = get.invoke(null, key, "") as? String
            value?.trim()?.ifEmpty { null }
        }.getOrNull()
    }
}
