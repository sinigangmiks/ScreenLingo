package com.screenlingo.app.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.screenlingo.app.translation.LanguageCatalog
import com.screenlingo.app.translation.OcrScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class DetectedTextBlock(
    val text: String,
    val bounds: Rect,
    val backgroundColor: Int,
    val textColor: Int
)

data class OcrOptions(
    val upscaleSmallRegions: Boolean = true,
    val upscaleFactor: Float = 1.5f,
    val boostContrast: Boolean = false,
    val enableLatinFallback: Boolean = true
)

class ScreenOcrProcessor {
    private val recognizers = mutableMapOf<OcrScript, TextRecognizer>()

    private fun getRecognizer(script: OcrScript): TextRecognizer {
        return recognizers.getOrPut(script) {
            when (script) {
                OcrScript.LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                OcrScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                OcrScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                OcrScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                OcrScript.DEVANAGARI -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            }
        }
    }

    suspend fun detectTextBlocks(
        bitmap: Bitmap,
        sourceLanguageCode: String
    ): List<DetectedTextBlock> = detectTextBlocks(bitmap, sourceLanguageCode, OcrOptions())

    suspend fun detectTextBlocks(
        bitmap: Bitmap,
        sourceLanguageCode: String,
        options: OcrOptions
    ): List<DetectedTextBlock> = withContext(Dispatchers.Default) {
        if (bitmap.width <= 0 || bitmap.height <= 0) return@withContext emptyList()

        val shouldUpscale = options.upscaleSmallRegions &&
            options.upscaleFactor > 1.0f &&
            (bitmap.width < SMALL_BITMAP_THRESHOLD || bitmap.height < SMALL_BITMAP_THRESHOLD)
        val scale = if (shouldUpscale) options.upscaleFactor else 1.0f

        val workingBitmap = preprocessBitmap(bitmap, scale, options.boostContrast)
        try {
            val primaryScript = LanguageCatalog.getScriptForLanguage(sourceLanguageCode)
            val image = InputImage.fromBitmap(workingBitmap, 0)

            var visionText = getRecognizer(primaryScript).process(image).await()
            var blocks = extractBlocks(visionText, bitmap, scale)

            // Multi-script fallback: if non-Latin script yields 0 valid blocks, try Latin recognizer
            if (blocks.isEmpty() && options.enableLatinFallback && primaryScript != OcrScript.LATIN) {
                visionText = getRecognizer(OcrScript.LATIN).process(image).await()
                blocks = extractBlocks(visionText, bitmap, scale)
            }

            sortReadingOrder(blocks)
        } finally {
            if (workingBitmap !== bitmap && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun preprocessBitmap(
        source: Bitmap,
        scale: Float,
        boostContrast: Boolean
    ): Bitmap {
        val targetWidth = if (scale != 1.0f) max(1, (source.width * scale).roundToInt()) else source.width
        val targetHeight = if (scale != 1.0f) max(1, (source.height * scale).roundToInt()) else source.height

        if (scale == 1.0f && !boostContrast) {
            return source
        }

        val scaled = if (scale != 1.0f) {
            Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        } else {
            source
        }

        if (!boostContrast) {
            return scaled
        }

        val contrasted = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(contrasted)
        val contrast = 1.35f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val matrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(scaled, 0f, 0f, paint)

        if (scaled !== source && !scaled.isRecycled) {
            scaled.recycle()
        }
        return contrasted
    }

    private fun extractBlocks(
        visionText: Text,
        originalBitmap: Bitmap,
        scale: Float
    ): List<DetectedTextBlock> {
        val blocks = mutableListOf<DetectedTextBlock>()
        for (block in visionText.textBlocks) {
            val rawBox = block.boundingBox ?: continue
            val text = block.text.trim()
            if (text.isEmpty() || isOnlyPunctuationOrNumbers(text)) continue

            val left = (rawBox.left / scale).roundToInt()
            val top = (rawBox.top / scale).roundToInt()
            val right = (rawBox.right / scale).roundToInt()
            val bottom = (rawBox.bottom / scale).roundToInt()

            val clamped = Rect(
                max(0, left),
                max(0, top),
                min(originalBitmap.width, right),
                min(originalBitmap.height, bottom)
            )
            if (clamped.width() < 16 || clamped.height() < 12) continue

            val bgColor = sampleBackgroundColor(originalBitmap, clamped)
            val fgColor = pickContrastingTextColor(bgColor)
            blocks.add(
                DetectedTextBlock(
                    text = text.replace("\n", " "),
                    bounds = clamped,
                    backgroundColor = bgColor,
                    textColor = fgColor
                )
            )
        }
        return blocks
    }

    /**
     * Sorts blocks in natural reading order (top-to-bottom rows, left-to-right within each row)
     * using vertical row clustering so slight baseline jitter does not scramble line order.
     */
    private fun sortReadingOrder(blocks: List<DetectedTextBlock>): List<DetectedTextBlock> {
        if (blocks.size <= 1) return blocks

        val sortedByTop = blocks.sortedWith(compareBy<DetectedTextBlock> { it.bounds.top }.thenBy { it.bounds.left })
        val rows = mutableListOf<MutableList<DetectedTextBlock>>()
        var currentRow = mutableListOf(sortedByTop.first())
        var rowTop = sortedByTop.first().bounds.top
        var rowBottom = sortedByTop.first().bounds.bottom

        for (i in 1 until sortedByTop.size) {
            val block = sortedByTop[i]
            val rowHeight = max(1, rowBottom - rowTop)
            val blockHeight = max(1, block.bounds.height())
            val overlap = min(rowBottom, block.bounds.bottom) - max(rowTop, block.bounds.top)
            val minHeight = min(rowHeight, blockHeight)

            if (overlap > 0 && overlap >= (minHeight * 0.35f)) {
                currentRow.add(block)
                rowTop = min(rowTop, block.bounds.top)
                rowBottom = max(rowBottom, block.bounds.bottom)
            } else {
                rows.add(currentRow)
                currentRow = mutableListOf(block)
                rowTop = block.bounds.top
                rowBottom = block.bounds.bottom
            }
        }
        rows.add(currentRow)

        return rows.flatMap { row -> row.sortedBy { it.bounds.left } }
    }

    private fun isOnlyPunctuationOrNumbers(text: String): Boolean {
        return text.none { it.isLetter() }
    }

    /**
     * Samples pixels along the outer perimeter of the text bounding box and computes
     * the median color of the dominant quantized color cluster (mode) to resist noise.
     */
    private fun sampleBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return Color.BLACK

        val pad = 3
        val left = max(0, rect.left - pad)
        val top = max(0, rect.top - pad)
        val right = min(w - 1, rect.right + pad)
        val bottom = min(h - 1, rect.bottom + pad)

        val steps = 8
        val pixels = ArrayList<Int>(steps * 4)

        for (i in 0 until steps) {
            val x = left + ((right - left) * i) / max(1, steps - 1)
            pixels.add(bitmap.getPixel(x, top))
            pixels.add(bitmap.getPixel(x, bottom))

            val y = top + ((bottom - top) * i) / max(1, steps - 1)
            pixels.add(bitmap.getPixel(left, y))
            pixels.add(bitmap.getPixel(right, y))
        }

        if (pixels.isEmpty()) return Color.BLACK

        // 12-bit color quantization (4 bits per channel) to find dominant background mode
        val buckets = HashMap<Int, MutableList<Int>>(pixels.size)
        for (pixel in pixels) {
            val key = ((Color.red(pixel) shr 4) shl 8) or
                ((Color.green(pixel) shr 4) shl 4) or
                (Color.blue(pixel) shr 4)
            buckets.getOrPut(key) { mutableListOf() }.add(pixel)
        }

        val dominantCluster = buckets.values.maxByOrNull { it.size }
        val sampleSet = if (dominantCluster != null && dominantCluster.size >= 3) dominantCluster else pixels

        val reds = IntArray(sampleSet.size)
        val greens = IntArray(sampleSet.size)
        val blues = IntArray(sampleSet.size)
        for (i in sampleSet.indices) {
            val p = sampleSet[i]
            reds[i] = Color.red(p)
            greens[i] = Color.green(p)
            blues[i] = Color.blue(p)
        }
        reds.sort()
        greens.sort()
        blues.sort()

        val mid = sampleSet.size / 2
        return Color.rgb(reds[mid], greens[mid], blues[mid])
    }

    /**
     * Selects dark or light foreground text using WCAG 2.1 relative luminance contrast ratio.
     */
    private fun pickContrastingTextColor(bgColor: Int): Int {
        val bgLum = relativeLuminance(bgColor)
        val darkText = Color.parseColor("#111827")
        val lightText = Color.parseColor("#F9FAFB")

        val darkContrast = contrastRatio(bgLum, relativeLuminance(darkText))
        val lightContrast = contrastRatio(bgLum, relativeLuminance(lightText))

        return if (darkContrast >= lightContrast) darkText else lightText
    }

    private fun relativeLuminance(color: Int): Double {
        fun linearize(channel: Int): Double {
            val c = channel / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        val r = linearize(Color.red(color))
        val g = linearize(Color.green(color))
        val b = linearize(Color.blue(color))
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(l1: Double, l2: Double): Double {
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun close() {
        recognizers.values.forEach { it.close() }
        recognizers.clear()
    }

    companion object {
        private const val SMALL_BITMAP_THRESHOLD = 1080
    }
}
