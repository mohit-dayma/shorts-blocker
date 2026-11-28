# Shorts Blocker

A personal Android app that blocks short-form video. When you open YouTube Shorts, Instagram Reels, TikTok, or the same pages in a browser, it presses **Back** (or **Home**) for you and shows a small "Blocked" toast.

The UI is Expo + React Native. The blocking is done by a native Kotlin **AccessibilityService** in a local Expo module. It's meant to be sideloaded, not published: an accessibility service used this way would not pass Play Store review.

**Android only.** iOS doesn't let apps inspect or control other apps, so on iOS the app just shows "not supported".

<p align="center"><img src="assets/icon.png" width="128" alt="App icon"></p>

## How it works

The service listens for window and content changes in every app. For each event from an app that has a rule:

| Rule type | How it matches | Action |
|---|---|---|
| **View IDs** | A visible view with that resource ID is on screen (e.g. YouTube's `reel_recycler`) | Back |
| **Browser URL** | The browser's url bar text contains a pattern (`*` works as a wildcard), e.g. `instagram.com/reels` | Back |
| **Whole app** | Any screen of that app | Home |

Other behavior:

- Events are throttled to about one check per 300 ms per app, with a trailing check so the last event in a burst still counts.
- After each action there's an 800 ms cooldown, so a double Back doesn't exit the app.
- If the same rule fires 3 times within 4 seconds, Back is replaced by Home. This handles sites like Instagram that push several reels into the browser history.
- Each rule has a blocked counter.

Rules are defined in code (`src/defaultRules.ts`) and shown read-only in the app, so view IDs and URL patterns can't be removed from the phone. On every launch the app writes them to SharedPreferences, keeping only each rule's on/off state, and the service reloads them as soon as they change.

### Default rules

| Rule | Target | Status |
|---|---|---|
| YouTube Shorts | `com.google.android.youtube`: `reel_recycler`, `reel_player_page_container` | On |
| Instagram Reels | `com.instagram.android`: `clips_viewer_view_pager` | On |
| TikTok | `com.zhiliaoapp.musically`, `com.ss.android.ugc.trill` (whole app) | On |
| Browsers | Chrome, Brave, Firefox url bars: `youtube.com/shorts`, `instagram.com/reels`, `instagram.com/reel/`, `tiktok.com` | On |
| X media viewer (browser) | `x.com/*/status/*/mediaviewer`, `…/video/` | On |
| X video player (app) | `com.twitter.android`: `ImmersiveVideo`, `VideoTab` | On |
| Facebook Reels | `com.facebook.katana` | Off, needs IDs from capture mode |
| Snapchat Spotlight | `com.snapchat.android` | Off, needs IDs from capture mode |

Some rules are deliberately narrow:
- The YouTube home-feed Shorts shelf isn't blocked, because Back would just exit the home feed.
- Instagram's always-visible Reels tab button (`clips_tab`) isn't used as a match.

View IDs change when apps update. Treat them as best guesses and check them on your device (see below).

## Building and installing

You need Node, JDK 17, the Android SDK (`ANDROID_HOME` set) and `adb`. Expo Go won't work, because the app contains native code.

```bash
npm install

# Development build on a phone connected over USB (loads JS from Metro)
npx expo run:android

# Standalone release APK (JS bundled; the template signs it with the debug key)
npx expo prebuild -p android
cd android && ./gradlew app:assembleRelease -PreactNativeArchitectures=arm64-v8a
adb install -r app/build/outputs/apk/release/app-release.apk
```

`android/` is generated from `app.json` by prebuild (Continuous Native Generation). It isn't committed, so don't edit it by hand. The accessibility service is declared in the module's own `AndroidManifest.xml`, which is merged into the app automatically, so no config plugin is needed.

## Phone setup

1. **Enable the service:** in the app, tap **Accessibility settings**, then find **Shorts Blocker** (under Downloaded apps / Installed services) and turn it on.
2. **Allow restricted settings** (Android 13+, sideloaded apps): if the toggle is greyed out, go to **App info → ⋮ → Allow restricted settings** and try step 1 again.
3. **Battery:** tap **Disable optimization** in the app and allow background usage. Some vendors (e.g. vivo) close this dialog without applying it. In that case, run:
   ```bash
   adb shell dumpsys deviceidle whitelist +dev.local.shortsblocker
   ```
4. **Avoid "Force stop"**: on some phones it switches the accessibility service off, and you have to enable it again.

Shell access can also turn the service on directly:

```bash
adb shell settings put secure enabled_accessibility_services dev.local.shortsblocker/expo.modules.shortsblocker.ShortsBlockerService
adb shell settings put secure accessibility_enabled 1
```

## Finding view IDs (capture mode)

When an app update breaks a rule, or to add a new app:

1. Turn on **Capture mode** in the app.
2. Open the screen you want to block in the other app, and scroll around a little.
3. Come back. Captured IDs are listed per app. Pick one that only appears on that screen, not on screens you want to keep.
4. Add it to the rule's `viewIds` in `src/defaultRules.ts` and rebuild. Short IDs (`reel_recycler`), full IDs (`com.app:id/reel_recycler`) and bare Jetpack Compose tags (`ImmersiveVideo`) all work.

While capture mode is on, browser url bar text is also written to logcat, which helps when writing URL rules:

```bash
adb logcat -s ShortsBlocker:*
```

`adb shell uiautomator dump` is another way to inspect a screen, but some vendor builds return stale dumps.

## Known limitations

- **Reels inside a feed** (e.g. a reel autoplaying in the Instagram web home feed) aren't blocked by URL rules, because the address stays `instagram.com`.
- **Chrome's hidden toolbar:** when you scroll, Chrome slides the url bar away. While it's hidden its text may read as the placeholder, so navigation that happens while the toolbar is hidden can be missed until it reappears.
- **X media viewer** uses the same URL for photos and videos, so full-screen photos are blocked too.
- **Facebook and Snapchat** use obfuscated view IDs that change often.
- Only Chrome, Brave and Firefox are listed for URL rules. Add other browsers' package and url bar ID to a rule if you use them.

## Project layout

```
App.tsx                         Settings screen (single screen, dark theme)
src/defaultRules.ts             Built-in rules, seeded on first run
modules/shorts-blocker/         Local Expo module (Android only)
  index.ts, src/                JS bindings and types
  android/src/main/
    AndroidManifest.xml         Service declaration and battery permission
    res/xml/shorts_blocker_service.xml   Accessibility service config
    java/expo/modules/shortsblocker/
      ShortsBlockerService.kt   The blocker
      ShortsBlockerModule.kt    Functions exposed to JS
      BlockerPrefs.kt           Shared storage for rules, stats and capture
assets/source/                  SVG sources for the icon and splash
```

## Development

```bash
npx tsc --noEmit   # typecheck
npx expo lint      # lint
```
