package com.ephs.overlay.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ephs.overlay.BuildConfig
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.menu.ModMenuRegistry
import com.ephs.overlay.overlay.OverlayService
import com.ephs.overlay.storage.OverlayRuntimeState
import com.ephs.overlay.storage.OverlayStateStore
import com.ephs.overlay.storage.ServiceLifecycleStatus
import com.ephs.overlay.storage.SettingsRepository
import com.ephs.overlay.utils.DeviceCompatibility
import com.ephs.overlay.utils.PermissionManager
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var registry: ModMenuRegistry
    private val deviceReport by lazy { DeviceCompatibility.inspectDevice() }

    private var serviceBadge: TextView? = null
    private var statusSummaryView: TextView? = null
    private var permissionSummaryView: TextView? = null
    private var moduleSummaryView: TextView? = null
    private var startOverlayBtn: Button? = null
    private var stopOverlayBtn: Button? = null
    private var grantOverlayBtn: Button? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshDashboard()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        // Idempotent init: preserves LIVE status across Activity recreation/rotation.
        OverlayStateStore.ensureInitialized(this)
        SettingsRepository.load(this)
        registry = ModMenuRegistry.getInstance(this)
        registry.refreshCompatibility()

        setContentView(buildContentView())

        if (PermissionManager.needsNotificationRuntimePermission() &&
            !PermissionManager.inspect(this).notificationsGranted
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    OverlayStateStore.state.collect { state ->
                        renderState(state)
                    }
                }
                launch {
                    registry.compatibility.collect { refreshDashboard() }
                }
                launch {
                    registry.oneHitState.collect { refreshDashboard() }
                }
                launch {
                    registry.gameSpeedState.collect { refreshDashboard() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        registry.refreshCompatibility()
        refreshDashboard()
    }

    override fun onDestroy() {
        serviceBadge = null
        statusSummaryView = null
        permissionSummaryView = null
        moduleSummaryView = null
        startOverlayBtn = null
        stopOverlayBtn = null
        grantOverlayBtn = null
        super.onDestroy()
    }

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#090E1A"))
            isFillViewport = true
            clipToPadding = false
        }

        val baseH = dp(18)
        val baseV = dp(20)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(baseH, baseV, baseH, baseV)
        }

        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            root.setPadding(
                baseH + bars.left,
                baseV + bars.top,
                baseH + bars.right,
                baseV + bars.bottom
            )
            insets
        }

        // Top header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16))
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@MainActivity).apply {
                text = "EPHS Mod Menu"
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.DEFAULT_BOLD
            })
            addView(TextView(this@MainActivity).apply {
                text = "v${BuildConfig.VERSION_NAME} • Target: ${GameCompatibility.TARGET_GAME_NAME}"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            })
        }

        val badge = TextView(this).apply {
            text = "STOPPED"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = pill("#334155", cornerDp = 10)
        }
        serviceBadge = badge

        header.addView(titleCol)
        header.addView(badge)
        root.addView(header)

        // Status card
        val statusText = bodyText()
        statusSummaryView = statusText
        root.addView(card("SERVICE & TARGET STATUS", listOf(statusText)))

        // Permissions card
        val permText = bodyText()
        permissionSummaryView = permText
        val permBtn = actionButton("Grant Overlay Permission", "#0284C7") {
            startActivity(PermissionManager.createOverlayPermissionIntent(this))
        }
        grantOverlayBtn = permBtn

        val hyperOsBtn = actionButton("HyperOS / Battery Settings", "#1E293B") {
            val intent = if (deviceReport.isXiaomiFamily) {
                PermissionManager.createHyperOsPermissionsIntent(this)
            } else {
                PermissionManager.createBatterySettingsIntent(this)
            }
            startActivity(intent)
        }
        root.addView(card("PERMISSIONS & HYPEROS SETUP", listOf(permText, permBtn, hyperOsBtn)))

        // Overlay actions card
        val startBtn = actionButton("Start Floating Overlay", "#16A34A") {
            val perms = PermissionManager.inspect(this)
            if (!perms.canDrawOverlays) {
                OverlayStateStore.recordError(
                    this,
                    "Grant 'Display over other apps' permission before starting the overlay."
                )
                return@actionButton
            }
            OverlayService.start(this)
        }
        startOverlayBtn = startBtn

        val launchBtn = actionButton("Launch Oopsie Croco", "#0284C7") {
            val launchIntent = packageManager.getLaunchIntentForPackage(GameCompatibility.TARGET_PACKAGE)
            if (launchIntent == null) {
                OverlayStateStore.recordError(
                    this,
                    "Oopsie Croco (${GameCompatibility.TARGET_PACKAGE}) is not installed."
                )
            } else {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
            }
        }

        val stopBtn = actionButton("Stop Floating Overlay", "#B91C1C") {
            OverlayService.stop(this)
        }
        stopOverlayBtn = stopBtn

        val settingsBtn = actionButton("Overlay & Device Settings", "#334155") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        root.addView(
            card(
                "OVERLAY CONTROLS",
                listOf(startBtn, launchBtn, stopBtn, settingsBtn)
            )
        )

        // Module compatibility card
        val modText = bodyText()
        moduleSummaryView = modText
        val diagnosticsBtn = actionButton("Target Bridge Diagnostics", "#1E293B") {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }
        root.addView(card("GAME MODIFICATION MODULES", listOf(modText, diagnosticsBtn)))

        scroll.addView(root)
        return scroll
    }

    private fun refreshDashboard() {
        renderState(OverlayStateStore.state.value)
    }

    private fun renderState(state: OverlayRuntimeState) {
        val perms = PermissionManager.inspect(this)
        val compat = registry.compatibility.value
        val oneHit = registry.oneHitState.value
        val speed = registry.gameSpeedState.value

        serviceBadge?.apply {
            text = state.serviceStatus.label
            val color = when (state.serviceStatus) {
                ServiceLifecycleStatus.LIVE -> "#166534"
                ServiceLifecycleStatus.UNCONFIRMED -> "#92400E"
                ServiceLifecycleStatus.STOPPED -> "#334155"
            }
            background = pill(color, cornerDp = 10)
        }

        statusSummaryView?.text = buildString {
            appendLine("Overlay Service: ${state.serviceStatus.label} (expanded=${state.isExpanded})")
            appendLine("Target Game: ${compat.targetGameName}")
            appendLine("Target Package: ${compat.targetPackage}")
            appendLine(
                "Installed: ${if (compat.targetInstalled) "YES (v${compat.targetVersionName ?: "?"})" else "NO"}"
            )
            appendLine("Authorized Bridge: ${compat.bridgeStatus.label}")
            appendLine("Device: ${deviceReport.manufacturer} ${deviceReport.model} — ${deviceReport.osDisplayLabel}")
            state.lastError?.let { append("Note: $it") }
        }

        permissionSummaryView?.text = buildString {
            appendLine("Overlay (SYSTEM_ALERT_WINDOW): ${if (perms.canDrawOverlays) "GRANTED" else "MISSING"}")
            appendLine("Notifications (Android 13+): ${if (perms.notificationsGranted) "GRANTED" else "NOT GRANTED"}")
            append(
                "Battery Optimization Exempt: ${if (perms.ignoringBatteryOptimizations) "YES" else "NO (recommended on HyperOS)"}"
            )
        }

        moduleSummaryView?.text = buildString {
            appendLine("One Hit Damage: ${if (oneHit.available) (if (oneHit.enabled) "ON" else "READY") else "UNAVAILABLE"}")
            appendLine("Game Speed: ${speed.activeMultiplierDisplay}")
            append(compat.statusDetail)
        }

        grantOverlayBtn?.visibility = if (perms.canDrawOverlays) View.GONE else View.VISIBLE
        startOverlayBtn?.text = if (state.serviceStatus == ServiceLifecycleStatus.LIVE) {
            "Overlay Running (Bring to Front)"
        } else {
            "Start Floating Overlay"
        }
        stopOverlayBtn?.isEnabled = state.serviceStatus != ServiceLifecycleStatus.STOPPED
        stopOverlayBtn?.alpha = if (state.serviceStatus != ServiceLifecycleStatus.STOPPED) 1.0f else 0.5f
    }

    private fun card(title: String, children: List<View>): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = pill("#111C30", strokeHex = "#1E293B", cornerDp = 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.06f
                setPadding(0, 0, 0, dp(8))
            })
            children.forEach { addView(it) }
        }
    }

    private fun bodyText(): TextView = TextView(this).apply {
        setTextColor(Color.parseColor("#E2E8F0"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setLineSpacing(dp(3).toFloat(), 1f)
        setPadding(0, 0, 0, dp(8))
    }

    private fun actionButton(label: String, bgHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = pill(bgHex, cornerDp = 9)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun pill(bgHex: String, strokeHex: String? = null, cornerDp: Int = 8): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(cornerDp).toFloat()
            setColor(Color.parseColor(bgHex))
            if (strokeHex != null) {
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
