package com.ephs.overlay.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class FloatingBubble(
    context: Context,
    private val onDragStart: () -> Pair<Int, Int>,
    private val onDragMove: (newX: Int, newY: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val onTap: () -> Unit
) : FrameLayout(context) {

    private val labelView: TextView
    private val statusDot: TextView
    private val backgroundDrawable: GradientDrawable
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.coerceAtLeast(dp(6))

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var isDragging = false

    val bubbleSizePx: Int = dp(52)

    init {
        isClickable = true
        isFocusable = false
        contentDescription = "EPHS Mod Menu Bubble"

        backgroundDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E60F172A"))
            setStroke(dp(2), Color.parseColor("#38BDF8"))
        }
        background = backgroundDrawable
        elevation = dp(6).toFloat()

        labelView = TextView(context).apply {
            text = "EPHS"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.05f
        }

        statusDot = TextView(context).apply {
            val dotSize = dp(9)
            layoutParams = LayoutParams(dotSize, dotSize).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(5)
                marginEnd = dp(5)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#22C55E"))
                setStroke(dp(1), Color.parseColor("#0F172A"))
            }
        }

        addView(
            labelView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        addView(statusDot)

        setupTouchHandling()
    }

    fun setExpandedVisual(expanded: Boolean) {
        val strokeColor = if (expanded) "#22C55E" else "#38BDF8"
        backgroundDrawable.setStroke(dp(2), Color.parseColor(strokeColor))
    }

    fun applyOpacity(opacity: Float) {
        alpha = opacity.coerceIn(0.45f, 1.0f)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchHandling() {
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    val (x, y) = onDragStart()
                    startX = x
                    startY = y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        onDragMove(startX + dx, startY + dy)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        isDragging = false
                        onDragEnd()
                    } else {
                        performClick()
                        onTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        isDragging = false
                        onDragEnd()
                    }
                    true
                }
                else -> false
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
