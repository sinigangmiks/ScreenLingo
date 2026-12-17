package com.screenlingo.app.expo

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.screenlingo.app.data.AppPreferences
import com.screenlingo.app.data.OverlayStyle
import com.screenlingo.app.service.ScreenLingoAccessibilityService
import com.screenlingo.app.translation.LanguageCatalog
import com.screenlingo.app.translation.OfflineTranslationManager
import expo.modules.kotlin.functions.Coroutine
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class ScreenLingoNativeModule : Module() {
    private val context: Context
        get() = appContext.reactContext ?: throw IllegalStateException("React context is unavailable")

    private val prefs: AppPreferences
        get() = AppPreferences.getInstance(context)

    private val translationManager: OfflineTranslationManager
        get() = OfflineTranslationManager.getInstance()

    override fun definition() = ModuleDefinition {
        Name("ScreenLingoNative")

        Function("isServiceRunning") {
            ScreenLingoAccessibilityService.isRunning
        }

        Function("openAccessibilitySettings") {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        Function("getSettings") {
            val s = prefs.settings.value
            mapOf(
                "sourceLanguage" to s.sourceLanguage,
                "targetLanguage" to s.targetLanguage,
                "autoTranslate" to s.autoTranslate,
                "overlayStyle" to s.overlayStyle.name,
                "overlayOpacity" to s.overlayOpacity.toDouble(),
                "isPaused" to s.isPaused,
                "isOverlayHidden" to s.isOverlayHidden
            )
        }

        Function("setSourceLanguage") { code: String ->
            prefs.setSourceLanguage(code)
        }

        Function("setTargetLanguage") { code: String ->
            prefs.setTargetLanguage(code)
        }

        Function("swapLanguages") {
            prefs.swapLanguages()
        }

        Function("setAutoTranslate") { enabled: Boolean ->
            prefs.setAutoTranslate(enabled)
        }

        Function("setOverlayStyle") { styleName: String ->
            val style = runCatching { OverlayStyle.valueOf(styleName) }
                .getOrDefault(OverlayStyle.ADAPTIVE)
            prefs.setOverlayStyle(style)
        }

        Function("setOverlayOpacity") { opacity: Double ->
            prefs.setOverlayOpacity(opacity.toFloat())
        }

        Function("setPaused") { paused: Boolean ->
            prefs.setPaused(paused)
        }

        Function("getAllLanguages") {
            LanguageCatalog.allLanguages.map { lang ->
                mapOf(
                    "code" to lang.code,
                    "displayName" to lang.displayName,
                    "script" to lang.script.name
                )
            }
        }

        AsyncFunction("getDownloadedModels") Coroutine { ->
            translationManager.getDownloadedLanguageCodes().sorted()
        }

        AsyncFunction("downloadPairModels") Coroutine { sourceLang: String, targetLang: String ->
            val result = translationManager.downloadPairModels(sourceLang, targetLang)
            result.getOrThrow()
            true
        }

        AsyncFunction("deleteLanguageModel") Coroutine { languageCode: String ->
            val result = translationManager.deleteLanguageModel(languageCode)
            result.getOrThrow()
            true
        }

        AsyncFunction("translateText") Coroutine { text: String, sourceLang: String, targetLang: String ->
            val result = translationManager.translateBatch(listOf(text), sourceLang, targetLang)
            val map = result.getOrThrow()
            map[text] ?: ""
        }
    }
}
