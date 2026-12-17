package com.screenlingo.app.ocr

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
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

data class DetectedTextBlock(
    val text: String,
    val bounds: Rect,
    val backgroundColor: Int,
    val textColor: Int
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
    ): List<DetectedTextBlock> = withContext(Dispatchers.Default) {
        val script = LanguageCatalog.getScriptForLanguage(sourceLanguageCode)
        val recognizer = getRecognizer(script)
        val image = InputImage.fromBitmap(bitmap, 0)
        val visionText = recognizer.process(image).await()

        val blocks = mutableListOf<DetectedTextBlock>()
        for (block in visionText.textBlocks) {
            val box = block.boundingBox ?: continue
            val text = block.text.trim()
            if (text.isEmpty() || box.width() < 16 || box.height() < 12) continue
            if (isOnlyPunctuationOrNumbers(text)) continue

            val clamped = Rect(
                max(0, box.left),
                max(0, box.top),
                min(bitmap.width, box.right),
                min(bitmap.height, box.bottom)
            )
            if (clamped.width() <= 0 || clamped.height() <= 0) continue

            val bgColor = sampleBackgroundColor(bitmap, clamped)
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
        blocks
    }

    private fun isOnlyPunctuationOrNumbers(text: String): Boolean {
        return text.none { it.isLetter() }
    }

    private fun sampleBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val w = bitmap.width
        val h = bitmap.height
        val pad = 4
        val points = listOf(
            Pair(max(0, rect.left - pad), rect.centerY()),
            Pair(min(w - 1, rect.right + pad), rect.centerY()),
            Pair(rect.centerX(), max(0, rect.top - pad)),
            Pair(rect.centerX(), min(h - 1, rect.bottom + pad)),
            Pair(max(0, rect.left + 2), max(0, rect.top + 2)),
            Pair(min(w - 1, rect.right - 2), min(h - 1, rect.bottom - 2))
        )

        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0
        for ((x, y) in points) {
            if (x in 0 until w && y in 0 until h) {
                val pixel = bitmap.getPixel(x, y)
                rSum += Color.red(pixel)
                gSum += Color.green(pixel)
                bSum += Color.blue(pixel)
                count++
            }
        }
        if (count == 0) return Color.BLACK
        return Color.rgb(
            (rSum / count).toInt(),
            (gSum / count).toInt(),
            (bSum / count).toInt()
        )
    }

    private fun pickContrastingTextColor(bgColor: Int): Int {
        val luminance = (0.299 * Color.red(bgColor) +
            0.587 * Color.green(bgColor) +
            0.114 * Color.blue(bgColor)) / 255.0
        return if (luminance > 0.52) Color.parseColor("#111827") else Color.parseColor("#F9FAFB")
    }

    fun close() {
        recognizers.values.forEach { it.close() }
        recognizers.clear()
    }
}
