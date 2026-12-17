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
import * as Updates from 'expo-updates';
import ScreenLingoNative, {
  LanguageItem,
  OverlayStyle,
  ScreenLingoSettings,
} from './modules/screen-lingo-native';

type UpdateStatus =
  | { state: 'idle'; message: string }
  | { state: 'checking'; message: string }
  | { state: 'available'; message: string }
  | { state: 'downloading'; message: string }
  | { state: 'ready'; message: string }
  | { state: 'up-to-date'; message: string }
  | { state: 'error'; message: string };

export default function App() {
  const [serviceActive, setServiceActive] = useState<boolean>(false);
  const [settings, setSettings] = useState<ScreenLingoSettings>(() =>
    ScreenLingoNative.getSettings()
  );
  const [languages] = useState<LanguageItem[]>(() => ScreenLingoNative.getAllLanguages());
  const [downloadedModels, setDownloadedModels] = useState<string[]>([]);
  const [isDownloadingModels, setIsDownloadingModels] = useState(false);
  const [modelError, setModelError] = useState<string | null>(null);

  const [pickerTarget, setPickerTarget] = useState<'source' | 'target' | null>(null);
  const [pickerSearch, setPickerSearch] = useState('');

  const [testInput, setTestInput] = useState('');
  const [testOutput, setTestOutput] = useState('');
  const [isTesting, setIsTesting] = useState(false);

  const [updateStatus, setUpdateStatus] = useState<UpdateStatus>({
    state: 'idle',
    message: Updates.isEnabled
      ? 'Tap below to check for over-the-air updates.'
      : 'OTA updates are disabled in local dev mode (enabled in release/preview builds).',
  });

  const refreshNativeState = useCallback(async () => {
    try {
      setServiceActive(ScreenLingoNative.isServiceRunning());
      setSettings(ScreenLingoNative.getSettings());
      const models = await ScreenLingoNative.getDownloadedModels();
      setDownloadedModels(models);
    } catch {
      // Ignore transient refresh errors
    }
  }, []);

  useEffect(() => {
    refreshNativeState();
    const sub = AppState.addEventListener('change', (state) => {
      if (state === 'active') {
        refreshNativeState();
      }
    });
    return () => sub.remove();
  }, [refreshNativeState]);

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

  const handleDownloadModels = async () => {
    setIsDownloadingModels(true);
    setModelError(null);
    try {
      await ScreenLingoNative.downloadPairModels(
        settings.sourceLanguage,
        settings.targetLanguage
      );
      await refreshNativeState();
    } catch (e: any) {
      setModelError(e?.message ?? 'Failed to download offline models');
    } finally {
      setIsDownloadingModels(false);
    }
  };

  const handleDeleteModel = async (code: string) => {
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
    try {
      const result = await ScreenLingoNative.translateText(
        testInput,
        settings.sourceLanguage,
        settings.targetLanguage
      );
      setTestOutput(result);
    } catch (e: any) {
      setTestOutput(e?.message ?? 'Translation unavailable');
    } finally {
      setIsTesting(false);
    }
  };

  const handleCheckForUpdates = async () => {
    if (!Updates.isEnabled) {
      setUpdateStatus({
        state: 'error',
        message: 'expo-updates is only active in compiled preview/production builds.',
      });
      return;
    }
    setUpdateStatus({ state: 'checking', message: 'Checking for updates...' });
    try {
      const check = await Updates.checkForUpdateAsync();
      if (check.isAvailable) {
        setUpdateStatus({
          state: 'available',
          message: 'A new update is available! Tap "Download & Apply Update" to install it.',
        });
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

  return (
    <SafeAreaView style={styles.safeArea}>
      <StatusBar style="light" />
      <ScrollView contentContainerStyle={styles.container}>
        <View style={styles.header}>
          <Text style={styles.title}>ScreenLingo</Text>
          <Text style={styles.subtitle}>Offline Live Screen Translator (Expo + Kotlin)</Text>
        </View>

        {/* 1. Accessibility Service Card */}
        <View style={[styles.card, serviceActive ? styles.cardSuccess : styles.cardWarning]}>
          <Text style={styles.cardTitle}>
            {serviceActive ? 'Live Screen Overlay Active' : 'Enable Accessibility Service'}
          </Text>
          <Text style={styles.cardDesc}>
            {serviceActive
              ? 'Switch to any app to read. ScreenLingo replaces on-screen text with offline translations while your touches pass straight through.'
              : 'ScreenLingo needs Accessibility permission to read screen text and draw touch-through translation overlays over other apps.'}
          </Text>
          <Pressable
            style={styles.primaryButton}
            onPress={() => ScreenLingoNative.openAccessibilitySettings()}
          >
            <Text style={styles.primaryButtonText}>
              {serviceActive ? 'Accessibility Settings' : 'Enable ScreenLingo'}
            </Text>
          </Pressable>
        </View>

        {/* 2. Offline Languages Card */}
        <View style={styles.card}>
          <Text style={styles.cardTitle}>Offline Languages</Text>
          <View style={styles.langRow}>
            <Pressable
              style={styles.langButton}
              onPress={() => {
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
                ScreenLingoNative.swapLanguages();
                setSettings(ScreenLingoNative.getSettings());
              }}
            >
              <Text style={styles.swapText}>⇄</Text>
            </Pressable>

            <Pressable
              style={styles.langButton}
              onPress={() => {
                setPickerSearch('');
                setPickerTarget('target');
              }}
            >
              <Text style={styles.langLabel}>To</Text>
              <Text style={styles.langValue}>{getLanguageName(settings.targetLanguage)}</Text>
            </Pressable>
          </View>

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

        {/* 3. Reading Overlay Settings */}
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
                ScreenLingoNative.setAutoTranslate(val);
                setSettings(ScreenLingoNative.getSettings());
              }}
            />
          </View>

          <Text style={[styles.rowLabel, { marginTop: 12 }]}>Text Replacement Style</Text>
          <View style={styles.segmentRow}>
            {(['ADAPTIVE', 'HIGH_CONTRAST'] as OverlayStyle[]).map((styleOption) => {
              const active = settings.overlayStyle === styleOption;
              return (
                <Pressable
                  key={styleOption}
                  style={[styles.segmentBtn, active && styles.segmentBtnActive]}
                  onPress={() => {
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

          <Text style={[styles.rowLabel, { marginTop: 12 }]}>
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
          <Pressable
            style={[styles.secondaryButton, (!testInput.trim() || isTesting) && styles.disabledButton]}
            disabled={!testInput.trim() || isTesting}
            onPress={handleTestTranslate}
          >
            <Text style={styles.secondaryButtonText}>
              {isTesting ? 'Translating...' : 'Translate Offline'}
            </Text>
          </Pressable>
          {testOutput ? <Text style={styles.testResult}>{testOutput}</Text> : null}
        </View>

        {/* 5. In-App Manual Update (expo-updates) */}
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
  safeArea: { flex: 1, backgroundColor: '#0b0f19' },
  container: { padding: 16, gap: 14, paddingBottom: 36 },
  header: { marginBottom: 4 },
  title: { fontSize: 28, fontWeight: '800', color: '#f9fafb' },
  subtitle: { fontSize: 13, color: '#9ca3af', marginTop: 2 },
  card: {
    backgroundColor: '#131a2a',
    borderRadius: 16,
    padding: 16,
    borderWidth: 1,
    borderColor: '#232d45',
    gap: 10,
  },
  cardSuccess: { borderColor: 'rgba(16,185,129,0.5)', backgroundColor: 'rgba(16,185,129,0.08)' },
  cardWarning: { borderColor: 'rgba(245,158,11,0.5)', backgroundColor: 'rgba(245,158,11,0.08)' },
  cardTitle: { fontSize: 17, fontWeight: '700', color: '#f9fafb' },
  cardDesc: { fontSize: 13, color: '#cbd5e1', lineHeight: 19 },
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
  },
  secondaryButtonText: { color: '#f3f4f6', fontWeight: '600', fontSize: 14 },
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
  readyBadge: {
    backgroundColor: 'rgba(16,185,129,0.15)',
    padding: 10,
    borderRadius: 8,
  },
  readyBadgeText: { color: '#34d399', fontSize: 13, fontWeight: '600' },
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
    backgroundColor: '#0b0f19',
    borderWidth: 1,
    borderColor: '#334155',
    borderRadius: 10,
    padding: 12,
    color: '#f9fafb',
    fontSize: 14,
  },
  testResult: { color: '#a5b4fc', fontSize: 15, fontWeight: '600', marginTop: 4 },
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
