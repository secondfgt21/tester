package com.ephs.overlay.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ephs.overlay.BuildConfig
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.menu.MenuSize
import com.ephs.overlay.menu.ModMenuSettings
import com.ephs.overlay.overlay.OverlayService
import com.ephs.overlay.storage.SettingsRepository
import com.ephs.overlay.utils.DeviceCompatibility
import com.ephs.overlay.utils.PermissionManager
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private var bubbleVisibleSwitch: Switch? = null
    private var opacityLabel: TextView? = null
    private var opacitySeekBar: SeekBar? = null
    private val sizeButtons = mutableMapOf<MenuSize, Button>()
    private var binding = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        SettingsRepository.load(this)
        setContentView(buildContentView())

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SettingsRepository.settings.collect { settings ->
                    renderSettings(settings)
                }
            }
        }
    }

    override fun onDestroy() {
        bubbleVisibleSwitch = null
        opacityLabel = null
        opacitySeekBar = null
        sizeButtons.clear()
        super.onDestroy()
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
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

        val backBtn = actionButton("← Back to Dashboard", "#1E293B") { finish() }
        root.addView(backBtn)

        root.addView(TextView(this).apply {
            text = "Overlay & Device Settings"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(14), 0, dp(12))
        })

        // Appearance card
        val bubbleSwitch = Switch(this).apply {
            text = "Show Floating Bubble"
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setOnCheckedChangeListener { _, checked ->
                if (!binding) {
                    SettingsRepository.setBubbleVisible(this@SettingsActivity, checked)
                }
            }
        }
        bubbleVisibleSwitch = bubbleSwitch

        val opLabel = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(0, dp(10), 0, dp(4))
        }
        opacityLabel = opLabel

        val opBar = SeekBar(this).apply {
            max = 55
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !binding) {
                        val value = (45 + progress) / 100f
                        SettingsRepository.setMenuOpacity(this@SettingsActivity, value)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        opacitySeekBar = opBar

        val sizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(4))
        }
        MenuSize.entries.forEach { size ->
            val btn = Button(this).apply {
                text = size.label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginEnd = if (size != MenuSize.entries.last()) dp(6) else 0
                }
                setOnClickListener {
                    SettingsRepository.setMenuSize(this@SettingsActivity, size)
                }
            }
            sizeButtons[size] = btn
            sizeRow.addView(btn)
        }

        val resetPosBtn = actionButton("Reset Floating Bubble Position", "#334155") {
            SettingsRepository.resetBubblePosition(this)
            OverlayService.resetPositionIfRunning(this)
        }

        root.addView(
            card(
                "OVERLAY APPEARANCE",
                listOf(bubbleSwitch, opLabel, opBar, sizeRow, resetPosBtn)
            )
        )

        // POCO X6 Pro / HyperOS card
        val device = DeviceCompatibility.inspectDevice()
        val guide = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
            text = buildString {
                appendLine("Detected Device: ${device.manufacturer} ${device.model}")
                appendLine("OS: ${device.osDisplayLabel}")
                appendLine()
                appendLine("Recommended on POCO X6 Pro / HyperOS:")
                appendLine("1. Enable 'Display over other apps' for EPHS Mod Menu.")
                appendLine("2. In HyperOS Other Permissions, allow 'Display pop-up windows while running in the background'.")
                append("3. Set Battery Saver for EPHS Mod Menu to 'No restrictions' so HyperOS does not kill the overlay service while Oopsie Croco is in the foreground.")
            }
        }

        val overlayPermBtn = actionButton("Open Overlay Permission", "#0284C7") {
            startActivity(PermissionManager.createOverlayPermissionIntent(this))
        }
        val hyperOsBtn = actionButton("Open HyperOS Permissions", "#1D4ED8") {
            startActivity(PermissionManager.createHyperOsPermissionsIntent(this))
        }
        val batteryBtn = actionButton("Open Battery Optimization Settings", "#334155") {
            startActivity(PermissionManager.createBatterySettingsIntent(this))
        }

        root.addView(
            card(
                "POCO X6 PRO / HYPEROS COMPATIBILITY",
                listOf(guide, overlayPermBtn, hyperOsBtn, batteryBtn)
            )
        )

        // Build info
        val buildInfo = TextView(this).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            text = buildString {
                appendLine("Application: EPHS Mod Menu")
                appendLine("Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
                appendLine("Package: ${BuildConfig.APPLICATION_ID}")
                append("Target Package: ${GameCompatibility.TARGET_PACKAGE}")
            }
        }
        root.addView(card("BUILD INFORMATION", listOf(buildInfo)))

        scroll.addView(root)
        return scroll
    }

    private fun renderSettings(settings: ModMenuSettings) {
        binding = true
        try {
            bubbleVisibleSwitch?.isChecked = settings.bubbleVisible
            val pct = (settings.menuOpacity * 100f).roundToInt().coerceIn(45, 100)
            opacityLabel?.text = "Menu Opacity: $pct%"
            opacitySeekBar?.progress = pct - 45
            sizeButtons.forEach { (size, btn) ->
                val selected = size == settings.menuSize
                btn.setTextColor(Color.parseColor(if (selected) "#0B1220" else "#E2E8F0"))
                btn.background = pill(if (selected) "#38BDF8" else "#1E293B", cornerDp = 8)
            }
        } finally {
            binding = false
        }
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
            addView(TextView(this@SettingsActivity).apply {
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
                topMargin = dp(8)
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
