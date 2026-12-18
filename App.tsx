import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  ActivityIndicator,
  AppState,
  FlatList,
  Modal,
  Pressable,
  SafeAreaView,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  TextInput,
  View,
} from 'react-native';
import { StatusBar } from 'expo-status-bar';
import * as Clipboard from 'expo-clipboard';
import * as Haptics from 'expo-haptics';
import * as KeepAwake from 'expo-keep-awake';
import * as Localization from 'expo-localization';
import * as Network from 'expo-network';
import * as SystemUI from 'expo-system-ui';
import * as Updates from 'expo-updates';
import ScreenLingoNative, {
  CacheStats,
  CaptureMode,
  GlossaryEntry,
  LanguageItem,
  OverlayStyle,
  ScreenLingoSettings,
  TranslationHistoryEntry,
} from './modules/screen-lingo-native';

type TabKey = 'translate' | 'history' | 'packs' | 'settings';

type UpdateStatus =
  | { state: 'idle'; message: string }
  | { state: 'checking'; message: string }
  | { state: 'available'; message: string }
  | { state: 'downloading'; message: string }
  | { state: 'ready'; message: string }
  | { state: 'up-to-date'; message: string }
  | { state: 'error'; message: string };

const TABS: { key: TabKey; label: string }[] = [
  { key: 'translate', label: 'Translate' },
  { key: 'history', label: 'History & Glossary' },
  { key: 'packs', label: 'Offline Packs' },
  { key: 'settings', label: 'Settings' },
];

const CAPTURE_MODES: { value: CaptureMode; label: string; desc: string }[] = [
  { value: 'HYBRID', label: 'Hybrid', desc: 'Native UI (<15ms) + OCR fallback' },
  { value: 'NATIVE_TREE', label: 'Native Tree', desc: 'Accessibility nodes only' },
  { value: 'OCR_ONLY', label: 'OCR Only', desc: 'Always capture & scan screen' },
];

const FONT_SCALES = [0.8, 0.9, 1.0, 1.15, 1.3];

export default function App() {
  const [activeTab, setActiveTab] = useState<TabKey>('translate');
  const [serviceActive, setServiceActive] = useState<boolean>(false);
  const [settings, setSettings] = useState<ScreenLingoSettings>(() =>
    ScreenLingoNative.getSettings()
  );
  const [languages] = useState<LanguageItem[]>(() => ScreenLingoNative.getAllLanguages());
  const [downloadedModels, setDownloadedModels] = useState<string[]>([]);
  const [isDownloadingModels, setIsDownloadingModels] = useState(false);
  const [isPrewarming, setIsPrewarming] = useState(false);
  const [prewarmMessage, setPrewarmMessage] = useState<string | null>(null);
  const [modelError, setModelError] = useState<string | null>(null);

  const [history, setHistory] = useState<TranslationHistoryEntry[]>([]);
  const [glossary, setGlossary] = useState<GlossaryEntry[]>([]);
  const [cacheStats, setCacheStats] = useState<CacheStats | null>(null);

  const [glossarySource, setGlossarySource] = useState('');
  const [glossaryTarget, setGlossaryTarget] = useState('');
  const [excludeInput, setExcludeInput] = useState('');

  const [pickerTarget, setPickerTarget] = useState<'source' | 'target' | null>(null);
  const [pickerSearch, setPickerSearch] = useState('');

  const [testInput, setTestInput] = useState('');
  const [testOutput, setTestOutput] = useState('');
  const [isTesting, setIsTesting] = useState(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const [isOnline, setIsOnline] = useState<boolean>(true);
  const [keepAwakeEnabled, setKeepAwakeEnabled] = useState<boolean>(false);

  const deviceLanguageCode = useMemo(() => {
    const locales = Localization.getLocales();
    const primary = locales[0]?.languageCode?.toLowerCase();
    if (!primary) return null;
    return languages.some((l) => l.code === primary) ? primary : null;
  }, [languages]);

  const [updateStatus, setUpdateStatus] = useState<UpdateStatus>({
    state: 'idle',
    message: Updates.isEnabled
      ? 'Tap below to check for over-the-air updates.'
      : 'OTA updates are disabled in local dev mode (enabled in release/preview builds).',
  });

  const triggerHaptic = useCallback(async (type: 'light' | 'success' = 'light') => {
    try {
      if (type === 'success') {
        await Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success);
      } else {
        await Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light);
      }
    } catch {
      // Ignore on unsupported devices
    }
  }, []);

  const refreshNativeState = useCallback(async () => {
    try {
      setServiceActive(ScreenLingoNative.isServiceRunning());
      setSettings(ScreenLingoNative.getSettings());
      setHistory(ScreenLingoNative.getTranslationHistory());
      setGlossary(ScreenLingoNative.getGlossary());
      setCacheStats(ScreenLingoNative.getCacheStats());
      const models = await ScreenLingoNative.getDownloadedModels();
      setDownloadedModels(models);
    } catch {
      // Ignore transient refresh errors
    }
  }, []);

  useEffect(() => {
    SystemUI.setBackgroundColorAsync('#090D16').catch(() => {});
    refreshNativeState();

    Network.getNetworkStateAsync()
      .then((state) => {
        setIsOnline(Boolean(state.isConnected && state.isInternetReachable !== false));
      })
      .catch(() => {});

    const netSub = Network.addNetworkStateListener((state) => {
      setIsOnline(Boolean(state.isConnected && state.isInternetReachable !== false));
    });

    const appSub = AppState.addEventListener('change', (state) => {
      if (state === 'active') {
        refreshNativeState();
      }
    });

    return () => {
      netSub.remove();
      appSub.remove();
    };
  }, [refreshNativeState]);

  useEffect(() => {
    if (keepAwakeEnabled) {
      KeepAwake.activateKeepAwakeAsync('screenlingo-settings').catch(() => {});
    } else {
      KeepAwake.deactivateKeepAwake('screenlingo-settings').catch(() => {});
    }
  }, [keepAwakeEnabled]);

  const getLanguageName = useCallback(
    (code: string) => languages.find((l) => l.code === code)?.displayName ?? code.toUpperCase(),
    [languages]
  );

  const pairReady = useMemo(() => {
    if (settings.sourceLanguage === settings.targetLanguage) return true;
    return (
      downloadedModels.includes(settings.sourceLanguage) &&
      downloadedModels.includes(settings.targetLanguage)
    );
  }, [downloadedModels, settings.sourceLanguage, settings.targetLanguage]);

  const filteredLanguages = useMemo(() => {
    const q = pickerSearch.trim().toLowerCase();
    if (!q) return languages;
    return languages.filter(
      (l) => l.displayName.toLowerCase().includes(q) || l.code.toLowerCase().includes(q)
    );
  }, [languages, pickerSearch]);

  const handleCopy = async (text: string, id: string) => {
    if (!text) return;
    await Clipboard.setStringAsync(text);
    await triggerHaptic('success');
    setCopiedId(id);
    setTimeout(() => {
      setCopiedId((prev) => (prev === id ? null : prev));
    }, 1500);
  };

  const handleDownloadModels = async () => {
    if (!isOnline) {
      setModelError('You appear to be offline. Connect to download language packs.');
      return;
    }
    setIsDownloadingModels(true);
    setModelError(null);
    await triggerHaptic('light');
    try {
      await ScreenLingoNative.downloadPairModels(
        settings.sourceLanguage,
        settings.targetLanguage
      );
      await refreshNativeState();
      await triggerHaptic('success');
    } catch (e: any) {
      setModelError(e?.message ?? 'Failed to download offline models');
    } finally {
      setIsDownloadingModels(false);
    }
  };

  const handlePrewarm = async () => {
    setIsPrewarming(true);
    setPrewarmMessage(null);
    await triggerHaptic('light');
    try {
      await ScreenLingoNative.prewarm(settings.sourceLanguage, settings.targetLanguage);
      setPrewarmMessage('Translator warmed in memory (<1ms cache ready)');
      await triggerHaptic('success');
    } catch (e: any) {
      setPrewarmMessage(e?.message ?? 'Could not prewarm translator');
    } finally {
      setIsPrewarming(false);
    }
  };

  const handleDeleteModel = async (code: string) => {
    await triggerHaptic('light');
    try {
      await ScreenLingoNative.deleteLanguageModel(code);
      await refreshNativeState();
    } catch {
      // Ignore
    }
  };

  const handleTestTranslate = async () => {
    if (!testInput.trim()) return;
    setIsTesting(true);
    await triggerHaptic('light');
    try {
      const result = await ScreenLingoNative.translateText(
        testInput,
        settings.sourceLanguage,
        settings.targetLanguage
      );
      setTestOutput(result);
      setCacheStats(ScreenLingoNative.getCacheStats());
      await triggerHaptic('success');
    } catch (e: any) {
      setTestOutput(e?.message ?? 'Translation unavailable');
    } finally {
      setIsTesting(false);
    }
  };

  const handleAddGlossary = async () => {
    const src = glossarySource.trim();
    const tgt = glossaryTarget.trim();
    if (!src || !tgt) return;
    ScreenLingoNative.addGlossaryEntry(src, tgt);
    setGlossarySource('');
    setGlossaryTarget('');
    setGlossary(ScreenLingoNative.getGlossary());
    setCacheStats(ScreenLingoNative.getCacheStats());
    await triggerHaptic('success');
  };

  const handleAddExcludedPackage = async () => {
    const pkg = excludeInput.trim();
    if (!pkg) return;
    ScreenLingoNative.addExcludedPackage(pkg);
    setExcludeInput('');
    setSettings(ScreenLingoNative.getSettings());
    await triggerHaptic('light');
  };

  const handleCheckForUpdates = async () => {
    if (!Updates.isEnabled) {
      setUpdateStatus({
        state: 'error',
        message: 'expo-updates is only active in compiled preview/production builds.',
      });
      return;
    }
    if (!isOnline) {
      setUpdateStatus({
        state: 'error',
        message: 'Offline: connect to the internet to check for OTA updates.',
      });
      return;
    }
    await triggerHaptic('light');
    setUpdateStatus({ state: 'checking', message: 'Checking for updates...' });
    try {
      const check = await Updates.checkForUpdateAsync();
      if (check.isAvailable) {
        setUpdateStatus({
          state: 'available',
          message: 'A new update is available! Tap "Download & Apply" to install it.',
        });
        await triggerHaptic('success');
      } else {
        setUpdateStatus({
          state: 'up-to-date',
          message: 'You are on the latest version.',
        });
      }
    } catch (e: any) {
      setUpdateStatus({
        state: 'error',
        message: e?.message ?? 'Could not check for updates.',
      });
    }
  };

  const handleFetchAndApplyUpdate = async () => {
    if (!Updates.isEnabled) return;
    await triggerHaptic('light');
    setUpdateStatus({ state: 'downloading', message: 'Downloading update...' });
    try {
      const fetched = await Updates.fetchUpdateAsync();
      if (fetched.isNew) {
        setUpdateStatus({ state: 'ready', message: 'Restarting app to apply update...' });
        await Updates.reloadAsync();
      } else {
        setUpdateStatus({ state: 'up-to-date', message: 'Already running the latest update.' });
      }
    } catch (e: any) {
      setUpdateStatus({
        state: 'error',
        message: e?.message ?? 'Failed to download update.',
      });
    }
  };

  const renderTranslateTab = () => (
    <>
      {/* 1. Accessibility Service Card */}
      <View style={[styles.card, serviceActive ? styles.cardSuccess : styles.cardWarning]}>
        <View style={styles.cardHeaderRow}>
          <Text style={styles.cardTitle}>
            {serviceActive ? 'Live Screen Overlay Active' : 'Enable Accessibility Service'}
          </Text>
          <View style={[styles.pillBadge, serviceActive ? styles.pillSuccess : styles.pillWarn]}>
            <Text style={styles.pillBadgeText}>{serviceActive ? 'ACTIVE' : 'SETUP'}</Text>
          </View>
        </View>
        <Text style={styles.cardDesc}>
          {serviceActive
            ? 'Switch to any app to read. ScreenLingo extracts native text in <15ms and falls back to OCR for manga, images, and games.'
            : 'ScreenLingo needs Accessibility permission to read screen text and draw touch-through translation overlays over other apps.'}
        </Text>
        <Pressable
          style={styles.primaryButton}
          onPress={() => {
            triggerHaptic('light');
            ScreenLingoNative.openAccessibilitySettings();
          }}
        >
          <Text style={styles.primaryButtonText}>
            {serviceActive ? 'Open Accessibility Settings' : 'Enable ScreenLingo'}
          </Text>
        </Pressable>
      </View>

      {/* 2. Language Pair & Engine Prewarm */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>Language Pair</Text>
        <View style={styles.langRow}>
          <Pressable
            style={styles.langButton}
            onPress={() => {
              triggerHaptic('light');
              setPickerSearch('');
              setPickerTarget('source');
            }}
          >
            <Text style={styles.langLabel}>From</Text>
            <Text style={styles.langValue}>{getLanguageName(settings.sourceLanguage)}</Text>
          </Pressable>

          <Pressable
            style={styles.swapButton}
            onPress={() => {
              triggerHaptic('light');
              ScreenLingoNative.swapLanguages();
              setSettings(ScreenLingoNative.getSettings());
            }}
          >
            <Text style={styles.swapText}>⇄</Text>
          </Pressable>

          <Pressable
            style={styles.langButton}
            onPress={() => {
              triggerHaptic('light');
              setPickerSearch('');
              setPickerTarget('target');
            }}
          >
            <Text style={styles.langLabel}>To</Text>
            <Text style={styles.langValue}>{getLanguageName(settings.targetLanguage)}</Text>
          </Pressable>
        </View>

        {deviceLanguageCode && deviceLanguageCode !== settings.targetLanguage && (
          <Pressable
            style={styles.localeHintBtn}
            onPress={() => {
              triggerHaptic('success');
              ScreenLingoNative.setTargetLanguage(deviceLanguageCode);
              setSettings(ScreenLingoNative.getSettings());
            }}
          >
            <Text style={styles.localeHintText}>
              Use device language ({getLanguageName(deviceLanguageCode)}) as target
            </Text>
          </Pressable>
        )}

        <View style={styles.rowBetween}>
          <View style={[styles.statusChip, pairReady ? styles.readyBadge : styles.warnBadge]}>
            <Text style={pairReady ? styles.readyBadgeText : styles.warnBadgeText}>
              {pairReady ? '100% Offline Ready' : 'Models Needed (See Offline Packs)'}
            </Text>
          </View>
          <Pressable
            style={[styles.miniBtn, isPrewarming && styles.disabledButton]}
            disabled={isPrewarming}
            onPress={handlePrewarm}
          >
            <Text style={styles.miniBtnText}>{isPrewarming ? 'Warming...' : 'Pre-warm'}</Text>
          </Pressable>
        </View>
        {prewarmMessage ? <Text style={styles.hintText}>{prewarmMessage}</Text> : null}
      </View>

      {/* 3. Capture Mode */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>Capture Engine</Text>
        <View style={styles.segmentRow}>
          {CAPTURE_MODES.map((mode) => {
            const active = settings.captureMode === mode.value;
            return (
              <Pressable
                key={mode.value}
                style={[styles.segmentBtn, active && styles.segmentBtnActive]}
                onPress={() => {
                  triggerHaptic('light');
                  ScreenLingoNative.setCaptureMode(mode.value);
                  setSettings(ScreenLingoNative.getSettings());
                }}
              >
                <Text style={[styles.segmentText, active && styles.segmentTextActive]}>
                  {mode.label}
                </Text>
              </Pressable>
            );
          })}
        </View>
        <Text style={styles.rowSub}>
          {CAPTURE_MODES.find((m) => m.value === settings.captureMode)?.desc}
        </Text>
      </View>

      {/* 4. Quick Offline Test */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>Quick Offline Test</Text>
        <TextInput
          style={styles.input}
          placeholder={`Enter text in ${getLanguageName(settings.sourceLanguage)}`}
          placeholderTextColor="#6b7280"
          value={testInput}
          onChangeText={setTestInput}
          multiline
        />
        <View style={styles.updateBtnRow}>
          <Pressable
            style={[
              styles.secondaryButton,
              { flex: 1 },
              (!testInput.trim() || isTesting) && styles.disabledButton,
            ]}
            disabled={!testInput.trim() || isTesting}
            onPress={handleTestTranslate}
          >
            <Text style={styles.secondaryButtonText}>
              {isTesting ? 'Translating...' : 'Translate Offline'}
            </Text>
          </Pressable>
          {testOutput ? (
            <Pressable
              style={styles.copyButton}
              onPress={() => handleCopy(testOutput, 'quick-test')}
            >
              <Text style={styles.copyButtonText}>
                {copiedId === 'quick-test' ? 'Copied' : 'Copy'}
              </Text>
            </Pressable>
          ) : null}
        </View>
        {testOutput ? <Text style={styles.testResult}>{testOutput}</Text> : null}
      </View>
    </>
  );

  const renderHistoryAndGlossaryTab = () => (
    <>
      {/* Custom Offline Glossary */}
      <View style={styles.card}>
        <View style={styles.cardHeaderRow}>
          <Text style={styles.cardTitle}>Custom Offline Glossary</Text>
          {glossary.length > 0 && (
            <Pressable
              onPress={() => {
                triggerHaptic('light');
                ScreenLingoNative.clearGlossary();
                setGlossary([]);
                setCacheStats(ScreenLingoNative.getCacheStats());
              }}
            >
              <Text style={styles.dangerLink}>Clear All</Text>
            </Pressable>
          )}
        </View>
        <Text style={styles.cardDesc}>
          Lock exact translations for character names, manga terms, or jargon. Applied before &
          after offline translation.
        </Text>

        <View style={styles.glossaryInputRow}>
          <TextInput
            style={[styles.input, { flex: 1 }]}
            placeholder="Source term"
            placeholderTextColor="#6b7280"
            value={glossarySource}
            onChangeText={setGlossarySource}
          />
          <TextInput
            style={[styles.input, { flex: 1 }]}
            placeholder="Target term"
            placeholderTextColor="#6b7280"
            value={glossaryTarget}
            onChangeText={setGlossaryTarget}
          />
        </View>
        <Pressable
          style={[
            styles.primaryButton,
            (!glossarySource.trim() || !glossaryTarget.trim()) && styles.disabledButton,
          ]}
          disabled={!glossarySource.trim() || !glossaryTarget.trim()}
          onPress={handleAddGlossary}
        >
          <Text style={styles.primaryButtonText}>Add Glossary Term</Text>
        </Pressable>

        {glossary.length === 0 ? (
          <Text style={styles.emptyText}>No custom terms yet.</Text>
        ) : (
          <View style={styles.listStack}>
            {glossary.map((item) => (
              <View key={item.source} style={styles.glossaryRow}>
                <View style={{ flex: 1 }}>
                  <Text style={styles.glossaryPair}>
                    {item.source} → <Text style={styles.glossaryTarget}>{item.target}</Text>
                  </Text>
                </View>
                <Pressable
                  onPress={() => {
                    triggerHaptic('light');
                    ScreenLingoNative.removeGlossaryEntry(item.source);
                    setGlossary(ScreenLingoNative.getGlossary());
                    setCacheStats(ScreenLingoNative.getCacheStats());
                  }}
                >
                  <Text style={styles.chipRemove}>✕</Text>
                </Pressable>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* Translation History */}
      <View style={styles.card}>
        <View style={styles.cardHeaderRow}>
          <Text style={styles.cardTitle}>Translation History ({history.length})</Text>
          {history.length > 0 && (
            <Pressable
              onPress={() => {
                triggerHaptic('light');
                ScreenLingoNative.clearTranslationHistory();
                setHistory([]);
              }}
            >
              <Text style={styles.dangerLink}>Clear</Text>
            </Pressable>
          )}
        </View>

        {history.length === 0 ? (
          <Text style={styles.emptyText}>
            Recent screen translations will appear here (latest 80 entries).
          </Text>
        ) : (
          <View style={styles.listStack}>
            {history.slice(0, 30).map((entry, idx) => {
              const id = `${entry.timestamp}-${idx}`;
              return (
                <View key={id} style={styles.historyItem}>
                  <View style={styles.rowBetween}>
                    <Text style={styles.historyMeta}>
                      {entry.sourceLanguage.toUpperCase()} → {entry.targetLanguage.toUpperCase()} •{' '}
                      {new Date(entry.timestamp).toLocaleTimeString([], {
                        hour: '2-digit',
                        minute: '2-digit',
                      })}
                    </Text>
                    <Pressable onPress={() => handleCopy(entry.translated, id)}>
                      <Text style={styles.copyLink}>
                        {copiedId === id ? 'Copied ✓' : 'Copy'}
                      </Text>
                    </Pressable>
                  </View>
                  <Text style={styles.historyOriginal}>{entry.original}</Text>
                  <Text style={styles.historyTranslated}>{entry.translated}</Text>
                </View>
              );
            })}
          </View>
        )}
      </View>
    </>
  );

  const renderOfflinePacksTab = () => (
    <>
      <View style={styles.card}>
        <View style={styles.cardHeaderRow}>
          <Text style={styles.cardTitle}>Offline Language Packs</Text>
          <View style={[styles.pillBadge, isOnline ? styles.pillSuccess : styles.pillWarn]}>
            <Text style={styles.pillBadgeText}>{isOnline ? 'ONLINE' : 'OFFLINE'}</Text>
          </View>
        </View>
        <Text style={styles.cardDesc}>
          Selected pair: {getLanguageName(settings.sourceLanguage)} →{' '}
          {getLanguageName(settings.targetLanguage)}
        </Text>

        {pairReady ? (
          <View style={styles.readyBadge}>
            <Text style={styles.readyBadgeText}>Ready for 100% offline translation</Text>
          </View>
        ) : (
          <Pressable
            style={[styles.primaryButton, isDownloadingModels && styles.disabledButton]}
            disabled={isDownloadingModels}
            onPress={handleDownloadModels}
          >
            {isDownloadingModels ? (
              <ActivityIndicator color="#fff" />
            ) : (
              <Text style={styles.primaryButtonText}>Download Offline Models (~30 MB)</Text>
            )}
          </Pressable>
        )}

        {modelError ? <Text style={styles.errorText}>{modelError}</Text> : null}

        {downloadedModels.length > 0 && (
          <View style={styles.chipsWrap}>
            {downloadedModels.map((code) => (
              <View key={code} style={styles.chip}>
                <Text style={styles.chipText}>{getLanguageName(code)}</Text>
                {code !== 'en' && (
                  <Pressable onPress={() => handleDeleteModel(code)}>
                    <Text style={styles.chipRemove}> ✕</Text>
                  </Pressable>
                )}
              </View>
            ))}
          </View>
        )}
      </View>

      {/* Cache & Performance Stats */}
      <View style={styles.card}>
        <View style={styles.cardHeaderRow}>
          <Text style={styles.cardTitle}>Persistent Cache & Stats</Text>
          <Pressable
            onPress={async () => {
              await triggerHaptic('light');
              await ScreenLingoNative.clearCache();
              setCacheStats(ScreenLingoNative.getCacheStats());
            }}
          >
            <Text style={styles.dangerLink}>Clear Cache</Text>
          </Pressable>
        </View>

        {cacheStats ? (
          <View style={styles.statsGrid}>
            <View style={styles.statBox}>
              <Text style={styles.statValue}>
                {cacheStats.size}/{cacheStats.maxSize}
              </Text>
              <Text style={styles.statLabel}>Cached Phrases</Text>
            </View>
            <View style={styles.statBox}>
              <Text style={styles.statValue}>{Math.round(cacheStats.hitRate * 100)}%</Text>
              <Text style={styles.statLabel}>Cache Hit Rate</Text>
            </View>
            <View style={styles.statBox}>
              <Text style={styles.statValue}>
                {(cacheStats.diskCacheBytes / 1024).toFixed(1)} KB
              </Text>
              <Text style={styles.statLabel}>Disk Cache</Text>
            </View>
            <View style={styles.statBox}>
              <Text style={styles.statValue}>{cacheStats.glossarySize}</Text>
              <Text style={styles.statLabel}>Glossary Terms</Text>
            </View>
          </View>
        ) : (
          <Text style={styles.emptyText}>Loading cache metrics...</Text>
        )}
      </View>
    </>
  );

  const renderSettingsTab = () => (
    <>
      {/* Overlay Appearance & Behavior */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>Reading Overlay</Text>

        <View style={styles.switchRow}>
          <View style={{ flex: 1, paddingRight: 12 }}>
            <Text style={styles.rowLabel}>Auto-translate while reading</Text>
            <Text style={styles.rowSub}>Updates automatically after scrolling stops</Text>
          </View>
          <Switch
            value={settings.autoTranslate}
            onValueChange={(val) => {
              triggerHaptic('light');
              ScreenLingoNative.setAutoTranslate(val);
              setSettings(ScreenLingoNative.getSettings());
            }}
          />
        </View>

        <View style={styles.switchRow}>
          <View style={{ flex: 1, paddingRight: 12 }}>
            <Text style={styles.rowLabel}>Pause overlay translation</Text>
            <Text style={styles.rowSub}>Temporarily pause live captures</Text>
          </View>
          <Switch
            value={settings.isPaused}
            onValueChange={(val) => {
              triggerHaptic('light');
              ScreenLingoNative.setPaused(val);
              setSettings(ScreenLingoNative.getSettings());
            }}
          />
        </View>

        <View style={styles.switchRow}>
          <View style={{ flex: 1, paddingRight: 12 }}>
            <Text style={styles.rowLabel}>Center-align text (Manga / Comics)</Text>
            <Text style={styles.rowSub}>Centers translated text inside speech bubbles</Text>
          </View>
          <Switch
            value={settings.centerAlignText}
            onValueChange={(val) => {
              triggerHaptic('light');
              ScreenLingoNative.setCenterAlignText(val);
              setSettings(ScreenLingoNative.getSettings());
            }}
          />
        </View>

        <Text style={[styles.rowLabel, { marginTop: 6 }]}>Text Replacement Style</Text>
        <View style={styles.segmentRow}>
          {(['ADAPTIVE', 'HIGH_CONTRAST'] as OverlayStyle[]).map((styleOption) => {
            const active = settings.overlayStyle === styleOption;
            return (
              <Pressable
                key={styleOption}
                style={[styles.segmentBtn, active && styles.segmentBtnActive]}
                onPress={() => {
                  triggerHaptic('light');
                  ScreenLingoNative.setOverlayStyle(styleOption);
                  setSettings(ScreenLingoNative.getSettings());
                }}
              >
                <Text style={[styles.segmentText, active && styles.segmentTextActive]}>
                  {styleOption === 'ADAPTIVE' ? 'Adaptive Blend' : 'High Contrast'}
                </Text>
              </Pressable>
            );
          })}
        </View>

        <Text style={[styles.rowLabel, { marginTop: 6 }]}>
          Overlay Opacity: {Math.round(settings.overlayOpacity * 100)}%
        </Text>
        <View style={styles.segmentRow}>
          {[0.75, 0.88, 0.96, 1.0].map((op) => {
            const active = Math.abs(settings.overlayOpacity - op) < 0.03;
            return (
              <Pressable
                key={op}
                style={[styles.segmentBtn, active && styles.segmentBtnActive]}
                onPress={() => {
                  triggerHaptic('light');
                  ScreenLingoNative.setOverlayOpacity(op);
                  setSettings(ScreenLingoNative.getSettings());
                }}
              >
                <Text style={[styles.segmentText, active && styles.segmentTextActive]}>
                  {Math.round(op * 100)}%
                </Text>
              </Pressable>
            );
          })}
        </View>

        <Text style={[styles.rowLabel, { marginTop: 6 }]}>
          Font Scale: {settings.fontScale.toFixed(2)}x
        </Text>
        <View style={styles.segmentRow}>
          {FONT_SCALES.map((scale) => {
            const active = Math.abs(settings.fontScale - scale) < 0.04;
            return (
              <Pressable
                key={scale}
                style={[styles.segmentBtn, active && styles.segmentBtnActive]}
                onPress={() => {
                  triggerHaptic('light');
                  ScreenLingoNative.setFontScale(scale);
                  setSettings(ScreenLingoNative.getSettings());
                }}
              >
                <Text style={[styles.segmentText, active && styles.segmentTextActive]}>
                  {scale}x
                </Text>
              </Pressable>
            );
          })}
        </View>
      </View>

      {/* Excluded Packages */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>Excluded Apps</Text>
        <Text style={styles.cardDesc}>
          Skip auto-translation when these Android package names are in the foreground.
        </Text>
        <View style={styles.updateBtnRow}>
          <TextInput
            style={[styles.input, { flex: 1 }]}
            placeholder="e.g. com.android.chrome"
            placeholderTextColor="#6b7280"
            value={excludeInput}
            onChangeText={setExcludeInput}
            autoCapitalize="none"
          />
          <Pressable
            style={[styles.secondaryButton, !excludeInput.trim() && styles.disabledButton]}
            disabled={!excludeInput.trim()}
            onPress={handleAddExcludedPackage}
          >
            <Text style={styles.secondaryButtonText}>Add</Text>
          </Pressable>
        </View>
        {settings.excludedPackages.length > 0 && (
          <View style={styles.chipsWrap}>
            {settings.excludedPackages.map((pkg) => (
              <View key={pkg} style={styles.chip}>
                <Text style={styles.chipText}>{pkg}</Text>
                <Pressable
                  onPress={() => {
                    triggerHaptic('light');
                    ScreenLingoNative.removeExcludedPackage(pkg);
                    setSettings(ScreenLingoNative.getSettings());
                  }}
                >
                  <Text style={styles.chipRemove}> ✕</Text>
                </Pressable>
              </View>
            ))}
          </View>
        )}
      </View>

      {/* Device & Display */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>Device & Display</Text>
        <View style={styles.switchRow}>
          <View style={{ flex: 1, paddingRight: 12 }}>
            <Text style={styles.rowLabel}>Keep screen awake</Text>
            <Text style={styles.rowSub}>Prevents sleep while testing or configuring</Text>
          </View>
          <Switch
            value={keepAwakeEnabled}
            onValueChange={(val) => {
              triggerHaptic('light');
              setKeepAwakeEnabled(val);
            }}
          />
        </View>
      </View>

      {/* In-App Manual OTA Update */}
      <View style={styles.card}>
        <Text style={styles.cardTitle}>In-App Manual Update</Text>
        <Text style={styles.cardDesc}>
          Channel: {Updates.channel ?? 'local'} • Runtime: {Updates.runtimeVersion ?? 'dev'}
        </Text>
        <Text style={styles.updateMessage}>{updateStatus.message}</Text>

        <View style={styles.updateBtnRow}>
          <Pressable
            style={[
              styles.secondaryButton,
              { flex: 1 },
              (updateStatus.state === 'checking' || updateStatus.state === 'downloading') &&
                styles.disabledButton,
            ]}
            disabled={updateStatus.state === 'checking' || updateStatus.state === 'downloading'}
            onPress={handleCheckForUpdates}
          >
            <Text style={styles.secondaryButtonText}>
              {updateStatus.state === 'checking' ? 'Checking...' : 'Check for Updates'}
            </Text>
          </Pressable>

          {updateStatus.state === 'available' && (
            <Pressable
              style={[styles.primaryButton, { flex: 1 }]}
              onPress={handleFetchAndApplyUpdate}
            >
              <Text style={styles.primaryButtonText}>Download & Apply</Text>
            </Pressable>
          )}
        </View>
      </View>
    </>
  );

  return (
    <SafeAreaView style={styles.safeArea}>
      <StatusBar style="light" />
      <View style={styles.headerBar}>
        <View>
          <Text style={styles.title}>ScreenLingo</Text>
          <Text style={styles.subtitle}>Offline Hybrid Screen Translator</Text>
        </View>
        <View style={[styles.pillBadge, isOnline ? styles.pillSuccess : styles.pillWarn]}>
          <Text style={styles.pillBadgeText}>{isOnline ? 'Online' : 'Offline'}</Text>
        </View>
      </View>

      {/* Top Navigation Tabs */}
      <View style={styles.tabBar}>
        {TABS.map((tab) => {
          const active = activeTab === tab.key;
          return (
            <Pressable
              key={tab.key}
              style={[styles.tabItem, active && styles.tabItemActive]}
              onPress={() => {
                triggerHaptic('light');
                setActiveTab(tab.key);
                refreshNativeState();
              }}
            >
              <Text style={[styles.tabText, active && styles.tabTextActive]} numberOfLines={1}>
                {tab.label}
              </Text>
            </Pressable>
          );
        })}
      </View>

      <ScrollView contentContainerStyle={styles.container}>
        {activeTab === 'translate' && renderTranslateTab()}
        {activeTab === 'history' && renderHistoryAndGlossaryTab()}
        {activeTab === 'packs' && renderOfflinePacksTab()}
        {activeTab === 'settings' && renderSettingsTab()}
      </ScrollView>

      {/* Language Picker Modal */}
      <Modal
        visible={pickerTarget !== null}
        animationType="slide"
        transparent
        onRequestClose={() => setPickerTarget(null)}
      >
        <View style={styles.modalBackdrop}>
          <View style={styles.modalContent}>
            <View style={styles.modalHeader}>
              <Text style={styles.modalTitle}>
                Select {pickerTarget === 'source' ? 'Source' : 'Target'} Language
              </Text>
              <Pressable onPress={() => setPickerTarget(null)}>
                <Text style={styles.modalClose}>Close</Text>
              </Pressable>
            </View>
            <TextInput
              style={styles.input}
              placeholder="Search languages..."
              placeholderTextColor="#6b7280"
              value={pickerSearch}
              onChangeText={setPickerSearch}
            />
            <FlatList
              data={filteredLanguages}
              keyExtractor={(item) => item.code}
              renderItem={({ item }) => (
                <Pressable
                  style={styles.modalItem}
                  onPress={() => {
                    triggerHaptic('light');
                    if (pickerTarget === 'source') {
                      ScreenLingoNative.setSourceLanguage(item.code);
                    } else {
                      ScreenLingoNative.setTargetLanguage(item.code);
                    }
                    setSettings(ScreenLingoNative.getSettings());
                    setPickerTarget(null);
                  }}
                >
                  <Text style={styles.modalItemText}>
                    {item.displayName} ({item.code})
                  </Text>
                </Pressable>
              )}
            />
          </View>
        </View>
      </Modal>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safeArea: { flex: 1, backgroundColor: '#090D16' },
  headerBar: {
    paddingHorizontal: 16,
    paddingTop: 10,
    paddingBottom: 8,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  title: { fontSize: 26, fontWeight: '800', color: '#f9fafb', letterSpacing: -0.4 },
  subtitle: { fontSize: 12, color: '#94a3b8', marginTop: 1 },
  tabBar: {
    flexDirection: 'row',
    paddingHorizontal: 12,
    paddingBottom: 8,
    gap: 6,
  },
  tabItem: {
    flex: 1,
    paddingVertical: 8,
    paddingHorizontal: 6,
    borderRadius: 10,
    backgroundColor: '#111827',
    borderWidth: 1,
    borderColor: '#1f2937',
    alignItems: 'center',
  },
  tabItemActive: {
    backgroundColor: '#6366f1',
    borderColor: '#6366f1',
  },
  tabText: { fontSize: 11, fontWeight: '600', color: '#9ca3af' },
  tabTextActive: { color: '#ffffff' },
  container: { padding: 16, gap: 14, paddingBottom: 40 },
  card: {
    backgroundColor: '#131a2a',
    borderRadius: 16,
    padding: 16,
    borderWidth: 1,
    borderColor: '#232d45',
    gap: 10,
  },
  cardHeaderRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  cardSuccess: { borderColor: 'rgba(16,185,129,0.5)', backgroundColor: 'rgba(16,185,129,0.08)' },
  cardWarning: { borderColor: 'rgba(245,158,11,0.5)', backgroundColor: 'rgba(245,158,11,0.08)' },
  cardTitle: { fontSize: 17, fontWeight: '700', color: '#f9fafb' },
  cardDesc: { fontSize: 13, color: '#cbd5e1', lineHeight: 19 },
  pillBadge: { paddingHorizontal: 8, paddingVertical: 3, borderRadius: 999 },
  pillSuccess: { backgroundColor: 'rgba(16,185,129,0.2)' },
  pillWarn: { backgroundColor: 'rgba(245,158,11,0.2)' },
  pillBadgeText: { fontSize: 11, fontWeight: '700', color: '#f8fafc' },
  primaryButton: {
    backgroundColor: '#6366f1',
    paddingVertical: 12,
    paddingHorizontal: 16,
    borderRadius: 10,
    alignItems: 'center',
  },
  primaryButtonText: { color: '#ffffff', fontWeight: '700', fontSize: 14 },
  secondaryButton: {
    backgroundColor: '#1e293b',
    borderWidth: 1,
    borderColor: '#334155',
    paddingVertical: 11,
    paddingHorizontal: 14,
    borderRadius: 10,
    alignItems: 'center',
    justifyContent: 'center',
  },
  secondaryButtonText: { color: '#f3f4f6', fontWeight: '600', fontSize: 14 },
  copyButton: {
    backgroundColor: '#312e81',
    borderWidth: 1,
    borderColor: '#4f46e5',
    paddingVertical: 11,
    paddingHorizontal: 14,
    borderRadius: 10,
    justifyContent: 'center',
  },
  copyButtonText: { color: '#e0e7ff', fontWeight: '700', fontSize: 13 },
  disabledButton: { opacity: 0.5 },
  langRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  langButton: {
    flex: 1,
    backgroundColor: '#1e293b',
    borderRadius: 10,
    padding: 10,
    borderWidth: 1,
    borderColor: '#334155',
  },
  langLabel: { fontSize: 11, color: '#9ca3af' },
  langValue: { fontSize: 14, fontWeight: '600', color: '#f9fafb', marginTop: 2 },
  swapButton: {
    width: 40,
    height: 40,
    borderRadius: 20,
    backgroundColor: '#1e293b',
    alignItems: 'center',
    justifyContent: 'center',
  },
  swapText: { color: '#f9fafb', fontSize: 18, fontWeight: '700' },
  localeHintBtn: {
    backgroundColor: 'rgba(99,102,241,0.14)',
    borderWidth: 1,
    borderColor: 'rgba(99,102,241,0.35)',
    borderRadius: 8,
    paddingVertical: 7,
    paddingHorizontal: 10,
  },
  localeHintText: { color: '#a5b4fc', fontSize: 12, fontWeight: '600' },
  rowBetween: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  statusChip: { flex: 1, padding: 9, borderRadius: 8 },
  readyBadge: { backgroundColor: 'rgba(16,185,129,0.15)', padding: 10, borderRadius: 8 },
  warnBadge: { backgroundColor: 'rgba(245,158,11,0.15)', padding: 10, borderRadius: 8 },
  readyBadgeText: { color: '#34d399', fontSize: 12, fontWeight: '600' },
  warnBadgeText: { color: '#fbbf24', fontSize: 12, fontWeight: '600' },
  miniBtn: {
    backgroundColor: '#1e293b',
    borderWidth: 1,
    borderColor: '#475569',
    paddingVertical: 9,
    paddingHorizontal: 12,
    borderRadius: 8,
  },
  miniBtnText: { color: '#e2e8f0', fontSize: 12, fontWeight: '700' },
  hintText: { color: '#93c5fd', fontSize: 12 },
  errorText: { color: '#f87171', fontSize: 13 },
  chipsWrap: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, marginTop: 4 },
  chip: {
    flexDirection: 'row',
    alignItems: 'center',
    backgroundColor: '#1e293b',
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 999,
    borderWidth: 1,
    borderColor: '#334155',
  },
  chipText: { color: '#e5e7eb', fontSize: 12, fontWeight: '600' },
  chipRemove: { color: '#f87171', fontSize: 12, fontWeight: '700' },
  switchRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  rowLabel: { fontSize: 14, fontWeight: '600', color: '#f3f4f6' },
  rowSub: { fontSize: 12, color: '#9ca3af', marginTop: 2 },
  segmentRow: { flexDirection: 'row', gap: 8, flexWrap: 'wrap' },
  segmentBtn: {
    paddingVertical: 8,
    paddingHorizontal: 12,
    borderRadius: 8,
    backgroundColor: '#1e293b',
    borderWidth: 1,
    borderColor: '#334155',
  },
  segmentBtnActive: { backgroundColor: '#6366f1', borderColor: '#6366f1' },
  segmentText: { color: '#cbd5e1', fontSize: 13, fontWeight: '600' },
  segmentTextActive: { color: '#ffffff' },
  input: {
    backgroundColor: '#090D16',
    borderWidth: 1,
    borderColor: '#334155',
    borderRadius: 10,
    padding: 12,
    color: '#f9fafb',
    fontSize: 14,
  },
  testResult: { color: '#a5b4fc', fontSize: 15, fontWeight: '600', marginTop: 4 },
  glossaryInputRow: { flexDirection: 'row', gap: 8 },
  listStack: { gap: 8, marginTop: 4 },
  glossaryRow: {
    flexDirection: 'row',
    alignItems: 'center',
    backgroundColor: '#0f172a',
    padding: 10,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: '#1e293b',
  },
  glossaryPair: { color: '#cbd5e1', fontSize: 13, fontWeight: '600' },
  glossaryTarget: { color: '#818cf8' },
  historyItem: {
    backgroundColor: '#0f172a',
    padding: 12,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: '#1e293b',
    gap: 4,
  },
  historyMeta: { color: '#64748b', fontSize: 11, fontWeight: '600' },
  historyOriginal: { color: '#94a3b8', fontSize: 12 },
  historyTranslated: { color: '#f8fafc', fontSize: 14, fontWeight: '600' },
  copyLink: { color: '#818cf8', fontSize: 12, fontWeight: '700' },
  dangerLink: { color: '#f87171', fontSize: 13, fontWeight: '600' },
  emptyText: { color: '#64748b', fontSize: 13 },
  statsGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  statBox: {
    width: '48%',
    backgroundColor: '#0f172a',
    padding: 12,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: '#1e293b',
  },
  statValue: { color: '#f9fafb', fontSize: 18, fontWeight: '800' },
  statLabel: { color: '#94a3b8', fontSize: 11, marginTop: 2 },
  updateMessage: { color: '#e2e8f0', fontSize: 13, fontWeight: '500' },
  updateBtnRow: { flexDirection: 'row', gap: 10, marginTop: 4 },
  modalBackdrop: {
    flex: 1,
    backgroundColor: 'rgba(0,0,0,0.7)',
    justifyContent: 'flex-end',
  },
  modalContent: {
    backgroundColor: '#131a2a',
    borderTopLeftRadius: 20,
    borderTopRightRadius: 20,
    padding: 16,
    maxHeight: '78%',
    gap: 12,
  },
  modalHeader: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  modalTitle: { fontSize: 17, fontWeight: '700', color: '#f9fafb' },
  modalClose: { color: '#818cf8', fontSize: 15, fontWeight: '600' },
  modalItem: { paddingVertical: 12, borderBottomWidth: 1, borderBottomColor: '#1e293b' },
  modalItemText: { color: '#f3f4f6', fontSize: 15 },
});
