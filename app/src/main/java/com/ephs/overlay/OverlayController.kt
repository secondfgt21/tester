package com.ephs.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class OverlayController(
    private val context: Context,
    private val onRequestStop: () -> Unit
) {
    private var windowManager: WindowManager? =
        context.applicationContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private var rootView: LinearLayout? = null
    private var panelView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded = false

    @SuppressLint("ClickableViewAccessibility")
    fun attach(restoreExpanded: Boolean = false): Boolean {
        val wm = windowManager ?: return false
        if (rootView != null) {
            setExpanded(restoreExpanded)
            reclampAndUpdate()
            return true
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
            x = dp(16)
            y = dp(120)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val bubble = TextView(context).apply {
            text = "EPHS"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            val size = dp(48)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#D91E293B"))
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (restoreExpanded) View.VISIBLE else View.GONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                dp(240),
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#EB0F172A"))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
        }

        val header = TextView(context).apply {
            text = "EPHS Overlay (v0.2.2)"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, dp(6))
        }

        val info = TextView(context).apply {
            text = "Overlay active (no memory/speed hooks)"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, dp(10))
        }

        val collapseBtn = Button(context).apply {
            text = "Collapse"
            isAllCaps = false
            setOnClickListener { setExpanded(false) }
        }

        val stopBtn = Button(context).apply {
            text = "Stop Overlay"
            isAllCaps = false
            setOnClickListener { onRequestStop() }
        }

        panel.addView(header)
        panel.addView(info)
        panel.addView(collapseBtn)
        panel.addView(stopBtn)

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        val touchSlop = dp(6)

        bubble.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        params.x = startX + dx
                        params.y = startY + dy
                        clampParams(root, panel, params)
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        setExpanded(!isExpanded)
                    }
                    true
                }
                else -> false
            }
        }

        root.addView(bubble)
        root.addView(panel)

        return try {
            wm.addView(root, params)
            rootView = root
            panelView = panel
            layoutParams = params
            isExpanded = restoreExpanded
            OverlayStateStore.update(context) {
                it.copy(isRunning = true, isExpanded = restoreExpanded, lastError = null)
            }
            root.post { reclampAndUpdate() }
            true
        } catch (t: Throwable) {
            OverlayStateStore.update(context) {
                it.copy(isRunning = false, lastError = t.message ?: t.javaClass.simpleName)
            }
            detach()
            false
        }
    }

    fun setExpanded(expanded: Boolean) {
        val panel = panelView ?: return
        val root = rootView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return

        isExpanded = expanded
        panel.visibility = if (expanded) View.VISIBLE else View.GONE
        OverlayStateStore.update(context) { it.copy(isExpanded = expanded) }

        root.post {
            clampParams(root, panel, params)
            runCatching { wm.updateViewLayout(root, params) }
        }
    }

    fun reclampAndUpdate() {
        val root = rootView ?: return
        val panel = panelView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        clampParams(root, panel, params)
        runCatching { wm.updateViewLayout(root, params) }
    }

    private fun clampParams(
        root: LinearLayout,
        panel: LinearLayout,
        params: WindowManager.LayoutParams
    ) {
        val bounds = currentWindowBounds()
        val widthSpec = View.MeasureSpec.makeMeasureSpec(bounds.width(), View.MeasureSpec.AT_MOST)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(bounds.height(), View.MeasureSpec.AT_MOST)
        root.measure(widthSpec, heightSpec)

        val targetWidth = if (isExpanded) {
            maxOf(root.measuredWidth, panel.measuredWidth, dp(240))
        } else {
            maxOf(root.measuredWidth, dp(48))
        }
        val targetHeight = if (isExpanded) {
            maxOf(root.measuredHeight, dp(220))
        } else {
            maxOf(root.measuredHeight, dp(48))
        }

        val clamped = OverlayBounds.clampExpandedPanel(
            x = params.x,
            y = params.y,
            panelWidth = targetWidth,
            panelHeight = targetHeight,
            bounds = bounds,
            marginPx = dp(8)
        )
        params.x = clamped.x
        params.y = clamped.y
    }

    private fun currentWindowBounds(): Rect {
        val wm = windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            return Rect(wm.currentWindowMetrics.bounds)
        }
        val dm = context.resources.displayMetrics
        return Rect(0, 0, dm.widthPixels, dm.heightPixels)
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
        panelView = null
        layoutParams = null
        windowManager = null
        isExpanded = false
    }
}
