import { NativeModule, requireOptionalNativeModule } from 'expo';

declare class ShortsBlockerModule extends NativeModule {
  isServiceEnabled(): boolean;
  getPackageName(): string;
  /** True once WRITE_SECURE_SETTINGS has been granted over adb. */
  canManageService(): boolean;
  /** Epoch ms the current pause ends at, 0 if not paused. */
  getPausedUntil(): number;
  /** Package of the payment app an auto-pause waits on, or null. */
  getPausedFor(): string | null;
  /** Usage access lets auto-pause resume as soon as you leave the payment app. */
  hasUsageAccess(): boolean;
  openUsageAccessSettings(): void;
  /** Android 13+: asks for the notification permission (no-op if already decided). */
  requestNotificationPermission(): void;
  /** Turns the accessibility service off; auto-resumes after `minutes` if it can. False if nothing happened. */
  pause(minutes: number): boolean;
  /** Turns the accessibility service back on. False without the adb grant. */
  resume(): boolean;
  getAutoPause(): boolean;
  setAutoPause(enabled: boolean): void;
  /** "Keep it on": turn the service back on if something switches it off (needs the adb grant). */
  getKeepOn(): boolean;
  setKeepOn(on: boolean): void;
  isIconHidden(): boolean;
  /** Hides/shows only the home-screen icon; the service keeps running. */
  setIconHidden(hidden: boolean): void;
  /** True if the launcher shows an App-info stand-in icon for apps with a hidden icon. */
  isStandInIconShown(): boolean;
  canRequestAddTile(): boolean;
  requestAddTile(): void;
  openAccessibilitySettings(): void;
  openAppDetails(): void;
  isIgnoringBatteryOptimizations(): boolean;
  requestIgnoreBatteryOptimizations(): void;
  getRules(): string | null;
  setRules(json: string): void;
  getMasterEnabled(): boolean;
  setMasterEnabled(enabled: boolean): void;
  getStats(): Record<string, number>;
  resetStats(): void;
  getCaptureMode(): boolean;
  setCaptureMode(enabled: boolean): void;
  getCapturedIds(): Record<string, string[]>;
  clearCapturedIds(): void;
}

/** null on iOS / anywhere the native module isn't built in. */
export default requireOptionalNativeModule<ShortsBlockerModule>('ShortsBlocker');
