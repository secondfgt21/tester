package com.ephs.overlay.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.ephs.overlay.bridge.BridgeEventLog
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.bridge.TargetDiagnosticSnapshot
import com.ephs.overlay.bridge.TargetDiagnostics
import com.ephs.overlay.menu.ModMenuRegistry
import com.ephs.overlay.utils.DeviceCompatibility

class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var registry: ModMenuRegistry
    private var packageSummaryView: TextView? = null
    private var exportedServicesView: TextView? = null
    private var oneHitReasonView: TextView? = null
    private var gameSpeedReasonView: TextView? = null
    private var capabilitiesView: TextView? = null
    private var eventLogView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        registry = ModMenuRegistry.getInstance(this)
        setContentView(buildContentView())
        runDiagnostics()
    }

    override fun onResume() {
        super.onResume()
        runDiagnostics()
    }

    override fun onDestroy() {
        packageSummaryView = null
        exportedServicesView = null
        oneHitReasonView = null
        gameSpeedReasonView = null
        capabilitiesView = null
        eventLogView = null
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

        val backBtn = actionButton("← Back", "#1E293B") { finish() }
        root.addView(backBtn)

        root.addView(TextView(this).apply {
            text = "Target Bridge Diagnostics"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(14), 0, dp(4))
        })

        root.addView(TextView(this).apply {
            text = "Checks whether ${GameCompatibility.TARGET_GAME_NAME} exposes an officially supported bridge or exported service."
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, 0, 0, dp(12))
        })

        val pkgSummary = bodyText()
        packageSummaryView = pkgSummary
        root.addView(card("TARGET APK INSPECTION", listOf(pkgSummary)))

        val exportedView = bodyText()
        exportedServicesView = exportedView
        root.addView(card("EXPORTED SERVICES IN TARGET APK", listOf(exportedView)))

        val oneHitView = bodyText()
        oneHitReasonView = oneHitView
        root.addView(card("ONE HIT DAMAGE — UNAVAILABLE REASON", listOf(oneHitView)))

        val speedView = bodyText()
        gameSpeedReasonView = speedView
        root.addView(card("GAME SPEED — UNAVAILABLE REASON", listOf(speedView)))

        val capView = bodyText()
        capabilitiesView = capView
        root.addView(card("APK-ONLY CAPABILITY BOUNDARY", listOf(capView)))

        val logView = bodyText()
        eventLogView = logView
        root.addView(card("BRIDGE EVENT & ERROR LOG", listOf(logView)))

        val refreshBtn = actionButton("Re-run Diagnostics", "#0284C7") {
            runDiagnostics()
        }
        root.addView(refreshBtn)

        scroll.addView(root)
        return scroll
    }

    private fun runDiagnostics() {
        val report = registry.inspectAndRefreshReport()
        val snapshot = TargetDiagnostics.inspect(this, report)
        renderSnapshot(snapshot)
    }

    private fun renderSnapshot(s: TargetDiagnosticSnapshot) {
        val device = DeviceCompatibility.inspectDevice()
        packageSummaryView?.text = buildString {
            appendLine("Target Game: ${s.targetGameName}")
            appendLine("Package: ${s.targetPackage}")
            appendLine("Installed: ${if (s.targetInstalled) "YES" else "NO"}")
            if (s.targetInstalled) {
                appendLine("Version: ${s.versionName ?: "unknown"} (code ${s.versionCode ?: "?"})")
                appendLine("SDK: minSdk=${s.minSdkVersion ?: "?"}, targetSdk=${s.targetSdkVersion ?: "?"}")
                appendLine("APK Debuggable Flag: ${if (s.isDebuggable) "YES" else "NO (release APK)"}")
            }
            appendLine("Authorized Bridge Service (${GameCompatibility.AUTHORIZED_BRIDGE_ACTION}): ${if (s.hasAuthorizedBridgeService) "FOUND" else "NOT FOUND"}")
            appendLine("Bridge Status: ${s.bridgeStatus.label}")
            append("Device: ${device.manufacturer} ${device.model} — ${device.osDisplayLabel}")
        }

        exportedServicesView?.text = if (!s.targetInstalled) {
            "Target APK is not installed; cannot inspect exported services."
        } else if (s.exportedServices.isEmpty()) {
            "0 exported services declared in ${s.targetPackage}.\nNo officially supported game-side bridge service exists in this APK."
        } else {
            buildString {
                appendLine("Found ${s.exportedServices.size} exported service(s):")
                s.exportedServices.take(20).forEach { name ->
                    appendLine("• $name")
                }
                if (s.exportedServices.size > 20) {
                    appendLine("… and ${s.exportedServices.size - 20} more")
                }
                if (!s.hasAuthorizedBridgeService) {
                    append("\nNone of these services implement ${GameCompatibility.AUTHORIZED_BRIDGE_ACTION}.")
                }
            }
        }

        oneHitReasonView?.text = s.oneHitUnavailableReason
        gameSpeedReasonView?.text = s.gameSpeedUnavailableReason

        capabilitiesView?.text = buildString {
            appendLine("CAN WORK WITH APK-ONLY SETUP:")
            s.whatCanWork.forEach { appendLine("✓ $it") }
            appendLine()
            appendLine("CANNOT WORK WITH APK-ONLY SETUP:")
            s.whatCannotWork.forEach { appendLine("✕ $it") }
        }

        val logs = BridgeEventLog.snapshot()
        eventLogView?.text = if (logs.isEmpty()) {
            "No bridge events recorded yet."
        } else {
            logs.takeLast(12).joinToString("\n") { it.formatLine() }
        }
    }

    private fun ModMenuRegistry.inspectAndRefreshReport() = refreshCompatibility()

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
            addView(TextView(this@DiagnosticsActivity).apply {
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
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun actionButton(label: String, bgHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = pill(bgHex, cornerDp = 9)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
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
