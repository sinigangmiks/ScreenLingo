package com.screenlingo.app.service

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import com.screenlingo.app.data.AppPreferences
import com.screenlingo.app.data.CaptureMode
import com.screenlingo.app.ocr.DetectedTextBlock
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
import kotlin.math.max
import kotlin.math.min

class ScreenLingoAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: AppPreferences
    private val ocrProcessor = ScreenOcrProcessor()
    private val translationManager = OfflineTranslationManager.getInstance()

    private var overlayView: TranslationOverlayView? = null
    private var floatingView: FloatingControlView? = null
    private var floatingParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null

    private var debounceJob: Job? = null
    private var captureJob: Job? = null
    private var isTranslating = false
    private var lastPrewarmedPair: Pair<String, String>? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = AppPreferences.getInstance(this)
        translationManager.initialize(this)

        attachOverlayViews()
        observeSettings()

        val initial = prefs.settings.value
        prewarmPair(initial.sourceLanguage, initial.targetLanguage)
    }

    private fun prewarmPair(sourceLang: String, targetLang: String) {
        val pair = sourceLang to targetLang
        if (lastPrewarmedPair == pair) return
        lastPrewarmedPair = pair
        serviceScope.launch {
            runCatching { translationManager.prewarm(sourceLang, targetLang) }
        }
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

        val screenWidth = resources.displayMetrics.widthPixels
        val pillParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - dp(58)).coerceAtLeast(0)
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
            onToggleCenterAlign = {
                val nextAlign = !prefs.settings.value.centerAlignText
                prefs.setCenterAlignText(nextAlign)
            },
            onDragBy = { dx, dy ->
                val p = floatingParams ?: return@FloatingControlView
                snapAnimator?.cancel()
                val metrics = resources.displayMetrics
                val viewW = floatingView?.width?.takeIf { it > 0 } ?: dp(50)
                val viewH = floatingView?.height?.takeIf { it > 0 } ?: dp(180)
                p.x = (p.x + dx).coerceIn(0, (metrics.widthPixels - viewW).coerceAtLeast(0))
                p.y = (p.y + dy).coerceIn(0, (metrics.heightPixels - viewH).coerceAtLeast(0))
                runCatching { windowManager.updateViewLayout(floatingView, p) }
            },
            onDragEnd = { snapPillToEdge() },
            onCollapsedChanged = { snapPillToEdge() }
        )
        windowManager.addView(pill, pillParams)
        floatingView = pill
        floatingParams = pillParams
    }

    private fun snapPillToEdge() {
        val pill = floatingView ?: return
        val p = floatingParams ?: return
        val screenWidth = resources.displayMetrics.widthPixels
        val viewWidth = pill.width.takeIf { it > 0 } ?: dp(50)
        val margin = dp(8)
        val targetX = if (p.x + viewWidth / 2 < screenWidth / 2) {
            margin
        } else {
            (screenWidth - viewWidth - margin).coerceAtLeast(margin)
        }
        val startX = p.x
        if (startX == targetX) return

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                p.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(pill, p) }
            }
            start()
        }
    }

    private fun observeSettings() {
        serviceScope.launch {
            prefs.settings.collectLatest { settings ->
                overlayView?.applyStyle(
                    style = settings.overlayStyle,
                    newOpacity = settings.overlayOpacity,
                    newFontScale = settings.fontScale,
                    newCenterAlign = settings.centerAlignText
                )
                overlayView?.visibility = if (settings.isOverlayHidden || settings.isPaused) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
                floatingView?.setState(
                    isTranslating = isTranslating,
                    isPaused = settings.isPaused,
                    isHidden = settings.isOverlayHidden,
                    isCenterAligned = settings.centerAlignText
                )
                prewarmPair(settings.sourceLanguage, settings.targetLanguage)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return

        val settings = prefs.settings.value
        if (settings.excludedPackages.contains(pkg)) {
            overlayView?.clearOverlays()
            return
        }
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
            captureAndTranslate(force)
        }
    }

    private fun captureAndTranslate(force: Boolean) {
        val settings = prefs.settings.value
        val activePkg = rootInActiveWindow?.packageName?.toString()
        if (!force && activePkg != null && settings.excludedPackages.contains(activePkg)) {
            overlayView?.clearOverlays()
            return
        }

        captureJob?.cancel()
        captureJob = serviceScope.launch {
            isTranslating = true
            updatePillState()

            when (settings.captureMode) {
                CaptureMode.NATIVE_TREE -> {
                    try {
                        val nativeBlocks = extractNativeTreeBlocks()
                        if (nativeBlocks.isEmpty()) {
                            overlayView?.clearOverlays()
                        } else {
                            val metrics = resources.displayMetrics
                            translateAndDisplay(
                                blocks = nativeBlocks,
                                sourceWidth = overlayView?.width?.takeIf { it > 0 } ?: metrics.widthPixels,
                                sourceHeight = overlayView?.height?.takeIf { it > 0 } ?: metrics.heightPixels
                            )
                        }
                    } finally {
                        finishTranslation()
                    }
                }
                CaptureMode.HYBRID -> {
                    val nativeBlocks = extractNativeTreeBlocks()
                    val hasRichTree = nativeBlocks.size >= 2 || nativeBlocks.sumOf { it.text.length } >= 6
                    if (hasRichTree) {
                        try {
                            val metrics = resources.displayMetrics
                            translateAndDisplay(
                                blocks = nativeBlocks,
                                sourceWidth = overlayView?.width?.takeIf { it > 0 } ?: metrics.widthPixels,
                                sourceHeight = overlayView?.height?.takeIf { it > 0 } ?: metrics.heightPixels
                            )
                        } finally {
                            finishTranslation()
                        }
                    } else {
                        performScreenshotOcr()
                    }
                }
                CaptureMode.OCR_ONLY -> {
                    performScreenshotOcr()
                }
            }
        }
    }

    private suspend fun performScreenshotOcr() {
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

    private suspend fun extractNativeTreeBlocks(): List<DetectedTextBlock> = withContext(Dispatchers.Default) {
        val root = rootInActiveWindow ?: return@withContext emptyList()
        val rootPkg = root.packageName?.toString()
        val excluded = prefs.settings.value.excludedPackages
        if (rootPkg == packageName || rootPkg == "com.android.systemui" || (rootPkg != null && excluded.contains(rootPkg))) {
            return@withContext emptyList()
        }

        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels
        val results = mutableListOf<DetectedTextBlock>()
        val seenKeys = HashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)

        val defaultBg = Color.rgb(24, 32, 48)
        val defaultFg = Color.rgb(249, 250, 251)
        var visited = 0

        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            if (!node.isVisibleToUser) continue

            val rawText = node.text?.toString()?.trim()
            if (!rawText.isNullOrEmpty() && rawText.any { it.isLetter() }) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val clamped = Rect(
                    max(0, bounds.left),
                    max(0, bounds.top),
                    min(screenW, bounds.right),
                    min(screenH, bounds.bottom)
                )
                if (clamped.width() >= 16 && clamped.height() >= 12) {
                    val cleanText = rawText.replace("\n", " ")
                    val key = "$cleanText|${clamped.left},${clamped.top},${clamped.right},${clamped.bottom}"
                    if (seenKeys.add(key)) {
                        results.add(
                            DetectedTextBlock(
                                text = cleanText,
                                bounds = clamped,
                                backgroundColor = defaultBg,
                                textColor = defaultFg
                            )
                        )
                    }
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }

        results.sortedWith(compareBy({ it.bounds.top / 24 }, { it.bounds.left }))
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
        translateAndDisplay(blocks, bitmap.width, bitmap.height)
    }

    private suspend fun translateAndDisplay(
        blocks: List<DetectedTextBlock>,
        sourceWidth: Int,
        sourceHeight: Int
    ) {
        val settings = prefs.settings.value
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
        val historyPairs = mutableListOf<Pair<String, String>>()
        val items = blocks.mapNotNull { block ->
            val translated = translatedMap[block.text] ?: return@mapNotNull null
            if (translated.isBlank()) return@mapNotNull null
            historyPairs.add(block.text to translated)
            TranslatedOverlayItem(
                bounds = block.bounds,
                translatedText = translated,
                backgroundColor = block.backgroundColor,
                textColor = block.textColor
            )
        }

        if (historyPairs.isNotEmpty()) {
            prefs.addTranslationHistoryBatch(
                pairs = historyPairs,
                sourceLanguage = settings.sourceLanguage,
                targetLanguage = settings.targetLanguage
            )
        }

        withContext(Dispatchers.Main) {
            if (!prefs.settings.value.isOverlayHidden && !prefs.settings.value.isPaused) {
                overlayView?.visibility = View.VISIBLE
                overlayView?.updateTranslations(items, sourceWidth, sourceHeight)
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
            isHidden = s.isOverlayHidden,
            isCenterAligned = s.centerAlignText
        )
    }

    override fun onInterrupt() {
        overlayView?.clearOverlays()
    }

    override fun onDestroy() {
        isRunning = false
        snapAnimator?.cancel()
        debounceJob?.cancel()
        captureJob?.cancel()
        serviceScope.cancel()
        ocrProcessor.close()
        overlayView?.let { runCatching { windowManager.removeView(it) } }
        floatingView?.let { runCatching { windowManager.removeView(it) } }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
