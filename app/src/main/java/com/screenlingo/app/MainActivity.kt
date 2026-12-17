package com.screenlingo.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.screenlingo.app.data.AppPreferences
import com.screenlingo.app.data.OverlayStyle
import com.screenlingo.app.service.ScreenLingoAccessibilityService
import com.screenlingo.app.translation.LanguageCatalog
import com.screenlingo.app.translation.OfflineTranslationManager
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colorScheme) {
                ScreenLingoHomeScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScreenLingoHomeScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val prefs = remember { AppPreferences.getInstance(context) }
    val settings by prefs.settings.collectAsState()
    val translationManager = remember { OfflineTranslationManager.getInstance() }

    var serviceActive by remember { mutableStateOf(ScreenLingoAccessibilityService.isRunning) }
    var downloadedModels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    var testInput by remember { mutableStateOf("") }
    var testOutput by remember { mutableStateOf("") }
    var isTesting by remember { mutableStateOf(false) }

    suspend fun refreshModels() {
        downloadedModels = translationManager.getDownloadedLanguageCodes()
    }

    LaunchedEffect(Unit) {
        refreshModels()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                serviceActive = ScreenLingoAccessibilityService.isRunning
                scope.launch { refreshModels() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val pairReady = settings.sourceLanguage == settings.targetLanguage ||
        (downloadedModels.contains(settings.sourceLanguage) &&
            downloadedModels.contains(settings.targetLanguage))

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("ScreenLingo", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Accessibility Service Status Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (serviceActive) {
                        Color(0xFF065F46).copy(alpha = 0.15f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (serviceActive) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (serviceActive) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (serviceActive) {
                                "Live Screen Overlay Active"
                            } else {
                                "Enable Accessibility Service"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (serviceActive) {
                            "Switch to any app to read. ScreenLingo replaces on-screen text with offline translations while your touches pass straight through."
                        } else {
                            "ScreenLingo needs Accessibility permission to read screen text and draw touch-through translation overlays over other apps."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    ) {
                        Text(if (serviceActive) "Accessibility Settings" else "Enable ScreenLingo")
                    }
                }
            }

            // 2. Language Pair & Offline Models Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Offline Languages",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LanguageSelector(
                            label = "From",
                            selectedCode = settings.sourceLanguage,
                            onSelect = { prefs.setSourceLanguage(it) },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { prefs.swapLanguages() }) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = "Swap languages")
                        }
                        LanguageSelector(
                            label = "To",
                            selectedCode = settings.targetLanguage,
                            onSelect = { prefs.setTargetLanguage(it) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (pairReady) {
                        Surface(
                            color = Color(0xFF10B981).copy(alpha = 0.14f),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Ready for 100% offline translation",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                scope.launch {
                                    isDownloading = true
                                    downloadError = null
                                    val res = translationManager.downloadPairModels(
                                        settings.sourceLanguage,
                                        settings.targetLanguage
                                    )
                                    res.onFailure { downloadError = it.localizedMessage ?: "Download failed" }
                                    refreshModels()
                                    isDownloading = false
                                }
                            },
                            enabled = !isDownloading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isDownloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Downloading offline models...")
                            } else {
                                Icon(Icons.Default.CloudDownload, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Download Offline Models (~30 MB)")
                            }
                        }
                    }

                    downloadError?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (downloadedModels.isNotEmpty()) {
                        Text(
                            text = "Downloaded Packs",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            downloadedModels.sorted().forEach { code ->
                                InputChip(
                                    selected = true,
                                    onClick = {},
                                    label = { Text(LanguageCatalog.getDisplayName(code)) },
                                    trailingIcon = if (code != "en") {
                                        {
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        translationManager.deleteLanguageModel(code)
                                                        refreshModels()
                                                    }
                                                },
                                                modifier = Modifier.size(18.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Close,
                                                    contentDescription = "Remove $code",
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }

            // 3. Reading & Overlay Behavior Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Reading Overlay",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-translate while reading", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Automatically updates after scrolling or switching screens",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoTranslate,
                            onCheckedChange = { prefs.setAutoTranslate(it) }
                        )
                    }

                    Text("Text Replacement Style", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.overlayStyle == OverlayStyle.ADAPTIVE,
                            onClick = { prefs.setOverlayStyle(OverlayStyle.ADAPTIVE) },
                            label = { Text("Adaptive Blend") }
                        )
                        FilterChip(
                            selected = settings.overlayStyle == OverlayStyle.HIGH_CONTRAST,
                            onClick = { prefs.setOverlayStyle(OverlayStyle.HIGH_CONTRAST) },
                            label = { Text("High Contrast") }
                        )
                    }

                    Column {
                        Text(
                            text = "Overlay Opacity: ${(settings.overlayOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = settings.overlayOpacity,
                            onValueChange = { prefs.setOverlayOpacity(it) },
                            valueRange = 0.6f..1.0f
                        )
                    }
                }
            }

            // 4. Quick Offline Test Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Quick Offline Test",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = testInput,
                        onValueChange = { testInput = it },
                        label = { Text("Enter text in ${LanguageCatalog.getDisplayName(settings.sourceLanguage)}") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                isTesting = true
                                val res = translationManager.translateBatch(
                                    listOf(testInput),
                                    settings.sourceLanguage,
                                    settings.targetLanguage
                                )
                                testOutput = res.getOrNull()?.values?.firstOrNull()
                                    ?: res.exceptionOrNull()?.localizedMessage
                                    ?: "Translation unavailable"
                                isTesting = false
                            }
                        },
                        enabled = testInput.isNotBlank() && !isTesting
                    ) {
                        Text(if (isTesting) "Translating..." else "Translate Offline")
                    }
                    if (testOutput.isNotEmpty()) {
                        Text(
                            text = testOutput,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LanguageSelector(
    label: String,
    selectedCode: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "$label: ${LanguageCatalog.getDisplayName(selectedCode)}",
                maxLines = 1
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp)
        ) {
            LanguageCatalog.allLanguages.forEach { lang ->
                DropdownMenuItem(
                    text = { Text("${lang.displayName} (${lang.code})") },
                    onClick = {
                        onSelect(lang.code)
                        expanded = false
                    }
                )
            }
        }
    }
}
