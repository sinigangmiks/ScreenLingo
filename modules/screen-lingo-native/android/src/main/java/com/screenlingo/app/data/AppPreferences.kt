package com.screenlingo.app.data

import android.content.Context
import android.content.SharedPreferences
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class OverlayStyle {
    ADAPTIVE,
    HIGH_CONTRAST
}

enum class CaptureMode {
    HYBRID,
    OCR_ONLY,
    NATIVE_TREE
}

data class TranslationHistoryEntry(
    val original: String,
    val translated: String,
    val sourceLanguage: String = "",
    val targetLanguage: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class ScreenLingoSettings(
    val sourceLanguage: String = TranslateLanguage.JAPANESE,
    val targetLanguage: String = TranslateLanguage.ENGLISH,
    val autoTranslate: Boolean = true,
    val overlayStyle: OverlayStyle = OverlayStyle.ADAPTIVE,
    val overlayOpacity: Float = 0.96f,
    val captureMode: CaptureMode = CaptureMode.HYBRID,
    val fontScale: Float = 1.0f,
    val centerAlignText: Boolean = false,
    val excludedPackages: Set<String> = emptySet(),
    val isPaused: Boolean = false,
    val isOverlayHidden: Boolean = false
)

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("screenlingo_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ScreenLingoSettings> = _settings.asStateFlow()

    private val historyLock = Any()
    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<TranslationHistoryEntry>> = _history.asStateFlow()

    private fun loadSettings(): ScreenLingoSettings {
        val styleName = prefs.getString(KEY_OVERLAY_STYLE, OverlayStyle.ADAPTIVE.name)
        val style = runCatching { OverlayStyle.valueOf(styleName ?: "") }
            .getOrDefault(OverlayStyle.ADAPTIVE)
        val captureModeName = prefs.getString(KEY_CAPTURE_MODE, CaptureMode.HYBRID.name)
        val captureMode = runCatching { CaptureMode.valueOf(captureModeName ?: "") }
            .getOrDefault(CaptureMode.HYBRID)
        val excluded = prefs.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet()

        return ScreenLingoSettings(
            sourceLanguage = prefs.getString(KEY_SOURCE_LANG, TranslateLanguage.JAPANESE)
                ?: TranslateLanguage.JAPANESE,
            targetLanguage = prefs.getString(KEY_TARGET_LANG, TranslateLanguage.ENGLISH)
                ?: TranslateLanguage.ENGLISH,
            autoTranslate = prefs.getBoolean(KEY_AUTO_TRANSLATE, true),
            overlayStyle = style,
            overlayOpacity = prefs.getFloat(KEY_OPACITY, 0.96f).coerceIn(0.6f, 1.0f),
            captureMode = captureMode,
            fontScale = prefs.getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE),
            centerAlignText = prefs.getBoolean(KEY_CENTER_ALIGN, false),
            excludedPackages = excluded,
            isPaused = prefs.getBoolean(KEY_PAUSED, false),
            isOverlayHidden = false
        )
    }

    private fun loadHistory(): List<TranslationHistoryEntry> {
        val raw = prefs.getString(KEY_TRANSLATION_HISTORY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val list = ArrayList<TranslationHistoryEntry>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val original = obj.optString("original", "")
                val translated = obj.optString("translated", "")
                if (original.isEmpty() || translated.isEmpty()) continue
                list.add(
                    TranslationHistoryEntry(
                        original = original,
                        translated = translated,
                        sourceLanguage = obj.optString("sourceLanguage", ""),
                        targetLanguage = obj.optString("targetLanguage", ""),
                        timestamp = obj.optLong("timestamp", 0L)
                    )
                )
            }
            list.take(MAX_HISTORY_SIZE)
        }.getOrDefault(emptyList())
    }

    private fun persistHistory(entries: List<TranslationHistoryEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject().apply {
                put("original", entry.original)
                put("translated", entry.translated)
                put("sourceLanguage", entry.sourceLanguage)
                put("targetLanguage", entry.targetLanguage)
                put("timestamp", entry.timestamp)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_TRANSLATION_HISTORY, array.toString()).apply()
    }

    fun setSourceLanguage(code: String) {
        prefs.edit().putString(KEY_SOURCE_LANG, code).apply()
        _settings.value = _settings.value.copy(sourceLanguage = code)
    }

    fun setTargetLanguage(code: String) {
        prefs.edit().putString(KEY_TARGET_LANG, code).apply()
        _settings.value = _settings.value.copy(targetLanguage = code)
    }

    fun swapLanguages() {
        val current = _settings.value
        prefs.edit()
            .putString(KEY_SOURCE_LANG, current.targetLanguage)
            .putString(KEY_TARGET_LANG, current.sourceLanguage)
            .apply()
        _settings.value = current.copy(
            sourceLanguage = current.targetLanguage,
            targetLanguage = current.sourceLanguage
        )
    }

    fun setAutoTranslate(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_TRANSLATE, enabled).apply()
        _settings.value = _settings.value.copy(autoTranslate = enabled)
    }

    fun setOverlayStyle(style: OverlayStyle) {
        prefs.edit().putString(KEY_OVERLAY_STYLE, style.name).apply()
        _settings.value = _settings.value.copy(overlayStyle = style)
    }

    fun setOverlayOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.6f, 1.0f)
        prefs.edit().putFloat(KEY_OPACITY, clamped).apply()
        _settings.value = _settings.value.copy(overlayOpacity = clamped)
    }

    fun setCaptureMode(mode: CaptureMode) {
        prefs.edit().putString(KEY_CAPTURE_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(captureMode = mode)
    }

    fun setFontScale(scale: Float) {
        val clamped = scale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
        prefs.edit().putFloat(KEY_FONT_SCALE, clamped).apply()
        _settings.value = _settings.value.copy(fontScale = clamped)
    }

    fun setCenterAlignText(center: Boolean) {
        prefs.edit().putBoolean(KEY_CENTER_ALIGN, center).apply()
        _settings.value = _settings.value.copy(centerAlignText = center)
    }

    fun setExcludedPackages(packages: Set<String>) {
        val clean = packages.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        prefs.edit().putStringSet(KEY_EXCLUDED_PACKAGES, clean).apply()
        _settings.value = _settings.value.copy(excludedPackages = clean)
    }

    fun addExcludedPackage(packageName: String) {
        val trimmed = packageName.trim()
        if (trimmed.isEmpty()) return
        val updated = _settings.value.excludedPackages + trimmed
        setExcludedPackages(updated)
    }

    fun removeExcludedPackage(packageName: String) {
        val updated = _settings.value.excludedPackages - packageName.trim()
        setExcludedPackages(updated)
    }

    fun setPaused(paused: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSED, paused).apply()
        _settings.value = _settings.value.copy(isPaused = paused)
    }

    fun setOverlayHidden(hidden: Boolean) {
        _settings.value = _settings.value.copy(isOverlayHidden = hidden)
    }

    fun getTranslationHistory(): List<TranslationHistoryEntry> {
        synchronized(historyLock) {
            return _history.value
        }
    }

    fun addTranslationHistoryBatch(
        pairs: List<Pair<String, String>>,
        sourceLanguage: String,
        targetLanguage: String
    ) {
        if (pairs.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(historyLock) {
            val current = _history.value.toMutableList()
            for ((orig, trans) in pairs) {
                val cleanOrig = orig.trim()
                val cleanTrans = trans.trim()
                if (cleanOrig.isEmpty() || cleanTrans.isEmpty() || cleanOrig == cleanTrans) continue
                current.removeAll { it.original == cleanOrig && it.targetLanguage == targetLanguage }
                current.add(
                    0,
                    TranslationHistoryEntry(
                        original = cleanOrig,
                        translated = cleanTrans,
                        sourceLanguage = sourceLanguage,
                        targetLanguage = targetLanguage,
                        timestamp = now
                    )
                )
            }
            val trimmed = current.take(MAX_HISTORY_SIZE)
            _history.value = trimmed
            persistHistory(trimmed)
        }
    }

    fun clearTranslationHistory() {
        synchronized(historyLock) {
            _history.value = emptyList()
            prefs.edit().remove(KEY_TRANSLATION_HISTORY).apply()
        }
    }

    companion object {
        const val MIN_FONT_SCALE = 0.8f
        const val MAX_FONT_SCALE = 1.4f
        const val MAX_HISTORY_SIZE = 80

        @Volatile
        private var instance: AppPreferences? = null

        fun getInstance(context: Context): AppPreferences {
            return instance ?: synchronized(this) {
                instance ?: AppPreferences(context).also { instance = it }
            }
        }

        private const val KEY_SOURCE_LANG = "source_lang"
        private const val KEY_TARGET_LANG = "target_lang"
        private const val KEY_AUTO_TRANSLATE = "auto_translate"
        private const val KEY_OVERLAY_STYLE = "overlay_style"
        private const val KEY_OPACITY = "overlay_opacity"
        private const val KEY_CAPTURE_MODE = "capture_mode"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_CENTER_ALIGN = "center_align_text"
        private const val KEY_EXCLUDED_PACKAGES = "excluded_packages"
        private const val KEY_PAUSED = "is_paused"
        private const val KEY_TRANSLATION_HISTORY = "translation_history"
    }
}
