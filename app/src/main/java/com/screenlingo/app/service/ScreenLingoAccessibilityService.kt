package com.screenlingo.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.screenlingo.app.data.AppPreferences
import com.screenlingo.app.ocr.ScreenOcrProcessor
import com.screenlingo.app.overlay.FloatingControlView
import com.screenlingo.app.overlay.TranslatedOverlayItem
import com.screenlingo.app.overlay.TranslationOverlayView
import com.screenlingo.app.translation.OfflineTranslationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ScreenLingoAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: AppPreferences
    private val ocrProcessor = ScreenOcrProcessor()
    private val translationManager = OfflineTranslationManager.getInstance()

    private var overlayView: TranslationOverlayView? = null
    private var floatingView: FloatingControlView? = null
    private var floatingParams: WindowManager.LayoutParams? = null

    private var debounceJob: Job? = null
    private var captureJob: Job? = null
    private var isTranslating = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = AppPreferences.getInstance(this)

        attachOverlayViews()
        observeSettings()
    }

    private fun attachOverlayViews() {
        val overlay = TranslationOverlayView(this)
        val overlayParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(overlay, overlayParams)
        overlayView = overlay

        val pillParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 320
        }

        val pill = FloatingControlView(
            context = this,
            onTranslateNow = { triggerCapture(delayMs = 0L, force = true) },
            onTogglePause = {
                val nextPaused = !prefs.settings.value.isPaused
                prefs.setPaused(nextPaused)
                if (nextPaused) {
                    overlayView?.clearOverlays()
                } else {
                    triggerCapture(delayMs = 100L, force = true)
                }
            },
            onTogglePeekOriginal = {
                val nextHidden = !prefs.settings.value.isOverlayHidden
                prefs.setOverlayHidden(nextHidden)
                overlayView?.visibility = if (nextHidden) View.GONE else View.VISIBLE
            },
            onDragBy = { dx, dy ->
                val p = floatingParams ?: return@FloatingControlView
                p.x -= dx // Gravity.END means positive x moves left
                p.y += dy
                runCatching { windowManager.updateViewLayout(floatingView, p) }
            }
        )
        windowManager.addView(pill, pillParams)
        floatingView = pill
        floatingParams = pillParams
    }

    private fun observeSettings() {
        serviceScope.launch {
            prefs.settings.collectLatest { settings ->
                overlayView?.applyStyle(settings.overlayStyle, settings.overlayOpacity)
                overlayView?.visibility = if (settings.isOverlayHidden || settings.isPaused) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
                floatingView?.setState(
                    isTranslating = isTranslating,
                    isPaused = settings.isPaused,
                    isHidden = settings.isOverlayHidden
                )
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (pkg == packageName || pkg == "com.android.systemui") return

        val settings = prefs.settings.value
        if (!settings.autoTranslate || settings.isPaused || settings.isOverlayHidden) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                overlayView?.clearOverlays()
                triggerCapture(delayMs = 450L, force = false)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (!isTranslating) {
                    triggerCapture(delayMs = 750L, force = false)
                }
            }
        }
    }

    private fun triggerCapture(delayMs: Long, force: Boolean) {
        debounceJob?.cancel()
        debounceJob = serviceScope.launch {
            if (delayMs > 0L) delay(delayMs)
            val settings = prefs.settings.value
            if (!force && (settings.isPaused || settings.isOverlayHidden)) return@launch
            if (isTranslating) return@launch
            captureAndTranslate()
        }
    }

    private fun captureAndTranslate() {
        captureJob?.cancel()
        captureJob = serviceScope.launch {
            isTranslating = true
            updatePillState()

            val overlay = overlayView
            val pill = floatingView
            val wasOverlayVisible = overlay?.visibility == View.VISIBLE

            // Hide our own overlay and pill briefly so OCR only sees the underlying app
            overlay?.visibility = View.INVISIBLE
            pill?.visibility = View.INVISIBLE
            delay(55L)

            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        pill?.visibility = View.VISIBLE
                        if (wasOverlayVisible && !prefs.settings.value.isOverlayHidden) {
                            overlay?.visibility = View.VISIBLE
                        }

                        val hwBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                        val softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                        hwBitmap?.recycle()
                        hwBuffer.close()

                        if (softBitmap == null) {
                            finishTranslation()
                            return
                        }

                        serviceScope.launch {
                            try {
                                processBitmap(softBitmap)
                            } finally {
                                softBitmap.recycle()
                                finishTranslation()
                            }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        pill?.visibility = View.VISIBLE
                        if (wasOverlayVisible && !prefs.settings.value.isOverlayHidden) {
                            overlay?.visibility = View.VISIBLE
                        }
                        finishTranslation()
                    }
                }
            )
        }
    }

    private suspend fun processBitmap(bitmap: Bitmap) {
        val settings = prefs.settings.value
        val blocks = ocrProcessor.detectTextBlocks(bitmap, settings.sourceLanguage)
        if (blocks.isEmpty()) {
            withContext(Dispatchers.Main) {
                overlayView?.clearOverlays()
            }
            return
        }

        val ready = translationManager.isPairReadyOffline(
            settings.sourceLanguage,
            settings.targetLanguage
        )
        if (!ready) {
            withContext(Dispatchers.Main) {
                overlayView?.clearOverlays()
                overlayView?.showStatusMessage(
                    "Open ScreenLingo to download offline ${settings.sourceLanguage.uppercase()} model"
                )
            }
            return
        }

        val translationsResult = translationManager.translateBatch(
            texts = blocks.map { it.text },
            sourceLang = settings.sourceLanguage,
            targetLang = settings.targetLanguage
        )

        val translatedMap = translationsResult.getOrNull() ?: emptyMap()
        val items = blocks.mapNotNull { block ->
            val translated = translatedMap[block.text] ?: return@mapNotNull null
            if (translated.isBlank()) return@mapNotNull null
            TranslatedOverlayItem(
                bounds = block.bounds,
                translatedText = translated,
                backgroundColor = block.backgroundColor,
                textColor = block.textColor
            )
        }

        withContext(Dispatchers.Main) {
            if (!prefs.settings.value.isOverlayHidden && !prefs.settings.value.isPaused) {
                overlayView?.visibility = View.VISIBLE
                overlayView?.updateTranslations(items, bitmap.width, bitmap.height)
            }
        }
    }

    private fun finishTranslation() {
        isTranslating = false
        updatePillState()
    }

    private fun updatePillState() {
        val s = prefs.settings.value
        floatingView?.setState(
            isTranslating = isTranslating,
            isPaused = s.isPaused,
            isHidden = s.isOverlayHidden
        )
    }

    override fun onInterrupt() {
        overlayView?.clearOverlays()
    }

    override fun onDestroy() {
        isRunning = false
        debounceJob?.cancel()
        captureJob?.cancel()
        serviceScope.cancel()
        ocrProcessor.close()
        overlayView?.let { runCatching { windowManager.removeView(it) } }
        floatingView?.let { runCatching { windowManager.removeView(it) } }
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
