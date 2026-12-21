package com.ephs.overlay.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import com.ephs.overlay.bridge.GameCompatibility
import com.ephs.overlay.menu.MenuSize
import com.ephs.overlay.menu.MenuTab
import com.ephs.overlay.menu.ModMenuRegistry
import com.ephs.overlay.menu.ModMenuSettings
import com.ephs.overlay.menu.ModMenuState
import com.ephs.overlay.modules.ModuleActionResult
import com.ephs.overlay.modules.SpeedPreset
import com.ephs.overlay.storage.OverlayStateStore
import com.ephs.overlay.storage.SettingsRepository
import com.ephs.overlay.utils.DeviceCompatibility
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OverlayController(
    private val context: Context,
    private val registry: ModMenuRegistry,
    private val serviceScope: CoroutineScope,
    private val onRequestStop: () -> Unit,
    private val onRequestRestart: () -> Unit
) {
    private var windowManager: WindowManager? =
        context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var rootView: LinearLayout? = null
    private var bubbleView: FloatingBubble? = null
    private var menuView: FloatingMenuView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded = false

    private val deviceReport = DeviceCompatibility.inspectDevice()

    fun isAttached(): Boolean = rootView != null

    fun attach(restoreExpanded: Boolean = false): Boolean {
        val wm = windowManager ?: return false
        if (rootView != null) {
            setExpanded(restoreExpanded)
            renderCurrentState()
            reclampAndUpdate()
            return true
        }

        val settings = SettingsRepository.load(context)
        val bounds = currentUsableBounds()

        val bubble = FloatingBubble(
            context = context,
            onDragStart = {
                val lp = layoutParams
                (lp?.x ?: bounds.left) to (lp?.y ?: bounds.top)
            },
            onDragMove = { newX, newY ->
                moveTo(newX, newY, persist = false)
            },
            onDragEnd = {
                val lp = layoutParams ?: return@FloatingBubble
                SettingsRepository.saveBubblePosition(context, lp.x, lp.y)
            },
            onTap = {
                setExpanded(!isExpanded)
            }
        )

        val initialPos = if (settings.hasSavedBubblePosition) {
            OverlayBounds.clampPosition(
                x = settings.bubbleX,
                y = settings.bubbleY,
                viewWidth = bubble.bubbleSizePx,
                viewHeight = bubble.bubbleSizePx,
                bounds = bounds,
                marginPx = dp(8)
            )
        } else {
            OverlayBounds.defaultBubblePosition(
                bounds = bounds,
                bubbleSizePx = bubble.bubbleSizePx,
                marginPx = dp(12)
            )
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialPos.x
            y = initialPos.y
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val menu = FloatingMenuView(
            context = context,
            deviceReport = deviceReport,
            callbacks = object : FloatingMenuCallbacks {
                override fun onSelectTab(tab: MenuTab) {
                    OverlayStateStore.setActiveTab(tab)
                    renderCurrentState()
                    reclampAndUpdate()
                }

                override fun onMinimize() {
                    setExpanded(false)
                }

                override fun onStopService() {
                    onRequestStop()
                }

                override fun onLaunchTargetGame() {
                    launchTargetGame()
                }

                override fun onRefreshCompatibility() {
                    serviceScope.launch {
                        withContext(Dispatchers.IO) { registry.refreshCompatibility() }
                        menuView?.showFeedback("Compatibility & bridge status refreshed.")
                        renderCurrentState()
                    }
                }

                override fun onToggleOneHitDamage(enabled: Boolean) {
                    serviceScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            registry.setOneHitDamage(enabled)
                        }
                        when (result) {
                            is ModuleActionResult.Applied -> menuView?.showFeedback(result.message)
                            is ModuleActionResult.Unavailable -> menuView?.showFeedback(result.reason)
                            is ModuleActionResult.Failed -> menuView?.showFeedback("Error: ${result.reason}")
                        }
                        renderCurrentState()
                    }
                }

                override fun onSelectDamageMode(mode: com.ephs.overlay.modules.DamageMode) {
                    serviceScope.launch {
                        val current = registry.oneHitState.value.config
                        val nextConfig = current.copy(mode = mode, customValue = mode.defaultValue)
                        val result = withContext(Dispatchers.IO) {
                            registry.updateOneHitConfig(nextConfig)
                        }
                        when (result) {
                            is ModuleActionResult.Applied -> menuView?.showFeedback(result.message)
                            is ModuleActionResult.Unavailable -> menuView?.showFeedback(result.reason)
                            is ModuleActionResult.Failed -> menuView?.showFeedback("Error: ${result.reason}")
                        }
                        renderCurrentState()
                    }
                }

                override fun onTestOneHitDamage() {
                    serviceScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            registry.runOneHitSelfTest()
                        }
                        when (result) {
                            is ModuleActionResult.Applied -> menuView?.showFeedback(result.message)
                            is ModuleActionResult.Unavailable -> menuView?.showFeedback(result.reason)
                            is ModuleActionResult.Failed -> menuView?.showFeedback("Error: ${result.reason}")
                        }
                        renderCurrentState()
                    }
                }

                override fun onSelectSpeedPreset(preset: SpeedPreset) {
                    serviceScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            registry.selectSpeedPreset(preset)
                        }
                        when (result) {
                            is ModuleActionResult.Applied -> menuView?.showFeedback(result.message)
                            is ModuleActionResult.Unavailable -> menuView?.showFeedback(result.reason)
                            is ModuleActionResult.Failed -> menuView?.showFeedback("Error: ${result.reason}")
                        }
                        renderCurrentState()
                    }
                }

                override fun onResetGameSpeed() {
                    serviceScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            registry.resetGameSpeed()
                        }
                        when (result) {
                            is ModuleActionResult.Applied -> menuView?.showFeedback(result.message)
                            is ModuleActionResult.Unavailable -> menuView?.showFeedback(result.reason)
                            is ModuleActionResult.Failed -> menuView?.showFeedback("Error: ${result.reason}")
                        }
                        renderCurrentState()
                    }
                }

                override fun onSyncLiveState() {
                    serviceScope.launch {
                        withContext(Dispatchers.IO) { registry.syncLiveState() }
                        menuView?.showFeedback("Synchronized live state with bridge.")
                        renderCurrentState()
                    }
                }

                override fun onToggleBubbleVisible(visible: Boolean) {
                    SettingsRepository.setBubbleVisible(context, visible)
                    if (!visible) {
                        menuView?.showFeedback(
                            "Bubble hidden. Use the notification 'Open Menu' button to reopen."
                        )
                    } else {
                        menuView?.showFeedback(null)
                    }
                    renderCurrentState()
                    reclampAndUpdate()
                }

                override fun onChangeMenuOpacity(opacity: Float) {
                    SettingsRepository.setMenuOpacity(context, opacity)
                    applyAppearance(SettingsRepository.settings.value)
                }

                override fun onSelectMenuSize(size: MenuSize) {
                    SettingsRepository.setMenuSize(context, size)
                    applyAppearance(SettingsRepository.settings.value)
                    renderCurrentState()
                    reclampAndUpdate()
                }

                override fun onResetBubblePosition() {
                    resetPosition()
                    menuView?.showFeedback("Floating position reset.")
                }

                override fun onRestartOverlayService() {
                    onRequestRestart()
                }

                override fun onOpenDiagnostics() {
                    val intent = Intent(context, com.ephs.overlay.ui.DiagnosticsActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                        .onFailure { menuView?.showFeedback("Unable to open diagnostics: ${it.message}") }
                }
            }
        ).apply {
            visibility = if (restoreExpanded) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                dp(settings.menuSize.widthDp),
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(bubble, LinearLayout.LayoutParams(bubble.bubbleSizePx, bubble.bubbleSizePx))
            addView(menu)
        }

        return try {
            wm.addView(root, params)
            rootView = root
            bubbleView = bubble
            menuView = menu
            layoutParams = params
            isExpanded = restoreExpanded
            applyAppearance(settings)
            renderCurrentState()
            root.post { reclampAndUpdate() }
            true
        } catch (se: SecurityException) {
            OverlayStateStore.recordError(
                context,
                "Overlay permission denied or revoked: ${se.message ?: "SecurityException"}"
            )
            detach()
            false
        } catch (bte: WindowManager.BadTokenException) {
            OverlayStateStore.recordError(
                context,
                "Overlay window token rejected: ${bte.message ?: "BadTokenException"}"
            )
            detach()
            false
        } catch (t: Throwable) {
            OverlayStateStore.recordError(context, t.message ?: t.javaClass.simpleName)
            detach()
            false
        }
    }

    fun setExpanded(expanded: Boolean) {
        val menu = menuView ?: return
        val bubble = bubbleView ?: return
        isExpanded = expanded
        menu.visibility = if (expanded) View.VISIBLE else View.GONE
        bubble.setExpandedVisual(expanded)
        updateBubbleVisibility(SettingsRepository.settings.value)
        OverlayStateStore.setExpanded(context, expanded)
        SettingsRepository.setLastExpanded(context, expanded)
        rootView?.post { reclampAndUpdate() }
    }

    fun resetPosition() {
        SettingsRepository.resetBubblePosition(context)
        val bubble = bubbleView ?: return
        val bounds = currentUsableBounds()
        val pos = OverlayBounds.defaultBubblePosition(
            bounds = bounds,
            bubbleSizePx = bubble.bubbleSizePx,
            marginPx = dp(12)
        )
        moveTo(pos.x, pos.y, persist = true)
    }

    fun applySettingsUpdate(settings: ModMenuSettings) {
        applyAppearance(settings)
        menuView?.syncExternalSettings(settings)
        reclampAndUpdate()
    }

    fun renderCurrentState() {
        val menu = menuView ?: return
        val settings = SettingsRepository.settings.value
        updateBubbleVisibility(settings)
        menu.render(
            ModMenuState(
                overlayState = OverlayStateStore.state.value,
                settings = settings,
                compatibility = registry.compatibility.value,
                oneHitDamage = registry.oneHitState.value,
                gameSpeed = registry.gameSpeedState.value
            )
        )
    }

    fun reclampAndUpdate() {
        val root = rootView ?: return
        if (!root.isAttachedToWindow) return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        clampParams(root, params)
        runCatching { wm.updateViewLayout(root, params) }
    }

    private fun moveTo(x: Int, y: Int, persist: Boolean) {
        val root = rootView ?: return
        if (!root.isAttachedToWindow) return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        params.x = x
        params.y = y
        clampParams(root, params)
        runCatching { wm.updateViewLayout(root, params) }
        if (persist) {
            SettingsRepository.saveBubblePosition(context, params.x, params.y)
        }
    }

    private fun applyAppearance(settings: ModMenuSettings) {
        val bubble = bubbleView
        val menu = menuView
        bubble?.applyOpacity(settings.menuOpacity)
        updateBubbleVisibility(settings)
        if (menu != null) {
            menu.alpha = settings.menuOpacity
            val lp = (menu.layoutParams as? LinearLayout.LayoutParams)
                ?: LinearLayout.LayoutParams(
                    dp(settings.menuSize.widthDp),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            lp.width = dp(settings.menuSize.widthDp)
            lp.topMargin = dp(8)
            menu.layoutParams = lp
        }
    }

    private fun updateBubbleVisibility(settings: ModMenuSettings) {
        val bubble = bubbleView ?: return
        // Keep bubble visible when settings request it; if user hides bubble while menu
        // is collapsed, the notification "Open Menu" action can still reopen the menu.
        bubble.visibility = if (settings.bubbleVisible) View.VISIBLE else View.GONE
    }

    private fun launchTargetGame() {
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(GameCompatibility.TARGET_PACKAGE)
        if (launchIntent == null) {
            menuView?.showFeedback("Oopsie Croco is not installed.")
            return
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(launchIntent) }
            .onFailure { menuView?.showFeedback("Unable to launch target: ${it.message}") }
    }

    private fun clampParams(root: LinearLayout, params: WindowManager.LayoutParams) {
        val bounds = currentUsableBounds()
        val widthSpec = View.MeasureSpec.makeMeasureSpec(bounds.width, View.MeasureSpec.AT_MOST)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(bounds.height, View.MeasureSpec.AT_MOST)
        root.measure(widthSpec, heightSpec)

        val settings = SettingsRepository.settings.value
        val bubbleSize = bubbleView?.bubbleSizePx ?: dp(52)
        val targetWidth = if (isExpanded) {
            maxOf(root.measuredWidth, dp(settings.menuSize.widthDp))
        } else {
            maxOf(root.measuredWidth, bubbleSize)
        }
        val targetHeight = if (isExpanded) {
            maxOf(root.measuredHeight, dp(240))
        } else {
            maxOf(root.measuredHeight, bubbleSize)
        }

        val clamped = OverlayBounds.clampPosition(
            x = params.x,
            y = params.y,
            viewWidth = targetWidth,
            viewHeight = targetHeight,
            bounds = bounds,
            marginPx = dp(8)
        )
        params.x = clamped.x
        params.y = clamped.y
    }

    private fun currentUsableBounds(): ScreenBounds {
        val wm = windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val metrics = wm.currentWindowMetrics
            val rect = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            return ScreenBounds(
                left = rect.left + insets.left,
                top = rect.top + insets.top,
                right = rect.right - insets.right,
                bottom = rect.bottom - insets.bottom
            )
        }
        val dm = context.resources.displayMetrics
        return ScreenBounds(0, 0, dm.widthPixels, dm.heightPixels)
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    fun detach() {
        val wm = windowManager
        val root = rootView
        if (wm != null && root != null) {
            runCatching { wm.removeViewImmediate(root) }
        }
        rootView = null
        bubbleView = null
        menuView = null
        layoutParams = null
        isExpanded = false
    }
}
