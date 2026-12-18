package com.screenlingo.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.screenlingo.app.data.AppPreferences
import com.screenlingo.app.data.OverlayStyle
import kotlin.math.max
import kotlin.math.roundToInt

data class TranslatedOverlayItem(
    val bounds: Rect,
    val translatedText: String,
    val backgroundColor: Int,
    val textColor: Int
)

class TranslationOverlayView(context: Context) : View(context) {
    private var items: List<TranslatedOverlayItem> = emptyList()
    private var sourceWidth: Int = 0
    private var sourceHeight: Int = 0
    private var overlayStyle: OverlayStyle = OverlayStyle.ADAPTIVE
    private var opacity: Float = 0.96f
    private var fontScale: Float = 1.0f
    private var centerAlignText: Boolean = false
    private var statusMessage: String? = null

    private var fadeAlpha: Float = 1f
    private var fadeAnimator: ValueAnimator? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    private val bannerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 17, 24, 39)
        style = Paint.Style.FILL
    }

    private val bannerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(13f)
    }

    private val cornerRadius = dp(6f)
    private val boxPadH = dp(4f)
    private val boxPadV = dp(2f)
    private val baseMinTextSize = sp(9.5f)
    private val baseMaxTextSize = sp(22f)

    fun updateTranslations(
        newItems: List<TranslatedOverlayItem>,
        bitmapWidth: Int,
        bitmapHeight: Int
    ) {
        items = newItems
        sourceWidth = bitmapWidth
        sourceHeight = bitmapHeight
        statusMessage = null
        fadeAnimator?.cancel()

        if (newItems.isNotEmpty()) {
            fadeAlpha = 0f
            fadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 160L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    fadeAlpha = anim.animatedValue as Float
                    postInvalidateOnAnimation()
                }
                start()
            }
        } else {
            fadeAlpha = 1f
            invalidate()
        }
    }

    fun clearOverlays() {
        fadeAnimator?.cancel()
        fadeAlpha = 1f
        if (items.isNotEmpty() || statusMessage != null) {
            items = emptyList()
            statusMessage = null
            invalidate()
        }
    }

    fun showStatusMessage(message: String?) {
        statusMessage = message
        invalidate()
    }

    fun applyStyle(
        style: OverlayStyle,
        newOpacity: Float,
        newFontScale: Float = fontScale,
        newCenterAlign: Boolean = centerAlignText
    ) {
        overlayStyle = style
        opacity = newOpacity.coerceIn(0.6f, 1.0f)
        fontScale = newFontScale.coerceIn(AppPreferences.MIN_FONT_SCALE, AppPreferences.MAX_FONT_SCALE)
        centerAlignText = newCenterAlign
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val scaleX = if (sourceWidth > 0 && width > 0) width.toFloat() / sourceWidth else 1f
        val scaleY = if (sourceHeight > 0 && height > 0) height.toFloat() / sourceHeight else 1f

        for (item in items) {
            drawItem(canvas, item, scaleX, scaleY)
        }

        statusMessage?.let { msg ->
            drawStatusBanner(canvas, msg)
        }
    }

    private fun drawItem(
        canvas: Canvas,
        item: TranslatedOverlayItem,
        scaleX: Float,
        scaleY: Float
    ) {
        val left = item.bounds.left * scaleX - boxPadH
        val top = item.bounds.top * scaleY - boxPadV
        val right = item.bounds.right * scaleX + boxPadH
        val bottom = item.bounds.bottom * scaleY + boxPadV

        val boxWidth = max(dp(24f), right - left)
        val boxHeight = max(dp(16f), bottom - top)
        val innerWidth = max(1, (boxWidth - boxPadH * 2).roundToInt())

        val fittedLayout = fitTextLayout(
            text = item.translatedText,
            maxWidth = innerWidth,
            targetHeight = (boxHeight - boxPadV * 2) * max(1f, fontScale)
        )

        val actualHeight = max(boxHeight, fittedLayout.height + boxPadV * 2)
        val rect = RectF(
            left.coerceAtLeast(0f),
            top.coerceAtLeast(0f),
            (left + boxWidth).coerceAtMost(width.toFloat()),
            (top + actualHeight).coerceAtMost(height.toFloat())
        )

        val baseAlpha = (opacity * 255).roundToInt().coerceIn(120, 255)
        val alpha = (baseAlpha * fadeAlpha).roundToInt().coerceIn(0, 255)
        val (fillColor, fgColor) = when (overlayStyle) {
            OverlayStyle.ADAPTIVE -> Pair(item.backgroundColor, item.textColor)
            OverlayStyle.HIGH_CONTRAST -> Pair(Color.rgb(17, 24, 39), Color.rgb(249, 250, 251))
        }

        bgPaint.color = Color.argb(
            alpha,
            Color.red(fillColor),
            Color.green(fillColor),
            Color.blue(fillColor)
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)

        borderPaint.color = Color.argb(
            (60 * fadeAlpha).roundToInt().coerceIn(0, 255),
            Color.red(fgColor),
            Color.green(fgColor),
            Color.blue(fgColor)
        )
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, borderPaint)

        val textAlpha = (255 * fadeAlpha).roundToInt().coerceIn(0, 255)
        fittedLayout.paint.color = Color.argb(
            textAlpha,
            Color.red(fgColor),
            Color.green(fgColor),
            Color.blue(fgColor)
        )

        canvas.save()
        val textY = rect.top + max(boxPadV, (rect.height() - fittedLayout.height) / 2f)
        canvas.translate(rect.left + boxPadH, textY)
        fittedLayout.draw(canvas)
        canvas.restore()
    }

    private fun fitTextLayout(
        text: String,
        maxWidth: Int,
        targetHeight: Float
    ): StaticLayout {
        var low = baseMinTextSize * fontScale
        var high = baseMaxTextSize * fontScale
        var bestLayout = buildLayout(text, maxWidth, low)

        while (high - low > 0.75f) {
            val mid = (low + high) / 2f
            val candidate = buildLayout(text, maxWidth, mid)
            if (candidate.height <= targetHeight) {
                bestLayout = candidate
                low = mid
            } else {
                high = mid
            }
        }
        return bestLayout
    }

    private fun buildLayout(text: String, maxWidth: Int, sizePx: Float): StaticLayout {
        val paint = TextPaint(textPaint).apply {
            textSize = sizePx
        }
        val alignment = if (centerAlignText) {
            Layout.Alignment.ALIGN_CENTER
        } else {
            Layout.Alignment.ALIGN_NORMAL
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(alignment)
            .setLineSpacing(0f, 1.05f)
            .setIncludePad(false)
            .build()
    }

    private fun drawStatusBanner(canvas: Canvas, msg: String) {
        val padH = dp(16f)
        val textW = bannerTextPaint.measureText(msg)
        val boxW = (textW + padH * 2).coerceAtMost(width - dp(32f))
        val left = (width - boxW) / 2f
        val top = dp(48f)
        val rect = RectF(left, top, left + boxW, top + dp(38f))
        canvas.drawRoundRect(rect, dp(19f), dp(19f), bannerBgPaint)
        val textX = left + (boxW - textW) / 2f
        val textY = top + (rect.height() - bannerTextPaint.descent() - bannerTextPaint.ascent()) / 2f
        canvas.drawText(msg, textX, textY, bannerTextPaint)
    }

    override fun onDetachedFromWindow() {
        fadeAnimator?.cancel()
        fadeAnimator = null
        super.onDetachedFromWindow()
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}
