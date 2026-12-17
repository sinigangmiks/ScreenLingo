# ScreenLingo

Offline live screen translator for Android, built with **Expo (React Native + Expo Modules API)**, **Kotlin**, **Android AccessibilityService**, and **on-device Google ML Kit**.

## Features
- **In-Place Text Replacement**: Detects text blocks on your screen, samples the surrounding background color, and draws auto-fitted translated text directly over the original text.
- **Touch-Passthrough Overlay**: Uses `TYPE_ACCESSIBILITY_OVERLAY` with `FLAG_NOT_TOUCHABLE` so all taps, swipes, and scrolling pass straight through to your underlying app.
- **100% Offline OCR & Translation**: Bundled ML Kit Text Recognition v2 (Latin, Japanese, Chinese, Korean, Devanagari) + downloadable on-device ML Kit Translation models (59+ languages).
- **In-App Manual OTA Updates**: Powered by `expo-updates` (`Updates.checkForUpdateAsync()`, `Updates.fetchUpdateAsync()`, `Updates.reloadAsync()`) right inside the app.
- **Floating Control Pill**: Draggable edge pill with one-tap **Translate Now**, **Pause/Resume Auto-Translate**, and **Peek Original** buttons.

## Project Structure
- `App.tsx` — Expo React Native UI + In-App Manual Update controller.
- `modules/screen-lingo-native/` — Local Kotlin Expo Module (`ScreenLingoAccessibilityService`, `TranslationOverlayView`, `FloatingControlView`, `ScreenOcrProcessor`, `OfflineTranslationManager`).
- `plugins/withScreenLingoAndroid.js` — Expo Config Plugin setting `android.minSdkVersion = 30`.
- `web/` — Companion landing & APK download portal deployed on **Vercel**.
- `.github/workflows/android-apk.yml` — GitHub Actions CI that runs `expo prebuild` and builds `app-release.apk`.

## Commands
```bash
npm install
npx expo prebuild --platform android --clean
cd android && ./gradlew assembleRelease
```
