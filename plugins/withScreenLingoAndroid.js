const { withGradleProperties } = require('@expo/config-plugins');

/**
 * Ensures Android minSdkVersion >= 30 so AccessibilityService.takeScreenshot() is available.
 */
module.exports = function withScreenLingoAndroid(config) {
  return withGradleProperties(config, (config) => {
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
};
