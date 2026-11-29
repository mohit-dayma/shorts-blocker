// Moves the home-screen entry from MainActivity onto an <activity-alias> (".LauncherAlias"),
// so the app can hide its own icon by disabling just that alias. The rest of the app, including
// the accessibility service, keeps running. LauncherIcon.kt toggles the alias.
//
// MainActivity also gets the Quick Settings "tile preferences" intent filter, so long-pressing
// the Shorts Blocker tile opens the app even while the icon is hidden.
const { AndroidConfig, withAndroidManifest } = require('expo/config-plugins');

const ALIAS = '.LauncherAlias';
const MAIN = 'android.intent.action.MAIN';
const LAUNCHER = 'android.intent.category.LAUNCHER';
const QS_TILE_PREFERENCES = 'android.service.quicksettings.action.QS_TILE_PREFERENCES';

const isLauncherFilter = (filter) =>
  filter.action?.some((a) => a.$['android:name'] === MAIN) &&
  filter.category?.some((c) => c.$['android:name'] === LAUNCHER);

module.exports = function withHideableLauncherIcon(config) {
  return withAndroidManifest(config, (cfg) => {
    const app = AndroidConfig.Manifest.getMainApplicationOrThrow(cfg.modResults);
    const main = AndroidConfig.Manifest.getMainActivityOrThrow(cfg.modResults);

    const filters = main['intent-filter'] ?? [];
    main['intent-filter'] = filters.filter((f) => !isLauncherFilter(f));
    const hasTilePrefs = main['intent-filter'].some((f) =>
      f.action?.some((a) => a.$['android:name'] === QS_TILE_PREFERENCES)
    );
    if (!hasTilePrefs) {
      main['intent-filter'].push({
        action: [{ $: { 'android:name': QS_TILE_PREFERENCES } }],
        category: [{ $: { 'android:name': 'android.intent.category.DEFAULT' } }],
      });
    }

    const aliases = (app['activity-alias'] ?? []).filter((a) => a.$?.['android:name'] !== ALIAS);
    aliases.push({
      $: {
        'android:name': ALIAS,
        'android:targetActivity': main.$['android:name'],
        'android:exported': 'true',
        'android:enabled': 'true',
      },
      'intent-filter': [
        {
          action: [{ $: { 'android:name': MAIN } }],
          category: [{ $: { 'android:name': LAUNCHER } }],
        },
      ],
    });
    app['activity-alias'] = aliases;
    return cfg;
  });
};
