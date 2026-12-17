# ScreenLingo

Offline live screen translator for Android (built in **Kotlin** with Jetpack Compose, Android AccessibilityService, and on-device Google ML Kit).

## Features
- **In-Place Text Replacement**: Detects text blocks on your screen, samples the surrounding background color, and draws auto-fitted translated text directly over the original text.
- **Touch-Passthrough Overlay**: Uses `TYPE_ACCESSIBILITY_OVERLAY` with `FLAG_NOT_TOUCHABLE` so all taps, swipes, and scrolling pass straight through to your underlying app.
- **100% Offline**: Bundled ML Kit Text Recognition v2 (Latin, Japanese, Chinese, Korean, Devanagari) and downloadable on-device ML Kit Translation models (59+ languages).
- **Floating Control Pill**: Draggable edge pill with one-tap **Translate Now**, **Pause/Resume Auto-Translate**, and **Peek Original** toggle.

## Project Structure
- `app/` — Native Kotlin Android application (`minSdk 30`, `targetSdk 34`).
- `web/` — Companion landing & APK download portal deployed on **Vercel**.
- `.github/workflows/android-apk.yml` — GitHub Actions CI to build `app-debug.apk`.

> **Note on Expo**: Expo Go / standard JS-only Expo apps cannot host Android `AccessibilityService` or `WindowManager` touch-passthrough overlays, so the Android APK is built directly with native Kotlin & Gradle for full system-level reliability.
