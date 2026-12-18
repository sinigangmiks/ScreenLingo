const {
  AndroidConfig,
  withAndroidManifest,
  withGradleProperties,
} = require('@expo/config-plugins');

/**
 * Configures Android for ScreenLingo:
 * - Ensures minSdkVersion >= 30 so AccessibilityService.takeScreenshot() is available.
 * - Enables largeHeap and hardwareAccelerated on <application> for smooth OCR bitmaps and overlays.
 */
module.exports = function withScreenLingoAndroid(config) {
  config = withGradleProperties(config, (config) => {
    const existing = config.modResults.find(
      (item) => item.type === 'property' && item.key === 'android.minSdkVersion'
    );
    if (existing) {
      existing.value = '30';
    } else {
      config.modResults.push({
        type: 'property',
        key: 'android.minSdkVersion',
        value: '30',
      });
    }
    return config;
  });

  config = withAndroidManifest(config, (config) => {
    const mainApplication = AndroidConfig.Manifest.getMainApplicationOrThrow(config.modResults);
    mainApplication.$['android:largeHeap'] = 'true';
    mainApplication.$['android:hardwareAccelerated'] = 'true';
    return config;
  });

  return config;
};
