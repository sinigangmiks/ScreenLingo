import { requireNativeModule } from 'expo';

export type OverlayStyle = 'ADAPTIVE' | 'HIGH_CONTRAST';
export type CaptureMode = 'HYBRID' | 'OCR_ONLY' | 'NATIVE_TREE';

export interface ScreenLingoSettings {
  sourceLanguage: string;
  targetLanguage: string;
  autoTranslate: boolean;
  overlayStyle: OverlayStyle;
  overlayOpacity: number;
  isPaused: boolean;
  isOverlayHidden: boolean;
  captureMode: CaptureMode;
  fontScale: number;
  centerAlignText: boolean;
  excludedPackages: string[];
}

export interface LanguageItem {
  code: string;
  displayName: string;
  script: string;
}

export interface TranslationHistoryEntry {
  original: string;
  translated: string;
  sourceLanguage: string;
  targetLanguage: string;
  timestamp: number;
}

export interface GlossaryEntry {
  source: string;
  target: string;
}

export interface CacheStats {
  size: number;
  maxSize: number;
  hits: number;
  misses: number;
  hitRate: number;
  glossarySize: number;
  diskCacheBytes: number;
}

interface ScreenLingoNativeModuleType {
  isServiceRunning(): boolean;
  openAccessibilitySettings(): void;
  getSettings(): ScreenLingoSettings;
  setSourceLanguage(code: string): void;
  setTargetLanguage(code: string): void;
  swapLanguages(): void;
  setAutoTranslate(enabled: boolean): void;
  setOverlayStyle(style: OverlayStyle): void;
  setOverlayOpacity(opacity: number): void;
  setPaused(paused: boolean): void;
  setCaptureMode(mode: CaptureMode): void;
  setFontScale(scale: number): void;
  setCenterAlignText(center: boolean): void;
  setExcludedPackages(packages: string[]): void;
  addExcludedPackage(packageName: string): void;
  removeExcludedPackage(packageName: string): void;
  getTranslationHistory(): TranslationHistoryEntry[];
  clearTranslationHistory(): void;
  getGlossary(): GlossaryEntry[];
  setGlossary(entries: Record<string, string>): void;
  addGlossaryEntry(source: string, target: string): void;
  removeGlossaryEntry(source: string): void;
  clearGlossary(): void;
  getCacheStats(): CacheStats;
  clearCache(): Promise<boolean>;
  prewarm(sourceLang: string, targetLang: string): Promise<boolean>;
  getAllLanguages(): LanguageItem[];
  getDownloadedModels(): Promise<string[]>;
  downloadPairModels(sourceLang: string, targetLang: string): Promise<boolean>;
  deleteLanguageModel(languageCode: string): Promise<boolean>;
  translateText(text: string, sourceLang: string, targetLang: string): Promise<string>;
}

const ScreenLingoNative = requireNativeModule<ScreenLingoNativeModuleType>('ScreenLingoNative');

export default ScreenLingoNative;
