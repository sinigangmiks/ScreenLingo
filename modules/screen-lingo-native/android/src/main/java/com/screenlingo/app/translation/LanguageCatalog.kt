package com.screenlingo.app.translation

import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.Locale

enum class OcrScript {
    LATIN,
    JAPANESE,
    CHINESE,
    KOREAN,
    DEVANAGARI
}

data class LanguageInfo(
    val code: String,
    val displayName: String,
    val script: OcrScript
)

object LanguageCatalog {
    private val scriptOverrides = mapOf(
        TranslateLanguage.JAPANESE to OcrScript.JAPANESE,
        TranslateLanguage.CHINESE to OcrScript.CHINESE,
        TranslateLanguage.KOREAN to OcrScript.KOREAN,
        TranslateLanguage.HINDI to OcrScript.DEVANAGARI,
        TranslateLanguage.MARATHI to OcrScript.DEVANAGARI
    )

    val allLanguages: List<LanguageInfo> by lazy {
        TranslateLanguage.getAllLanguages()
            .map { code ->
                val locale = Locale.forLanguageTag(code)
                val name = locale.getDisplayLanguage(Locale.ENGLISH)
                    .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ENGLISH) else it.toString() }
                LanguageInfo(
                    code = code,
                    displayName = name,
                    script = scriptOverrides[code] ?: OcrScript.LATIN
                )
            }
            .sortedBy { it.displayName }
    }

    fun getDisplayName(code: String): String {
        return allLanguages.firstOrNull { it.code == code }?.displayName ?: code.uppercase()
    }

    fun getScriptForLanguage(code: String): OcrScript {
        return scriptOverrides[code] ?: OcrScript.LATIN
    }
}
