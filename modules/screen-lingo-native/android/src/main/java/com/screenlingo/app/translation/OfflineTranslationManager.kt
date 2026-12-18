package com.screenlingo.app.translation

import android.content.Context
import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class CacheStats(
    val size: Int,
    val maxSize: Int,
    val hits: Long,
    val misses: Long,
    val hitRate: Double,
    val glossarySize: Int,
    val diskCacheBytes: Long
)

class OfflineTranslationManager private constructor() {
    private val modelManager = RemoteModelManager.getInstance()
    private val cache = LruCache<String, String>(CACHE_CAPACITY)
    private val translatorMutex = Mutex()
    private val diskMutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null
    private val initialized = AtomicBoolean(false)
    private val diskCacheLoaded = AtomicBoolean(false)
    private val glossaryLoaded = AtomicBoolean(false)

    private var saveJob: Job? = null
    private val cacheHits = AtomicLong(0L)
    private val cacheMisses = AtomicLong(0L)

    private val glossary = ConcurrentHashMap<String, String>()

    private var currentTranslator: Translator? = null
    private var currentPair: Pair<String, String>? = null

    fun initialize(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (initialized.compareAndSet(false, true)) {
            loadGlossaryFromPrefs(app)
            ioScope.launch {
                ensureDiskCacheLoaded()
            }
        }
    }

    suspend fun prewarm(sourceLang: String, targetLang: String): Result<Unit> = withContext(Dispatchers.IO) {
        ensureDiskCacheLoaded()
        if (sourceLang == targetLang) return@withContext Result.success(Unit)

        val ready = isPairReadyOffline(sourceLang, targetLang)
        if (!ready) {
            return@withContext Result.failure(
                IllegalStateException("Offline model not downloaded for $sourceLang -> $targetLang")
            )
        }

        runCatching {
            val translator = getOrCreateTranslator(sourceLang, targetLang)
            // Trigger native model initialization in memory before the user scrolls
            translator.translate("ok").await()
            Unit
        }
    }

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

    suspend fun translateText(
        text: String,
        sourceLang: String,
        targetLang: String
    ): Result<String> {
        val batch = translateBatch(listOf(text), sourceLang, targetLang)
        return batch.mapCatching { map ->
            map[text] ?: text.trim()
        }
    }

    suspend fun translateBatch(
        texts: List<String>,
        sourceLang: String,
        targetLang: String
    ): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        ensureDiskCacheLoaded()
        ensureGlossaryLoaded()

        if (texts.isEmpty()) return@withContext Result.success(emptyMap())
        if (sourceLang == targetLang) {
            return@withContext Result.success(texts.associateWith { applyGlossaryExactOrOriginal(it) })
        }

        val ready = isPairReadyOffline(sourceLang, targetLang)
        if (!ready) {
            return@withContext Result.failure(
                IllegalStateException("Offline model not downloaded for $sourceLang -> $targetLang")
            )
        }

        runCatching {
            val result = LinkedHashMap<String, String>(texts.size)
            val uncachedMap = LinkedHashMap<String, MutableList<String>>()

            for (original in texts) {
                val clean = original.trim()
                if (clean.isEmpty()) continue

                val exactGlossary = findExactGlossaryMatch(clean)
                if (exactGlossary != null) {
                    cacheHits.incrementAndGet()
                    result[original] = exactGlossary
                    continue
                }

                val cacheKey = buildCacheKey(sourceLang, targetLang, clean)
                val cached = cache.get(cacheKey)
                if (cached != null) {
                    cacheHits.incrementAndGet()
                    result[original] = cached
                } else {
                    cacheMisses.incrementAndGet()
                    uncachedMap.getOrPut(clean) { mutableListOf() }.add(original)
                }
            }

            if (uncachedMap.isNotEmpty()) {
                val translator = getOrCreateTranslator(sourceLang, targetLang)
                val semaphore = Semaphore(MAX_CONCURRENT_TRANSLATIONS)

                val translatedPairs = coroutineScope {
                    uncachedMap.keys.map { cleanText ->
                        async {
                            semaphore.withPermit {
                                val (maskedText, placeholders) = maskGlossaryTerms(cleanText)
                                val rawTranslated = translator.translate(maskedText).await()
                                val finalTranslated = unmaskGlossaryTerms(rawTranslated, placeholders)
                                cleanText to finalTranslated
                            }
                        }
                    }.awaitAll()
                }

                for ((cleanText, translated) in translatedPairs) {
                    val cacheKey = buildCacheKey(sourceLang, targetLang, cleanText)
                    cache.put(cacheKey, translated)
                    uncachedMap[cleanText]?.forEach { original ->
                        result[original] = translated
                    }
                }
                scheduleCacheSave()
            }

            result
        }
    }

    fun setGlossary(entries: Map<String, String>) {
        ensureGlossaryLoaded()
        glossary.clear()
        for ((k, v) in entries) {
            val key = k.trim()
            val value = v.trim()
            if (key.isNotEmpty() && value.isNotEmpty()) {
                glossary[key] = value
            }
        }
        persistGlossaryToPrefs()
        // Clear cached translations so updated glossary terms take effect immediately
        cache.evictAll()
        scheduleCacheSave()
    }

    fun addGlossaryEntry(source: String, target: String) {
        ensureGlossaryLoaded()
        val key = source.trim()
        val value = target.trim()
        if (key.isEmpty() || value.isEmpty()) return
        glossary[key] = value
        persistGlossaryToPrefs()
        cache.evictAll()
        scheduleCacheSave()
    }

    fun removeGlossaryEntry(source: String) {
        ensureGlossaryLoaded()
        val key = source.trim()
        if (glossary.remove(key) != null) {
            persistGlossaryToPrefs()
            cache.evictAll()
            scheduleCacheSave()
        }
    }

    fun clearGlossary() {
        glossary.clear()
        glossaryLoaded.set(true)
        persistGlossaryToPrefs()
        cache.evictAll()
        scheduleCacheSave()
    }

    fun getGlossary(): Map<String, String> {
        ensureGlossaryLoaded()
        return glossary.toMap()
    }

    fun getCacheStats(): CacheStats {
        val hits = cacheHits.get()
        val misses = cacheMisses.get()
        val total = hits + misses
        val hitRate = if (total > 0L) hits.toDouble() / total.toDouble() else 0.0
        val diskBytes = getCacheFile()?.takeIf { it.exists() }?.length() ?: 0L
        return CacheStats(
            size = cache.size(),
            maxSize = cache.maxSize(),
            hits = hits,
            misses = misses,
            hitRate = hitRate,
            glossarySize = glossary.size,
            diskCacheBytes = diskBytes
        )
    }

    fun clearCache() {
        cache.evictAll()
        cacheHits.set(0L)
        cacheMisses.set(0L)
        saveJob?.cancel()
        ioScope.launch {
            diskMutex.withLock {
                getCacheFile()?.delete()
            }
        }
    }

    suspend fun flushCache() = withContext(Dispatchers.IO) {
        saveJob?.cancel()
        writeCacheToDisk()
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

    private fun buildCacheKey(sourceLang: String, targetLang: String, cleanText: String): String {
        return "$sourceLang->$targetLang:$cleanText"
    }

    private fun applyGlossaryExactOrOriginal(text: String): String {
        val clean = text.trim()
        return findExactGlossaryMatch(clean) ?: text
    }

    private fun findExactGlossaryMatch(clean: String): String? {
        glossary[clean]?.let { return it }
        for ((k, v) in glossary) {
            if (k.equals(clean, ignoreCase = true)) {
                return v
            }
        }
        return null
    }

    private fun maskGlossaryTerms(text: String): Pair<String, List<Pair<String, String>>> {
        if (glossary.isEmpty()) return text to emptyList()

        val sortedKeys = glossary.entries.sortedByDescending { it.key.length }
        var masked = text
        val placeholders = mutableListOf<Pair<String, String>>()

        sortedKeys.forEachIndexed { idx, (sourceTerm, targetTerm) ->
            val isAscii = sourceTerm.all { it.code < 128 }
            val contains = if (isAscii) {
                masked.contains(sourceTerm, ignoreCase = true)
            } else {
                masked.contains(sourceTerm)
            }
            if (contains) {
                val token = "ZZG${idx}ZZ"
                masked = if (isAscii) {
                    masked.replace(Regex(Regex.escape(sourceTerm), RegexOption.IGNORE_CASE), token)
                } else {
                    masked.replace(sourceTerm, token)
                }
                placeholders.add(token to targetTerm)
            }
        }
        return masked to placeholders
    }

    private fun unmaskGlossaryTerms(
        translated: String,
        placeholders: List<Pair<String, String>>
    ): String {
        if (placeholders.isEmpty()) return translated
        var output = translated
        for ((token, targetTerm) in placeholders) {
            val idx = token.removePrefix("ZZG").removeSuffix("ZZ")
            val pattern = Regex("ZZG\\s*${Regex.escape(idx)}\\s*ZZ", RegexOption.IGNORE_CASE)
            output = output.replace(pattern, Regex.escapeReplacement(targetTerm))
        }
        return output
    }

    private fun getCacheFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, CACHE_FILE_NAME)
    }

    private suspend fun ensureDiskCacheLoaded() {
        if (diskCacheLoaded.get()) return
        diskMutex.withLock {
            if (diskCacheLoaded.get()) return
            val file = getCacheFile() ?: return
            if (file.exists()) {
                runCatching {
                    val json = JSONObject(file.readText())
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = json.optString(key, "")
                        if (value.isNotEmpty() && cache.get(key) == null) {
                            cache.put(key, value)
                        }
                    }
                }
            }
            diskCacheLoaded.set(true)
        }
    }

    private fun scheduleCacheSave() {
        if (appContext == null) return
        saveJob?.cancel()
        saveJob = ioScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            writeCacheToDisk()
        }
    }

    private suspend fun writeCacheToDisk() {
        val file = getCacheFile() ?: return
        diskMutex.withLock {
            runCatching {
                val snapshot = cache.snapshot()
                val json = JSONObject()
                for ((k, v) in snapshot) {
                    json.put(k, v)
                }
                val tmp = File(file.parentFile, "$CACHE_FILE_NAME.tmp")
                tmp.writeText(json.toString())
                if (file.exists()) file.delete()
                tmp.renameTo(file)
            }
        }
    }

    private fun ensureGlossaryLoaded() {
        if (glossaryLoaded.get()) return
        val ctx = appContext ?: return
        loadGlossaryFromPrefs(ctx)
    }

    private fun loadGlossaryFromPrefs(context: Context) {
        if (!glossaryLoaded.compareAndSet(false, true)) return
        val prefs = context.getSharedPreferences(GLOSSARY_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_GLOSSARY_JSON, null) ?: return
        runCatching {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = json.optString(k, "")
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    glossary[k] = v
                }
            }
        }
    }

    private fun persistGlossaryToPrefs() {
        val ctx = appContext ?: return
        val json = JSONObject()
        for ((k, v) in glossary) {
            json.put(k, v)
        }
        ctx.getSharedPreferences(GLOSSARY_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_GLOSSARY_JSON, json.toString())
            .apply()
    }

    companion object {
        private const val CACHE_CAPACITY = 2000
        private const val MAX_CONCURRENT_TRANSLATIONS = 4
        private const val SAVE_DEBOUNCE_MS = 1500L
        private const val CACHE_FILE_NAME = "translation_cache.json"
        private const val GLOSSARY_PREFS = "screenlingo_glossary"
        private const val KEY_GLOSSARY_JSON = "glossary_entries"

        @Volatile
        private var instance: OfflineTranslationManager? = null

        fun getInstance(): OfflineTranslationManager {
            return instance ?: synchronized(this) {
                instance ?: OfflineTranslationManager().also { instance = it }
            }
        }

        fun getInstance(context: Context): OfflineTranslationManager {
            return getInstance().apply { initialize(context) }
        }
    }
}
