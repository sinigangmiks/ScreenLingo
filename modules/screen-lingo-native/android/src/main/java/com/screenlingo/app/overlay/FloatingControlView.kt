package com.screenlingo.app.overlay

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
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class FloatingControlView(
    context: Context,
    private val onTranslateNow: () -> Unit,
    private val onTogglePause: () -> Unit,
    private val onTogglePeekOriginal: () -> Unit,
    private val onToggleCenterAlign: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val onCollapsedChanged: (collapsed: Boolean) -> Unit = {}
) : FrameLayout(context) {

    private val expandedContainer: LinearLayout
    private val collapsedHandle: TextView

    private val translateBtn: ImageButton
    private val pauseBtn: ImageButton
    private val peekBtn: ImageButton
    private val alignBtn: ImageButton
    private val collapseBtn: TextView
    private val progressBar: ProgressBar

    private var isCollapsed = false
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        expandedContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = dp(6)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.argb(232, 17, 24, 39))
                setStroke(dp(1), Color.argb(80, 255, 255, 255))
            }
            elevation = dp(8).toFloat()
        }

        translateBtn = createIconButton(android.R.drawable.ic_popup_sync, "Translate screen") {
            onTranslateNow()
        }
        progressBar = ProgressBar(context).apply {
            visibility = GONE
            val size = dp(26)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        }
        pauseBtn = createIconButton(android.R.drawable.ic_media_pause, "Pause/Resume auto-translate") {
            onTogglePause()
        }
        peekBtn = createIconButton(android.R.drawable.ic_menu_view, "Peek original text") {
            onTogglePeekOriginal()
        }
        alignBtn = createIconButton(android.R.drawable.ic_menu_sort_by_size, "Toggle bubble center align") {
            onToggleCenterAlign()
        }
        collapseBtn = TextView(context).apply {
            text = "—"
            setTextColor(Color.argb(180, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            contentDescription = "Collapse floating controls"
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(22)).apply {
                topMargin = dp(2)
            }
            setOnClickListener { setCollapsed(true) }
        }

        expandedContainer.addView(translateBtn)
        expandedContainer.addView(progressBar)
        expandedContainer.addView(pauseBtn)
        expandedContainer.addView(peekBtn)
        expandedContainer.addView(alignBtn)
        expandedContainer.addView(collapseBtn)

        collapsedHandle = TextView(context).apply {
            text = "SL"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            contentDescription = "Expand ScreenLingo controls"
            visibility = GONE
            alpha = 0.85f
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(220, 17, 24, 39))
                setStroke(dp(1), Color.argb(110, 96, 165, 250))
            }
            elevation = dp(6).toFloat()
            layoutParams = LayoutParams(dp(32), dp(48))
            setOnClickListener { setCollapsed(false) }
        }

        addView(expandedContainer)
        addView(collapsedHandle)
    }

    fun setCollapsed(collapsed: Boolean) {
        if (isCollapsed == collapsed) return
        isCollapsed = collapsed
        expandedContainer.visibility = if (collapsed) GONE else VISIBLE
        collapsedHandle.visibility = if (collapsed) VISIBLE else GONE
        post { onCollapsedChanged(collapsed) }
    }

    fun setState(
        isTranslating: Boolean,
        isPaused: Boolean,
        isHidden: Boolean,
        isCenterAligned: Boolean = false
    ) {
        translateBtn.visibility = if (isTranslating) GONE else VISIBLE
        progressBar.visibility = if (isTranslating) VISIBLE else GONE

        pauseBtn.setImageResource(
            if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        )
        pauseBtn.setColorFilter(
            if (isPaused) Color.parseColor("#FBBF24") else Color.parseColor("#34D399")
        )
        peekBtn.setColorFilter(
            if (isHidden) Color.parseColor("#F87171") else Color.WHITE
        )
        alignBtn.setColorFilter(
            if (isCenterAligned) Color.parseColor("#60A5FA") else Color.WHITE
        )
        collapsedHandle.setTextColor(
            if (isPaused) Color.parseColor("#FBBF24") else Color.WHITE
        )
    }

    private fun createIconButton(resId: Int, desc: String, onClick: () -> Unit): ImageButton {
        val size = dp(38)
        return ImageButton(context).apply {
            setImageResource(resId)
            contentDescription = desc
            setColorFilter(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(36, 255, 255, 255))
            }
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                topMargin = dp(3)
                bottomMargin = dp(3)
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                isDragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - lastRawX
                val dy = ev.rawY - lastRawY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    isDragging = true
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - lastRawX).toInt()
                val dy = (event.rawY - lastRawY).toInt()
                if (dx != 0 || dy != 0) {
                    onDragBy(dx, dy)
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    onDragEnd()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}
