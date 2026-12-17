package com.screenlingo.app.translation

import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class OfflineTranslationManager private constructor() {
    private val modelManager = RemoteModelManager.getInstance()
    private val cache = LruCache<String, String>(600)
    private val translatorMutex = Mutex()
    private var currentTranslator: Translator? = null
    private var currentPair: Pair<String, String>? = null

    suspend fun getDownloadedLanguageCodes(): Set<String> = withContext(Dispatchers.IO) {
        val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
        models.map { it.language }.toSet()
    }

    suspend fun isPairReadyOffline(sourceLang: String, targetLang: String): Boolean {
        if (sourceLang == targetLang) return true
        val downloaded = getDownloadedLanguageCodes()
        return downloaded.contains(sourceLang) && downloaded.contains(targetLang)
    }

    suspend fun downloadLanguageModel(languageCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(languageCode).build()
            val conditions = DownloadConditions.Builder().build()
            modelManager.download(model, conditions).await()
            Unit
        }
    }

    suspend fun downloadPairModels(sourceLang: String, targetLang: String): Result<Unit> {
        val first = downloadLanguageModel(sourceLang)
        if (first.isFailure) return first
        if (targetLang != sourceLang) {
            val second = downloadLanguageModel(targetLang)
            if (second.isFailure) return second
        }
        return Result.success(Unit)
    }

    suspend fun deleteLanguageModel(languageCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (languageCode == TranslateLanguage.ENGLISH) {
                // Keep English as ML Kit uses it as a pivot model
                return@runCatching
            }
            val model = TranslateRemoteModel.Builder(languageCode).build()
            modelManager.deleteDownloadedModel(model).await()
            Unit
        }
    }

    suspend fun translateBatch(
        texts: List<String>,
        sourceLang: String,
        targetLang: String
    ): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext Result.success(emptyMap())
        if (sourceLang == targetLang) {
            return@withContext Result.success(texts.associateWith { it })
        }

        val ready = isPairReadyOffline(sourceLang, targetLang)
        if (!ready) {
            return@withContext Result.failure(
                IllegalStateException("Offline model not downloaded for $sourceLang -> $targetLang")
            )
        }

        runCatching {
            val translator = getOrCreateTranslator(sourceLang, targetLang)
            val result = LinkedHashMap<String, String>(texts.size)
            for (text in texts) {
                val clean = text.trim()
                if (clean.isEmpty()) continue
                val cacheKey = "$sourceLang->$targetLang:$clean"
                val cached = cache.get(cacheKey)
                if (cached != null) {
                    result[text] = cached
                } else {
                    val translated = translator.translate(clean).await()
                    cache.put(cacheKey, translated)
                    result[text] = translated
                }
            }
            result
        }
    }

    private suspend fun getOrCreateTranslator(sourceLang: String, targetLang: String): Translator {
        return translatorMutex.withLock {
            val pair = sourceLang to targetLang
            val existing = currentTranslator
            if (existing != null && currentPair == pair) {
                return@withLock existing
            }
            existing?.close()
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceLang)
                .setTargetLanguage(targetLang)
                .build()
            val created = Translation.getClient(options)
            currentTranslator = created
            currentPair = pair
            created
        }
    }

    fun clearCache() {
        cache.evictAll()
    }

    companion object {
        @Volatile
        private var instance: OfflineTranslationManager? = null

        fun getInstance(): OfflineTranslationManager {
            return instance ?: synchronized(this) {
                instance ?: OfflineTranslationManager().also { instance = it }
            }
        }
    }
}
