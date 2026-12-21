package com.ephs.overlay.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.ephs.overlay.BuildConfig
import com.ephs.overlay.bridge.BridgeStatus
import com.ephs.overlay.menu.MenuSize
import com.ephs.overlay.menu.MenuTab
import com.ephs.overlay.menu.ModMenuSettings
import com.ephs.overlay.menu.ModMenuState
import com.ephs.overlay.modules.DamageMode
import com.ephs.overlay.modules.FeatureConfirmationState
import com.ephs.overlay.modules.SpeedPreset
import com.ephs.overlay.utils.DeviceEnvironmentReport
import kotlin.math.roundToInt

private class MaxHeightScrollView(context: Context) : ScrollView(context) {
    var maxHeightPx: Int = Int.MAX_VALUE
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val boundedHeightSpec = if (maxHeightPx in 1 until Int.MAX_VALUE) {
            val incomingMode = MeasureSpec.getMode(heightMeasureSpec)
            val incomingSize = MeasureSpec.getSize(heightMeasureSpec)
            val targetSize = if (incomingMode == MeasureSpec.UNSPECIFIED) {
                maxHeightPx
            } else {
                minOf(incomingSize, maxHeightPx)
            }
            MeasureSpec.makeMeasureSpec(targetSize, MeasureSpec.AT_MOST)
        } else {
            heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, boundedHeightSpec)
    }
}

interface FloatingMenuCallbacks {
    fun onSelectTab(tab: MenuTab)
    fun onMinimize()
    fun onStopService()
    fun onLaunchTargetGame()
    fun onRefreshCompatibility()
    fun onToggleOneHitDamage(enabled: Boolean)
    fun onSelectDamageMode(mode: DamageMode)
    fun onTestOneHitDamage()
    fun onSelectSpeedPreset(preset: SpeedPreset)
    fun onResetGameSpeed()
    fun onSyncLiveState()
    fun onToggleBubbleVisible(visible: Boolean)
    fun onChangeMenuOpacity(opacity: Float)
    fun onSelectMenuSize(size: MenuSize)
    fun onResetBubblePosition()
    fun onRestartOverlayService()
    fun onOpenDiagnostics()
}

@SuppressLint("ViewConstructor")
class FloatingMenuView(
    context: Context,
    private val deviceReport: DeviceEnvironmentReport,
    private val callbacks: FloatingMenuCallbacks
) : LinearLayout(context) {

    private val panelBackground = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(Color.parseColor("#F20B1220"))
        setStroke(dp(1), Color.parseColor("#334155"))
    }

    private val statusBadgeView: TextView
    private val tabButtons = mutableMapOf<MenuTab, Button>()
    private val scrollView: MaxHeightScrollView
    private val contentContainer: LinearLayout
    private val feedbackBanner: TextView

    // HOME views
    private val homeSection: LinearLayout
    private val homeTargetStatus: TextView
    private val homeServiceStatus: TextView
    private val homeBridgeStatus: TextView
    private val homeFeatureSummary: TextView

    // MODIFICATIONS views
    private val modsSection: LinearLayout
    private val oneHitBadge: TextView
    private val oneHitConfigLabel: TextView
    private val oneHitDetail: TextView
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private val oneHitSwitch: Switch
    private val damageModeButtons = mutableMapOf<DamageMode, Button>()
    private val oneHitSelfTestBtn: Button
    private val speedBadge: TextView
    private val speedActiveLabel: TextView
    private val speedDetail: TextView
    private val speedPresetButtons = mutableMapOf<SpeedPreset, Button>()
    private val speedResetBtn: Button
    private val speedSyncBtn: Button

    // SETTINGS views
    private val settingsSection: LinearLayout
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private val bubbleVisibleSwitch: Switch
    private val opacityLabel: TextView
    private val opacitySeekBar: SeekBar
    private val sizeButtons = mutableMapOf<MenuSize, Button>()

    // INFO views
    private val infoSection: LinearLayout
    private val infoBody: TextView

    private var bindingState = false

    init {
        orientation = LinearLayout.VERTICAL
        background = panelBackground
        elevation = dp(10).toFloat()
        setPadding(dp(12), dp(10), dp(12), dp(12))

        // Header bar
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }

        val brandBadge = TextView(context).apply {
            text = "EPHS"
            setTextColor(Color.parseColor("#0B1220"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(3), dp(6), dp(3))
            background = pillDrawable("#38BDF8", cornerDp = 6)
        }

        val titleView = TextView(context).apply {
            text = "Mod Menu"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, dp(6), 0)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }

        statusBadgeView = TextView(context).apply {
            text = "LIVE"
            setTextColor(Color.parseColor("#DCFCE7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(7), dp(3), dp(7), dp(3))
            background = pillDrawable("#166534", cornerDp = 8)
        }

        val minimizeBtn = headerActionButton("—", "#1E293B", "#E2E8F0") {
            callbacks.onMinimize()
        }
        val stopBtn = headerActionButton("✕", "#7F1D1D", "#FEE2E2") {
            callbacks.onStopService()
        }

        headerRow.addView(brandBadge)
        headerRow.addView(titleView)
        headerRow.addView(statusBadgeView)
        headerRow.addView(minimizeBtn)
        headerRow.addView(stopBtn)
        addView(headerRow)

        // Tab bar
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        MenuTab.entries.forEach { tab ->
            val btn = Button(context).apply {
                text = tab.title
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                typeface = Typeface.DEFAULT_BOLD
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(4), dp(6), dp(4), dp(6))
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (tab != MenuTab.entries.last()) dp(4) else 0
                }
                setOnClickListener { callbacks.onSelectTab(tab) }
            }
            tabButtons[tab] = btn
            tabRow.addView(btn)
        }
        addView(tabRow)

        // Feedback banner
        feedbackBanner = TextView(context).apply {
            visibility = View.GONE
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = pillDrawable("#422006", strokeHex = "#B45309", cornerDp = 8)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        addView(feedbackBanner)

        // Scrollable body
        contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView = MaxHeightScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(
                contentContainer,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            )
        }
        addView(
            scrollView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )

        // --- HOME SECTION ---
        homeSection = sectionContainer()
        homeTargetStatus = bodyText()
        homeServiceStatus = bodyText()
        homeBridgeStatus = bodyText()
        homeFeatureSummary = bodyText()

        homeSection.addView(cardBlock("TARGET & OVERLAY STATUS", listOf(
            homeTargetStatus,
            homeServiceStatus,
            homeBridgeStatus
        )))
        homeSection.addView(cardBlock("ACTIVE FEATURES", listOf(homeFeatureSummary)))

        val homeActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            }
        }
        val launchGameBtn = primaryButton("Launch Oopsie Croco", "#0284C7") {
            callbacks.onLaunchTargetGame()
        }.apply {
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        }
        val refreshBtn = primaryButton("Refresh", "#334155") {
            callbacks.onRefreshCompatibility()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }
        homeActions.addView(launchGameBtn)
        homeActions.addView(refreshBtn)
        homeSection.addView(homeActions)

        // --- MODIFICATIONS SECTION ---
        modsSection = sectionContainer()

        oneHitBadge = badgeText("UNAVAILABLE")
        oneHitConfigLabel = TextView(context).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, dp(4), 0, dp(4))
        }
        oneHitDetail = bodyText()
        oneHitSwitch = Switch(context).apply {
            text = "Enable One Hit Damage"
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnCheckedChangeListener { _, checked ->
                if (!bindingState) {
                    callbacks.onToggleOneHitDamage(checked)
                }
            }
        }
        val damageModeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }
        DamageMode.entries.forEach { mode ->
            val btn = Button(context).apply {
                text = mode.label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                typeface = Typeface.DEFAULT_BOLD
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(3), dp(6), dp(3), dp(6))
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (mode != DamageMode.entries.last()) dp(3) else 0
                }
                setOnClickListener { callbacks.onSelectDamageMode(mode) }
            }
            damageModeButtons[mode] = btn
            damageModeRow.addView(btn)
        }
        oneHitSelfTestBtn = primaryButton("Test Damage Hook", "#334155") {
            callbacks.onTestOneHitDamage()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            }
        }
        modsSection.addView(
            featureCard(
                title = "One Hit Damage",
                badge = oneHitBadge,
                views = listOf(oneHitSwitch, oneHitConfigLabel, damageModeRow, oneHitSelfTestBtn, oneHitDetail)
            )
        )

        speedBadge = badgeText("UNAVAILABLE")
        speedActiveLabel = TextView(context).apply {
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(6))
        }
        speedDetail = bodyText()

        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }
        SpeedPreset.entries.forEach { preset ->
            val btn = Button(context).apply {
                text = preset.label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.DEFAULT_BOLD
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(4), dp(7), dp(4), dp(7))
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (preset != SpeedPreset.entries.last()) dp(4) else 0
                }
                setOnClickListener { callbacks.onSelectSpeedPreset(preset) }
            }
            speedPresetButtons[preset] = btn
            presetRow.addView(btn)
        }

        val speedActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }
        speedResetBtn = primaryButton("Reset to 1x", "#334155") {
            callbacks.onResetGameSpeed()
        }.apply {
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        }
        speedSyncBtn = primaryButton("Sync Speed", "#1E293B") {
            callbacks.onSyncLiveState()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }
        speedActionRow.addView(speedResetBtn)
        speedActionRow.addView(speedSyncBtn)

        modsSection.addView(
            featureCard(
                title = "Game Speed",
                badge = speedBadge,
                views = listOf(speedActiveLabel, presetRow, speedActionRow, speedDetail)
            )
        )

        // --- SETTINGS SECTION ---
        settingsSection = sectionContainer()

        bubbleVisibleSwitch = Switch(context).apply {
            text = "Show Floating Bubble"
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnCheckedChangeListener { _, checked ->
                if (!bindingState) {
                    callbacks.onToggleBubbleVisible(checked)
                }
            }
        }

        opacityLabel = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(8), 0, dp(2))
        }

        opacitySeekBar = SeekBar(context).apply {
            max = 55 // maps 0..55 to 45%..100%
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && !bindingState) {
                        val opacity = (45 + progress) / 100f
                        opacityLabel.text = "Menu Opacity: ${45 + progress}%"
                        callbacks.onChangeMenuOpacity(opacity)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }

        val sizeLabel = TextView(context).apply {
            text = "Menu Size"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(8), 0, dp(4))
        }

        val sizeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        MenuSize.entries.forEach { size ->
            val btn = Button(context).apply {
                text = size.label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(4), dp(6), dp(4), dp(6))
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (size != MenuSize.entries.last()) dp(4) else 0
                }
                setOnClickListener { callbacks.onSelectMenuSize(size) }
            }
            sizeButtons[size] = btn
            sizeRow.addView(btn)
        }

        settingsSection.addView(
            cardBlock(
                "OVERLAY APPEARANCE",
                listOf(bubbleVisibleSwitch, opacityLabel, opacitySeekBar, sizeLabel, sizeRow)
            )
        )

        val resetPosBtn = primaryButton("Reset Floating Position", "#334155") {
            callbacks.onResetBubblePosition()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }
        val restartSvcBtn = primaryButton("Restart Overlay Service", "#1D4ED8") {
            callbacks.onRestartOverlayService()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        settingsSection.addView(cardBlock("SERVICE CONTROLS", listOf(resetPosBtn, restartSvcBtn)))

        // --- INFO SECTION ---
        infoSection = sectionContainer()
        infoBody = bodyText()
        val openDiagnosticsBtn = primaryButton("Open Target Bridge Diagnostics", "#1E293B") {
            callbacks.onOpenDiagnostics()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        }
        infoSection.addView(cardBlock("BUILD & COMPATIBILITY", listOf(infoBody, openDiagnosticsBtn)))

        contentContainer.addView(homeSection)
        contentContainer.addView(modsSection)
        contentContainer.addView(settingsSection)
        contentContainer.addView(infoSection)
    }

    fun showFeedback(message: String?) {
        if (message.isNullOrBlank()) {
            feedbackBanner.visibility = View.GONE
        } else {
            feedbackBanner.text = message
            feedbackBanner.visibility = View.VISIBLE
        }
    }

    fun syncExternalSettings(settings: ModMenuSettings) {
        bindingState = true
        try {
            alpha = settings.menuOpacity.coerceIn(0.45f, 1.0f)
            scrollView.maxHeightPx = dp(settings.menuSize.maxHeightDp - 110).coerceAtLeast(dp(180))
            bubbleVisibleSwitch.isChecked = settings.bubbleVisible
            val pct = (settings.menuOpacity * 100f).roundToInt().coerceIn(45, 100)
            opacityLabel.text = "Menu Opacity: $pct%"
            if (!opacitySeekBar.isPressed) {
                opacitySeekBar.progress = pct - 45
            }
            sizeButtons.forEach { (size, btn) ->
                val selected = settings.menuSize == size
                btn.setTextColor(Color.parseColor(if (selected) "#0B1220" else "#E2E8F0"))
                btn.background = pillDrawable(
                    bgHex = if (selected) "#38BDF8" else "#1E293B",
                    cornerDp = 7
                )
            }
        } finally {
            bindingState = false
        }
    }

    fun render(state: ModMenuState) {
        bindingState = true
        try {
            // Apply opacity and size
            alpha = state.settings.menuOpacity.coerceIn(0.45f, 1.0f)
            scrollView.maxHeightPx = dp(state.settings.menuSize.maxHeightDp - 110).coerceAtLeast(dp(180))

            // Status pill
            statusBadgeView.text = state.overlayState.serviceStatus.label

            // Tabs
            val activeTab = state.overlayState.activeTab
            tabButtons.forEach { (tab, btn) ->
                val selected = tab == activeTab
                btn.setTextColor(Color.parseColor(if (selected) "#0B1220" else "#CBD5E1"))
                btn.background = pillDrawable(
                    bgHex = if (selected) "#38BDF8" else "#1E293B",
                    cornerDp = 7
                )
            }
            homeSection.visibility = if (activeTab == MenuTab.HOME) View.VISIBLE else View.GONE
            modsSection.visibility = if (activeTab == MenuTab.MODIFICATIONS) View.VISIBLE else View.GONE
            settingsSection.visibility = if (activeTab == MenuTab.SETTINGS) View.VISIBLE else View.GONE
            infoSection.visibility = if (activeTab == MenuTab.INFO) View.VISIBLE else View.GONE

            // HOME
            val compat = state.compatibility
            homeTargetStatus.text = if (compat.targetInstalled) {
                "Target: ${compat.targetGameName} INSTALLED (v${compat.targetVersionName ?: "?"})"
            } else {
                "Target: ${compat.targetGameName} NOT INSTALLED"
            }
            homeServiceStatus.text = "Overlay Service: ${state.overlayState.serviceStatus.label}"
            homeBridgeStatus.text = "Authorized Bridge: ${compat.bridgeStatus.label}"
            homeFeatureSummary.text = buildString {
                appendLine("One Hit Damage: ${if (!state.oneHitDamage.available) "UNAVAILABLE" else if (state.oneHitDamage.enabled) "ON" else "OFF"}")
                append("Game Speed: ${state.gameSpeed.activeMultiplierDisplay}")
            }

            // MODS - One Hit Damage
            val ohd = state.oneHitDamage
            oneHitBadge.text = ohd.confirmationState.badgeLabel
            oneHitBadge.background = pillDrawable(
                when (ohd.confirmationState) {
                    FeatureConfirmationState.CONFIRMED_ACTIVE -> "#166534"
                    FeatureConfirmationState.READY -> "#334155"
                    FeatureConfirmationState.PENDING -> "#92400E"
                    FeatureConfirmationState.UNAVAILABLE, FeatureConfirmationState.ERROR -> "#7F1D1D"
                },
                cornerDp = 6
            )
            oneHitSwitch.isEnabled = ohd.available
            oneHitSwitch.isChecked = ohd.isConfirmedActive
            oneHitConfigLabel.text = "Test Profile: ${ohd.config.summaryLabel}"
            damageModeButtons.forEach { (mode, btn) ->
                val selected = ohd.config.mode == mode
                btn.setTextColor(Color.parseColor(if (selected) "#0B1220" else "#E2E8F0"))
                btn.background = pillDrawable(
                    bgHex = if (selected) "#38BDF8" else "#1E293B",
                    cornerDp = 6
                )
            }
            oneHitSelfTestBtn.isEnabled = ohd.available
            oneHitSelfTestBtn.alpha = if (ohd.available) 1.0f else 0.45f
            oneHitDetail.text = buildString {
                append(ohd.statusMessage)
                ohd.lastSelfTestSummary?.let { append("\n$it") }
                if (!ohd.available) {
                    append("\n${compat.requiredTestInterface}")
                }
            }

            // MODS - Game Speed
            val spd = state.gameSpeed
            speedBadge.text = spd.confirmationState.badgeLabel
            speedBadge.background = pillDrawable(
                when (spd.confirmationState) {
                    FeatureConfirmationState.CONFIRMED_ACTIVE -> "#166534"
                    FeatureConfirmationState.READY -> "#334155"
                    FeatureConfirmationState.PENDING -> "#92400E"
                    FeatureConfirmationState.UNAVAILABLE, FeatureConfirmationState.ERROR -> "#7F1D1D"
                },
                cornerDp = 6
            )
            speedActiveLabel.text = "Confirmed Speed: ${spd.activeMultiplierDisplay}"
            speedPresetButtons.forEach { (preset, btn) ->
                val selected = spd.available && spd.activePreset == preset
                val enabled = spd.available && (preset != SpeedPreset.MAXIMUM || spd.supportedMaxMultiplier != null)
                btn.isEnabled = enabled
                btn.alpha = if (enabled) 1.0f else 0.45f
                btn.setTextColor(Color.parseColor(if (selected) "#0B1220" else "#E2E8F0"))
                btn.background = pillDrawable(
                    bgHex = if (selected) "#22C55E" else "#1E293B",
                    strokeHex = if (selected) "#86EFAC" else "#334155",
                    cornerDp = 7
                )
            }
            speedResetBtn.isEnabled = spd.available
            speedResetBtn.alpha = if (spd.available) 1.0f else 0.45f
            speedSyncBtn.isEnabled = spd.available
            speedSyncBtn.alpha = if (spd.available) 1.0f else 0.45f
            speedDetail.text = if (spd.available) {
                val maxInfo = spd.supportedMaxMultiplier?.let { "Verified Max: ${it}x" }
                    ?: "Verified Max: Not reported by test build"
                "${spd.statusMessage}\n$maxInfo"
            } else {
                "${spd.statusMessage}\nMax speed is never hardcoded without an authorized test build."
            }

            // SETTINGS
            bubbleVisibleSwitch.isChecked = state.settings.bubbleVisible
            val pct = (state.settings.menuOpacity * 100f).roundToInt().coerceIn(45, 100)
            opacityLabel.text = "Menu Opacity: $pct%"
            opacitySeekBar.progress = pct - 45
            sizeButtons.forEach { (size, btn) ->
                val selected = state.settings.menuSize == size
                btn.setTextColor(Color.parseColor(if (selected) "#0B1220" else "#E2E8F0"))
                btn.background = pillDrawable(
                    bgHex = if (selected) "#38BDF8" else "#1E293B",
                    cornerDp = 7
                )
            }

            // INFO
            infoBody.text = buildString {
                appendLine("App: EPHS Mod Menu v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                appendLine("Build Type: ${BuildConfig.BUILD_TYPE}")
                appendLine("Target Package: ${compat.targetPackage}")
                appendLine("Target Status: ${if (compat.targetInstalled) "Installed (${compat.targetVersionName ?: "unknown"})" else "Not installed"}")
                appendLine("Device: ${deviceReport.manufacturer} ${deviceReport.model}")
                appendLine("OS: ${deviceReport.osDisplayLabel}")
                append("Compatibility: ${compat.bridgeStatus.label} — ${compat.statusDetail}")
            }
        } finally {
            bindingState = false
        }
    }

    private fun sectionContainer(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    }

    private fun cardBlock(title: String, children: List<View>): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = pillDrawable("#111C30", strokeHex = "#1E293B", cornerDp = 10)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
            addView(TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.06f
                setPadding(0, 0, 0, dp(6))
            })
            children.forEach { addView(it) }
        }
    }

    private fun featureCard(title: String, badge: TextView, views: List<View>): LinearLayout {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
            addView(TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(badge)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            background = pillDrawable("#111C30", strokeHex = "#1E293B", cornerDp = 10)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
            addView(header)
            views.forEach { addView(it) }
        }
    }

    private fun badgeText(initial: String): TextView = TextView(context).apply {
        text = initial
        setTextColor(Color.parseColor("#F8FAFC"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(6), dp(2), dp(6), dp(2))
        background = pillDrawable("#7F1D1D", cornerDp = 6)
    }

    private fun bodyText(): TextView = TextView(context).apply {
        setTextColor(Color.parseColor("#CBD5E1"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun headerActionButton(
        label: String,
        bgHex: String,
        textHex: String,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.parseColor(textHex))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(8), dp(3), dp(8), dp(3))
        background = pillDrawable(bgHex, cornerDp = 7)
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(5)
        }
        setOnClickListener { onClick() }
    }

    private fun primaryButton(label: String, bgHex: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = pillDrawable(bgHex, cornerDp = 8)
            setOnClickListener { onClick() }
        }

    private fun pillDrawable(
        bgHex: String,
        strokeHex: String? = null,
        cornerDp: Int = 8
    ): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(cornerDp).toFloat()
        setColor(Color.parseColor(bgHex))
        if (strokeHex != null) {
            setStroke(dp(1), Color.parseColor(strokeHex))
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
