package com.screenlingo.app.data

import android.content.Context
import android.content.SharedPreferences
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class OverlayStyle {
    ADAPTIVE,
    HIGH_CONTRAST
}

data class ScreenLingoSettings(
    val sourceLanguage: String = TranslateLanguage.JAPANESE,
    val targetLanguage: String = TranslateLanguage.ENGLISH,
    val autoTranslate: Boolean = true,
    val overlayStyle: OverlayStyle = OverlayStyle.ADAPTIVE,
    val overlayOpacity: Float = 0.96f,
    val isPaused: Boolean = false,
    val isOverlayHidden: Boolean = false
)

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("screenlingo_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ScreenLingoSettings> = _settings.asStateFlow()

    private fun loadSettings(): ScreenLingoSettings {
        val styleName = prefs.getString(KEY_OVERLAY_STYLE, OverlayStyle.ADAPTIVE.name)
        val style = runCatching { OverlayStyle.valueOf(styleName ?: "") }
            .getOrDefault(OverlayStyle.ADAPTIVE)
        return ScreenLingoSettings(
            sourceLanguage = prefs.getString(KEY_SOURCE_LANG, TranslateLanguage.JAPANESE)
                ?: TranslateLanguage.JAPANESE,
            targetLanguage = prefs.getString(KEY_TARGET_LANG, TranslateLanguage.ENGLISH)
                ?: TranslateLanguage.ENGLISH,
            autoTranslate = prefs.getBoolean(KEY_AUTO_TRANSLATE, true),
            overlayStyle = style,
            overlayOpacity = prefs.getFloat(KEY_OPACITY, 0.96f).coerceIn(0.6f, 1.0f),
            isPaused = prefs.getBoolean(KEY_PAUSED, false),
            isOverlayHidden = false
        )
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

    fun setPaused(paused: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSED, paused).apply()
        _settings.value = _settings.value.copy(isPaused = paused)
    }

    fun setOverlayHidden(hidden: Boolean) {
        _settings.value = _settings.value.copy(isOverlayHidden = hidden)
    }

    companion object {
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
        private const val KEY_PAUSED = "is_paused"
    }
}
