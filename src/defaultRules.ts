import type { BlockRule } from '../modules/shorts-blocker';

/**
 * Best-guess view IDs. Apps rename these on updates — verify on the device with
 * capture mode or `adb shell uiautomator dump` and update them here. The app always loads
 * rules from this file and shows them read-only, so they can't be removed from the phone.
 */
export const DEFAULT_RULES: BlockRule[] = [
  {
    id: 'youtube-shorts',
    label: 'YouTube Shorts',
    packages: ['com.google.android.youtube'],
    // Shorts player only. The Shorts shelf on Home is deliberately not listed,
    // otherwise Back would fire on the home feed.
    viewIds: ['reel_recycler', 'reel_player_page_container'],
    blockWholeApp: false,
    urlBarIds: [],
    urlPatterns: [],
    enabled: true,
  },
  {
    id: 'instagram-reels',
    label: 'Instagram Reels',
    packages: ['com.instagram.android'],
    // The reels viewer, not the always-visible `clips_tab` nav button.
    viewIds: ['clips_viewer_view_pager'],
    blockWholeApp: false,
    urlBarIds: [],
    urlPatterns: [],
    enabled: true,
  },
  {
    id: 'tiktok',
    label: 'TikTok (whole app)',
    packages: ['com.zhiliaoapp.musically', 'com.ss.android.ugc.trill'],
    viewIds: [],
    blockWholeApp: true,
    urlBarIds: [],
    urlPatterns: [],
    enabled: true,
  },
  {
    id: 'browsers',
    label: 'Browsers (Shorts/Reels/TikTok URLs)',
    packages: [
      'com.android.chrome',
      'com.brave.browser',
      'org.mozilla.firefox',
    ],
    viewIds: [],
    blockWholeApp: false,
    urlBarIds: ['url_bar', 'mozac_browser_toolbar_url_view'],
    urlPatterns: ['youtube.com/shorts', 'instagram.com/reels', 'instagram.com/reel/', 'tiktok.com'],
    enabled: true,
  },
  {
    id: 'x-video-web',
    label: 'X video viewer (browser)',
    packages: ['com.android.chrome', 'com.brave.browser', 'org.mozilla.firefox'],
    viewIds: [],
    blockWholeApp: false,
    urlBarIds: ['url_bar', 'mozac_browser_toolbar_url_view'],
    // Full-screen viewer seen on device: x.com/<user>/status/<id>/mediaviewer (also opens for
    // photos — the URL doesn't say which). /video/N is the direct-link form. Timeline stays usable.
    urlPatterns: ['x.com/*/status/*/mediaviewer', 'x.com/*/status/*/video/', 'twitter.com/*/status/*/video/'],
    enabled: true,
  },
  {
    id: 'x-video-app',
    label: 'X video player (app)',
    packages: ['com.twitter.android'],
    // Compose testTags seen on device (Nov 2026): present in the full-screen player and the
    // Video tab, absent from the home timeline (inline autoplay stays usable).
    viewIds: ['ImmersiveVideo', 'VideoTab'],
    blockWholeApp: false,
    urlBarIds: [],
    urlPatterns: [],
    enabled: true,
  },
  {
    id: 'reddit-video-web',
    label: 'Reddit videos (browser)',
    packages: ['com.android.chrome', 'com.brave.browser', 'org.mozilla.firefox'],
    viewIds: [],
    blockWholeApp: false,
    urlBarIds: ['url_bar', 'mozac_browser_toolbar_url_view'],
    // v.redd.it is Reddit's video host (direct video links); /link/<post>/video/<id>/player is
    // the standalone player page. Video posts under /comments/ share their URL with text posts,
    // so those can't be told apart by address and stay usable.
    urlPatterns: ['v.redd.it', 'reddit.com/link/*/video/'],
    enabled: true,
  },
  {
    id: 'reddit-video-app',
    label: 'Reddit video player (app)',
    packages: ['com.reddit.frontpage'],
    // "fbp" = full-bleed player, the full-screen swipeable video viewer (seen on device, Nov 2026).
    // The home feed uses feed_lazy_column/post_unit instead, so inline feed videos stay usable.
    viewIds: ['fbp_screen', 'fbp_vertical_pager'],
    blockWholeApp: false,
    urlBarIds: [],
    urlPatterns: [],
    enabled: true,
  },
  {
    id: 'reddit-app',
    label: 'Reddit (whole app)',
    packages: ['com.reddit.frontpage'],
    viewIds: [],
    blockWholeApp: true,
    urlBarIds: [],
    urlPatterns: [],
    enabled: false,
  },
  {
    id: 'facebook-reels',
    label: 'Facebook Reels',
    packages: ['com.facebook.katana'],
    viewIds: [],
    blockWholeApp: false,
    urlBarIds: [],
    urlPatterns: [],
    enabled: false,
    note: 'Facebook uses obfuscated view IDs. Needs an ID unique to Reels, found with capture mode and added in src/defaultRules.ts.',
  },
  {
    id: 'snapchat-spotlight',
    label: 'Snapchat Spotlight',
    packages: ['com.snapchat.android'],
    viewIds: [],
    blockWholeApp: false,
    urlBarIds: [],
    urlPatterns: [],
    enabled: false,
    note: 'Snapchat uses obfuscated view IDs. Needs an ID unique to Spotlight, found with capture mode and added in src/defaultRules.ts.',
  },
];
