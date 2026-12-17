package com.screenlingo.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import kotlin.math.abs

@SuppressLint("ViewConstructor")
class FloatingControlView(
    context: Context,
    private val onTranslateNow: () -> Unit,
    private val onTogglePause: () -> Unit,
    private val onTogglePeekOriginal: () -> Unit,
    private val onDragBy: (dx: Int, dy: Int) -> Unit
) : LinearLayout(context) {

    private val translateBtn: ImageButton
    private val pauseBtn: ImageButton
    private val peekBtn: ImageButton
    private val progressBar: ProgressBar

    private var lastRawX = 0f
    private var lastRawY = 0f
    private var isDragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val pad = dp(6)
        setPadding(pad, pad, pad, pad)

        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(Color.argb(230, 17, 24, 39))
            setStroke(dp(1), Color.argb(80, 255, 255, 255))
        }
        elevation = dp(8).toFloat()

        translateBtn = createIconButton(android.R.drawable.ic_popup_sync, "Translate screen") {
            onTranslateNow()
        }
        progressBar = ProgressBar(context).apply {
            visibility = GONE
            val size = dp(26)
            layoutParams = LayoutParams(size, size).apply {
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

        addView(translateBtn)
        addView(progressBar)
        addView(pauseBtn)
        addView(peekBtn)
    }

    fun setState(isTranslating: Boolean, isPaused: Boolean, isHidden: Boolean) {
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
            layoutParams = LayoutParams(size, size).apply {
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
                isDragging = false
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
