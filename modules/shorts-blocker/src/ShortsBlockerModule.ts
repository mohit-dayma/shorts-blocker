import { NativeModule, requireOptionalNativeModule } from 'expo';

declare class ShortsBlockerModule extends NativeModule {
  isServiceEnabled(): boolean;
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
