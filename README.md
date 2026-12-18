# ScreenLingo

Offline live screen translator for Android, built with **Expo (React Native + Expo Modules API)**, **Kotlin**, **Android AccessibilityService**, and **on-device Google ML Kit**.

Repository: [github.com/sinigangmiks/ScreenLingo](https://github.com/sinigangmiks/ScreenLingo)

## Features
- **Hybrid Accessibility + OCR Instantaneous Mode**: Extracts visible native UI text and bounds directly via `AccessibilityNodeInfo` (`<15ms`, 100% text accuracy) and automatically falls back to `takeScreenshot()` + ML Kit OCR for manga, games, images, and WebViews. Supports **Hybrid**, **OCR Only**, and **Native Tree** capture modes.
- **Smart OCR & In-Place Text Replacement**: Reading-order block sorting, 1.5x upscaling for small/low-res text regions, multi-script fallback, median/mode perimeter background color sampling with WCAG luminance contrast text selection, customizable font scaling (`0.8x`–`1.4x`), and centered bubble alignment for manga/comics.
- **Persistent Offline Cache & Pre-warming**: Combines an in-memory `LruCache` with a persistent on-device disk cache so repeated phrases translate in `<1ms` offline across app restarts, backed by translator pre-warming.
- **Custom Offline Glossary**: Persist custom term, character name, and jargon overrides on-device so domain vocabulary is always translated with 100% accuracy.
- **Translation History**: Stores recent screen translations with timestamps and one-tap clipboard copy.
- **Touch-Passthrough Overlay**: Uses `TYPE_ACCESSIBILITY_OVERLAY` with `FLAG_NOT_TOUCHABLE` so all taps, swipes, and scrolling pass straight through to your underlying app.
- **Collapsible Edge-Snap Floating Pill**: Snaps to the nearest screen edge, collapses to an unobtrusive handle, and offers quick actions for **Translate Now**, **Pause/Resume Auto-Translate**, **Peek Original**, and **Toggle Bubble/Center Align**, plus per-app package exclusions.
- **100% Offline OCR & Translation**: Bundled ML Kit Text Recognition v2 (Latin, Japanese, Chinese, Korean, Devanagari) + downloadable on-device ML Kit Translation models (59+ languages).
- **In-App Manual OTA Updates**: Powered by `expo-updates` (`Updates.checkForUpdateAsync()`, `Updates.fetchUpdateAsync()`, `Updates.reloadAsync()`) directly from Settings.

## Expo Plugins & Native Stack
| Module / Plugin | Role in ScreenLingo |
| --- | --- |
| `expo-updates` | In-app manual OTA update checks, downloads, and reloads |
| `expo-haptics` | Tactile feedback for translation controls, copies, and toggles |
| `expo-clipboard` | One-tap copy for translated history entries |
| `expo-network` | Live offline/online status indicator for model downloads & OTA checks |
| `expo-keep-awake` | Optional keep-awake toggle for uninterrupted reading sessions |
| `expo-system-ui` | Native system UI and root background styling |
| `expo-localization` | Device locale detection for smart default target language selection |

## Project Structure
- `App.tsx` — Expo React Native UI (Translate, History & Glossary, Offline Packs, Settings & Manual OTA Update).
- `modules/screen-lingo-native/` — Local Kotlin Expo Module (`ScreenLingoNativeModule`, `ScreenLingoAccessibilityService`, `TranslationOverlayView`, `FloatingControlView`, `ScreenOcrProcessor`, `OfflineTranslationManager`, `AppPreferences`).
- `plugins/withScreenLingoAndroid.js` — Expo Config Plugin configuring Android manifest attributes and `minSdkVersion = 30`.
- `web/` — Companion landing & APK download portal ([web/index.html](web/index.html)).
- `.github/workflows/android-apk.yml` — GitHub Actions CI that runs `expo prebuild` and builds `app-release.apk`.

## Commands
```bash
npm install
npx tsc --noEmit
npx expo prebuild --platform android --clean
cd android && ./gradlew assembleRelease
```

## Releases & CI
Download the latest Android APK from [GitHub Actions](https://github.com/sinigangmiks/ScreenLingo/actions).
