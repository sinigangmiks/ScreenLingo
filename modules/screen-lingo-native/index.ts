import { requireNativeModule } from 'expo';

export type OverlayStyle = 'ADAPTIVE' | 'HIGH_CONTRAST';

export interface ScreenLingoSettings {
  sourceLanguage: string;
  targetLanguage: string;
  autoTranslate: boolean;
  overlayStyle: OverlayStyle;
  overlayOpacity: number;
  isPaused: boolean;
  isOverlayHidden: boolean;
}

export interface LanguageItem {
  code: string;
  displayName: string;
  script: string;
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
  getAllLanguages(): LanguageItem[];
  getDownloadedModels(): Promise<string[]>;
  downloadPairModels(sourceLang: string, targetLang: string): Promise<boolean>;
  deleteLanguageModel(languageCode: string): Promise<boolean>;
  translateText(text: string, sourceLang: string, targetLang: string): Promise<string>;
}

const ScreenLingoNative = requireNativeModule<ScreenLingoNativeModuleType>('ScreenLingoNative');

export default ScreenLingoNative;
