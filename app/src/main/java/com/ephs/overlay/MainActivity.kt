package com.ephs.overlay

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    companion object {
        const val TARGET_PACKAGE = "com.oopsie.croco.challenge.leisure.battle.game"
    }

    private var statusView: TextView? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        renderStatus(OverlayStateStore.state.value)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OverlayStateStore.markProcessDeadOnBoot(this)

        val status = TextView(this).apply {
            textSize = 14f
            setPadding(0, 0, 0, 24)
        }
        statusView = status

        val permBtn = Button(this).apply {
            text = "1. Grant Overlay Permission"
            setOnClickListener {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }

        val startBtn = Button(this).apply {
            text = "2. Start Floating Overlay"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    OverlayStateStore.update(this@MainActivity) {
                        it.copy(lastError = "SYSTEM_ALERT_WINDOW not granted")
                    }
                    return@setOnClickListener
                }
                val intent = Intent(this@MainActivity, OverlayService::class.java)
                ContextCompat.startForegroundService(this@MainActivity, intent)
            }
        }

        val launchBtn = Button(this).apply {
            text = "3. Launch Oopsie Croco"
            setOnClickListener {
                val launchIntent = packageManager.getLaunchIntentForPackage(TARGET_PACKAGE)
                if (launchIntent == null) {
                    OverlayStateStore.update(this@MainActivity) {
                        it.copy(lastError = "Target not installed: $TARGET_PACKAGE")
                    }
                } else {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                }
            }
        }

        val stopBtn = Button(this).apply {
            text = "Stop Floating Overlay"
            setOnClickListener {
                val stopIntent = Intent(this@MainActivity, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_STOP
                }
                ContextCompat.startForegroundService(this@MainActivity, stopIntent)
            }
        }

        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(36, 48, 36, 36)
                addView(status)
                addView(permBtn)
                addView(startBtn)
                addView(launchBtn)
                addView(stopBtn)
            }
        )

        requestNotificationPermissionIfNeeded()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                OverlayStateStore.state.collect { renderStatus(it) }
            }
        }
    }

    override fun onDestroy() {
        statusView = null
        super.onDestroy()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun renderStatus(state: OverlayState) {
        val canOverlay = Settings.canDrawOverlays(this)
        val targetInstalled = runCatching {
            packageManager.getPackageInfo(TARGET_PACKAGE, 0)
            true
        }.getOrDefault(false)

        statusView?.text = buildString {
            appendLine("Overlay permission: ${if (canOverlay) "GRANTED" else "MISSING"}")
            appendLine("Target: ${if (targetInstalled) "INSTALLED" else "NOT FOUND"}")
            appendLine("Service running: ${state.isRunning} (expanded=${state.isExpanded})")
            state.lastError?.let { append("Last note: $it") }
        }
    }
}
