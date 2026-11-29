import { StatusBar } from 'expo-status-bar';
import { type ReactNode, useEffect, useState } from 'react';
import {
  AppState,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  View,
} from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';

import ShortsBlocker, { type BlockRule } from './modules/shorts-blocker';
import { DEFAULT_RULES } from './src/defaultRules';

const C = {
  bg: '#0e0f13',
  card: '#181a20',
  border: '#262932',
  text: '#e8e9ee',
  muted: '#8b8f9c',
  accent: '#ff4d5e',
  ok: '#3ccf7a',
  warn: '#f2b134',
};

const Native = ShortsBlocker;

// Rules (IDs, URL patterns, packages) always come from src/defaultRules.ts so they can't be
// weakened from the phone. Only each rule's on/off state is kept from storage.
function loadRules(): BlockRule[] {
  if (!Native) return [];
  let stored: BlockRule[] = [];
  try {
    const parsed = JSON.parse(Native.getRules() ?? '[]');
    if (Array.isArray(parsed)) stored = parsed as BlockRule[];
  } catch {
    // ignore, use defaults
  }
  const rules = DEFAULT_RULES.map((d) => {
    const s = stored.find((r) => r.id === d.id);
    return s ? { ...d, enabled: s.enabled } : d;
  });
  Native.setRules(JSON.stringify(rules));
  return rules;
}

type NativeApi = NonNullable<typeof Native>;

function readSnapshot(native: NativeApi) {
  return {
    serviceOn: native.isServiceEnabled(),
    canManage: native.canManageService(),
    pausedUntil: native.getPausedUntil(),
    pausedFor: native.getPausedFor(),
    usageAccess: native.hasUsageAccess(),
    autoPause: native.getAutoPause(),
    keepOn: native.getKeepOn(),
    iconHidden: native.isIconHidden(),
    standInIcon: native.isStandInIconShown(),
    batteryOk: native.isIgnoringBatteryOptimizations(),
    master: native.getMasterEnabled(),
    capture: native.getCaptureMode(),
    stats: native.getStats(),
    captured: native.getCapturedIds(),
  };
}
type Snapshot = ReturnType<typeof readSnapshot>;

export default function App() {
  return (
    <SafeAreaProvider>
      <SafeAreaView style={styles.root} edges={['top', 'bottom']}>
        <StatusBar style="light" />
        {Platform.OS === 'android' && Native ? (
          <Main />
        ) : (
          <View style={styles.center}>
            <Text style={styles.title}>Shorts Blocker</Text>
            <Text style={styles.muted}>
              Not supported on this platform. Blocking needs an Android accessibility service.
            </Text>
          </View>
        )}
      </SafeAreaView>
    </SafeAreaProvider>
  );
}

function Main() {
  const native = Native!;
  const [snap, setSnap] = useState(() => readSnapshot(native));
  const {
    serviceOn,
    canManage,
    pausedUntil,
    pausedFor,
    usageAccess,
    autoPause,
    keepOn,
    iconHidden,
    standInIcon,
    batteryOk,
    master,
    capture,
    stats,
    captured,
  } = snap;
  const [rules, setRules] = useState<BlockRule[]>(loadRules);
  const [expanded, setExpanded] = useState<string | null>(null);

  const patchSnap = (patch: Partial<Snapshot>) => setSnap((s) => ({ ...s, ...patch }));

  useEffect(() => {
    const sub = AppState.addEventListener('change', (s) => {
      if (s === 'active') setSnap(readSnapshot(native));
    });
    // Counters and captured IDs change in the background service.
    const timer = setInterval(() => {
      if (AppState.currentState === 'active') {
        setSnap((s) => ({
          ...s,
          serviceOn: native.isServiceEnabled(),
          pausedUntil: native.getPausedUntil(),
          pausedFor: native.getPausedFor(),
          stats: native.getStats(),
          captured: native.getCapturedIds(),
        }));
      }
    }, 2000);
    return () => {
      sub.remove();
      clearInterval(timer);
    };
  }, [native]);

  const saveRules = (next: BlockRule[]) => {
    setRules(next);
    native.setRules(JSON.stringify(next));
  };
  const updateRule = (id: string, patch: Partial<BlockRule>) =>
    saveRules(rules.map((r) => (r.id === id ? { ...r, ...patch } : r)));

  const capturedPkgs = Object.keys(captured).sort();

  return (
    <ScrollView contentContainerStyle={styles.scroll} keyboardShouldPersistTaps="handled">
      <Text style={styles.title}>Shorts Blocker</Text>

      {/* Service */}
      <View style={styles.card}>
        <Row>
          <Text style={styles.cardTitle}>Accessibility service</Text>
          <Badge ok={serviceOn} okText="Running" badText="Off" />
        </Row>
        {!serviceOn && (
          <Text style={styles.muted}>
            Enable “Shorts Blocker” under Accessibility → Installed apps. If the toggle is greyed out
            (“Restricted setting”), open App info → ⋮ menu → Allow restricted settings, then try again.
          </Text>
        )}
        <View style={styles.btnRow}>
          <Button label="Accessibility settings" onPress={() => native.openAccessibilitySettings()} />
          <Button label="App info" secondary onPress={() => native.openAppDetails()} />
        </View>
        {canManage && (
          <View style={[styles.row, { marginTop: 12 }]}>
            <View style={{ flex: 1 }}>
              <Text style={styles.cardTitle}>Keep it on</Text>
              <Text style={styles.muted}>
                If the service gets switched off (by the phone, a cleaner app or Settings), it&apos;s
                turned back on within about 15 minutes. Use Pause to turn it off for a while.
              </Text>
            </View>
            <Toggle
              value={keepOn}
              onValueChange={(v) => {
                native.setKeepOn(v);
                setSnap(readSnapshot(native));
              }}
            />
          </View>
        )}
      </View>

      {/* Pause for payment apps */}
      <PauseCard
        native={native}
        serviceOn={serviceOn}
        canManage={canManage}
        pausedUntil={pausedUntil}
        pausedFor={pausedFor}
        usageAccess={usageAccess}
        autoPause={autoPause}
        onChanged={() => setSnap(readSnapshot(native))}
      />

      {/* Battery */}
      <View style={styles.card}>
        <Row>
          <Text style={styles.cardTitle}>Battery optimization</Text>
          <Badge ok={batteryOk} okText="Unrestricted" badText="Optimized" warn />
        </Row>
        {!batteryOk && (
          <>
            <Text style={styles.muted}>
              Some phones kill accessibility services of optimized apps. Exempt this app.
            </Text>
            <View style={styles.btnRow}>
              <Button
                label="Disable optimization"
                onPress={() => native.requestIgnoreBatteryOptimizations()}
              />
            </View>
          </>
        )}
      </View>

      {/* Home-screen icon */}
      <View style={styles.card}>
        <Row>
          <View style={{ flex: 1 }}>
            <Text style={styles.cardTitle}>Hide app icon</Text>
            <Text style={styles.muted}>
              Removes only the home-screen icon; blocking keeps working. Don&apos;t use your
              launcher&apos;s “Hide apps” instead: on some phones it freezes the app, and that switches
              the accessibility service off.
            </Text>
          </View>
          <Toggle
            value={iconHidden}
            onValueChange={(v) => {
              native.setIconHidden(v);
              setSnap(readSnapshot(native));
            }}
          />
        </Row>
        <Text style={styles.muted}>
          To open the app while it&apos;s hidden: long-press the Shorts Blocker Quick Settings tile, or
          go to Accessibility settings → Shorts Blocker → Settings. Add the tile before hiding.
        </Text>
        {iconHidden && standInIcon && (
          <Text style={[styles.muted, { color: C.warn }]}>
            Your launcher may still show a placeholder icon that opens App info. Grant the adb
            permission (see Pause for payment apps), then turn this off and on again to remove it.
          </Text>
        )}
        {native.canRequestAddTile() && (
          <View style={styles.btnRow}>
            <Button label="Add Quick Settings tile" secondary onPress={() => native.requestAddTile()} />
          </View>
        )}
      </View>

      {/* Master */}
      <View style={styles.card}>
        <Row>
          <View style={{ flex: 1 }}>
            <Text style={styles.cardTitle}>Blocking</Text>
            <Text style={styles.muted}>Master switch for all rules</Text>
          </View>
          <Toggle
            value={master}
            onValueChange={(v) => {
              patchSnap({ master: v });
              native.setMasterEnabled(v);
            }}
          />
        </Row>
      </View>

      {/* Rules */}
      <View style={styles.sectionHeader}>
        <Text style={styles.section}>Rules</Text>
      </View>
      {rules.map((rule) => (
        <RuleCard
          key={rule.id}
          rule={rule}
          count={stats[rule.id] ?? 0}
          expanded={expanded === rule.id}
          onToggleExpand={() => setExpanded(expanded === rule.id ? null : rule.id)}
          onChange={(patch) => updateRule(rule.id, patch)}
        />
      ))}
      {Object.keys(stats).length > 0 && (
        <Pressable
          onPress={() => {
            native.resetStats();
            patchSnap({ stats: {} });
          }}
          hitSlop={8}
          style={{ alignSelf: 'flex-end' }}
        >
          <Text style={styles.link}>Reset counters</Text>
        </Pressable>
      )}

      {/* Capture */}
      <Text style={[styles.section, { marginTop: 20 }]}>Capture mode</Text>
      <View style={styles.card}>
        <Row>
          <View style={{ flex: 1 }}>
            <Text style={styles.cardTitle}>Record view IDs</Text>
            <Text style={styles.muted}>
              While on, the service records every view ID it sees per app. Open the target screen
              (e.g. Reels), come back here, and look for an ID unique to it.
            </Text>
          </View>
          <Toggle
            value={capture}
            onValueChange={(v) => {
              patchSnap({ capture: v });
              native.setCaptureMode(v);
            }}
          />
        </Row>
        <View style={styles.btnRow}>
          <Button label="Refresh" secondary onPress={() => patchSnap({ captured: native.getCapturedIds() })} />
          <Button
            label="Clear"
            secondary
            onPress={() => {
              native.clearCapturedIds();
              patchSnap({ captured: {} });
            }}
          />
        </View>
        {capturedPkgs.length === 0 ? (
          <Text style={[styles.muted, { marginTop: 10 }]}>Nothing captured yet.</Text>
        ) : (
          capturedPkgs.map((pkg) => <CapturedGroup key={pkg} pkg={pkg} ids={captured[pkg]} />)
        )}
      </View>
    </ScrollView>
  );
}

const PAUSE_OPTIONS = [5, 15, 60];

function PauseCard({
  native,
  serviceOn,
  canManage,
  pausedUntil,
  pausedFor,
  usageAccess,
  autoPause,
  onChanged,
}: {
  native: NativeApi;
  serviceOn: boolean;
  canManage: boolean;
  pausedUntil: number;
  pausedFor: string | null;
  usageAccess: boolean;
  autoPause: boolean;
  onChanged: () => void;
}) {
  const paused = !serviceOn && pausedUntil > Date.now();
  const until = new Date(pausedUntil).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  const grantCmd = `adb shell pm grant ${native.getPackageName()} android.permission.WRITE_SECURE_SETTINGS`;

  return (
    <View style={styles.card}>
      <Text style={styles.cardTitle}>Pause for payment apps</Text>
      <Text style={styles.muted}>
        Banking and UPI apps refuse to run while an accessibility service is on. Pausing turns the
        service fully off, then back on.
      </Text>

      {canManage ? (
        <>
          {paused ? (
            <Text style={[styles.muted, { color: C.warn }]}>
              {pausedFor
                ? `Paused while you're in the payment app (at most until ${until})`
                : `Paused until ${until}`}
            </Text>
          ) : null}
          <View style={styles.btnRow}>
            {serviceOn ? (
              PAUSE_OPTIONS.map((m) => (
                <Button
                  key={m}
                  label={m < 60 ? `${m} min` : `${m / 60} hr`}
                  secondary
                  onPress={() => {
                    native.pause(m);
                    onChanged();
                  }}
                />
              ))
            ) : (
              <Button
                label={paused ? 'Resume now' : 'Turn on'}
                onPress={() => {
                  native.resume();
                  onChanged();
                }}
              />
            )}
          </View>
          <View style={[styles.row, { marginTop: 12 }]}>
            <View style={{ flex: 1 }}>
              <Text style={styles.cardTitle}>Auto-pause</Text>
              <Text style={styles.muted}>
                Pause when GPay, PhonePe, Paytm, BHIM, CRED or a bank app opens.{' '}
                {usageAccess
                  ? 'Blocking resumes as soon as you leave it (15 min at most).'
                  : 'Blocking resumes after 15 min.'}{' '}
                If the app still complains, close and reopen it once.
              </Text>
            </View>
            <Toggle
              value={autoPause}
              onValueChange={(v) => {
                native.setAutoPause(v);
                if (v) native.requestNotificationPermission();
                onChanged();
              }}
            />
          </View>
          {autoPause && !usageAccess && (
            <>
              <Text style={[styles.muted, { color: C.warn }]}>
                Allow Usage access so blocking resumes as soon as you leave the payment app, instead
                of after 15 min.
              </Text>
              <View style={styles.btnRow}>
                <Button label="Allow usage access" onPress={() => native.openUsageAccessSettings()} />
              </View>
            </>
          )}
        </>
      ) : (
        <>
          <Text style={styles.muted}>
            To pause and resume automatically, connect the phone over USB and run this once:
          </Text>
          <Text style={[styles.mono, styles.cmd]} selectable>
            {grantCmd}
          </Text>
          <Text style={styles.muted}>
            Without it, you can still turn the service off here, but you have to switch it back on
            in Accessibility settings.
          </Text>
          {serviceOn && (
            <View style={styles.btnRow}>
              <Button
                label="Turn off service"
                secondary
                onPress={() => {
                  native.pause(0);
                  onChanged();
                }}
              />
            </View>
          )}
        </>
      )}
    </View>
  );
}

function RuleCard({
  rule,
  count,
  expanded,
  onToggleExpand,
  onChange,
}: {
  rule: BlockRule;
  count: number;
  expanded: boolean;
  onToggleExpand: () => void;
  onChange: (patch: Partial<BlockRule>) => void;
}) {
  const isBrowser = rule.urlBarIds.length > 0;

  return (
    <View style={styles.card}>
      <Row>
        <Pressable style={{ flex: 1 }} onPress={onToggleExpand}>
          <Text style={styles.cardTitle}>
            {expanded ? '▾ ' : '▸ '}
            {rule.label}
          </Text>
          <Text style={styles.muted}>
            {rule.blockWholeApp ? 'Whole app → Home' : isBrowser ? 'URL match → Back' : 'View match → Back'}
            {' · '}
            blocked {count}×
          </Text>
        </Pressable>
        <Toggle value={rule.enabled} onValueChange={(v) => onChange({ enabled: v })} />
      </Row>
      {expanded && (
        <View style={{ marginTop: 10 }}>
          {rule.note ? <Text style={[styles.muted, { color: C.warn }]}>{rule.note}</Text> : null}
          <Text style={styles.label}>Packages</Text>
          <Text style={styles.mono} selectable>
            {rule.packages.join('\n')}
          </Text>
          {!rule.blockWholeApp && !isBrowser && (
            <>
              <Text style={styles.label}>View IDs</Text>
              <Text style={styles.mono} selectable>
                {rule.viewIds.length ? rule.viewIds.join('\n') : '(none yet)'}
              </Text>
            </>
          )}
          {isBrowser && (
            <>
              <Text style={styles.label}>URL bar IDs</Text>
              <Text style={styles.mono}>{rule.urlBarIds.join(', ')}</Text>
              <Text style={styles.label}>URL patterns</Text>
              <Text style={styles.mono} selectable>
                {rule.urlPatterns.join('\n')}
              </Text>
            </>
          )}
        </View>
      )}
    </View>
  );
}

function CapturedGroup({ pkg, ids }: { pkg: string; ids: string[] }) {
  const [open, setOpen] = useState(false);
  return (
    <View style={styles.capGroup}>
      <Pressable onPress={() => setOpen(!open)}>
        <Text style={styles.capPkg}>
          {open ? '▾ ' : '▸ '}
          {pkg} <Text style={styles.muted}>({ids.length})</Text>
        </Text>
      </Pressable>
      {open && (
        <Text style={styles.mono} selectable>
          {ids.map((id) => id.replace(`${pkg}:id/`, '')).join('\n')}
        </Text>
      )}
    </View>
  );
}

function Row({ children }: { children: ReactNode }) {
  return <View style={styles.row}>{children}</View>;
}

function Badge({ ok, okText, badText, warn }: { ok: boolean; okText: string; badText: string; warn?: boolean }) {
  const color = ok ? C.ok : warn ? C.warn : C.accent;
  return (
    <View style={[styles.badge, { borderColor: color }]}>
      <View style={[styles.dot, { backgroundColor: color }]} />
      <Text style={[styles.badgeText, { color }]}>{ok ? okText : badText}</Text>
    </View>
  );
}

function Toggle(props: { value: boolean; onValueChange: (v: boolean) => void }) {
  return (
    <Switch
      {...props}
      trackColor={{ false: C.border, true: C.accent }}
      thumbColor={props.value ? '#fff' : C.muted}
    />
  );
}

function Button({ label, onPress, secondary }: { label: string; onPress: () => void; secondary?: boolean }) {
  return (
    <Pressable
      onPress={onPress}
      style={({ pressed }) => [
        styles.btn,
        secondary && styles.btnSecondary,
        pressed && { opacity: 0.7 },
      ]}
    >
      <Text style={[styles.btnText, secondary && { color: C.text }]}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: C.bg },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', padding: 24, gap: 12 },
  scroll: { padding: 16, paddingBottom: 48 },
  title: { color: C.text, fontSize: 26, fontWeight: '700', marginBottom: 16 },
  card: {
    backgroundColor: C.card,
    borderColor: C.border,
    borderWidth: 1,
    borderRadius: 14,
    padding: 14,
    marginBottom: 12,
  },
  row: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 12 },
  cardTitle: { color: C.text, fontSize: 16, fontWeight: '600' },
  muted: { color: C.muted, fontSize: 13, marginTop: 4, lineHeight: 18 },
  section: { color: C.text, fontSize: 18, fontWeight: '700', marginBottom: 10 },
  sectionHeader: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'baseline',
    marginTop: 8,
  },
  link: { color: C.accent, fontSize: 14, fontWeight: '600' },
  btnRow: { flexDirection: 'row', gap: 8, marginTop: 12, flexWrap: 'wrap' },
  btn: { backgroundColor: C.accent, paddingVertical: 10, paddingHorizontal: 14, borderRadius: 10 },
  btnSecondary: { backgroundColor: 'transparent', borderWidth: 1, borderColor: C.border },
  btnText: { color: '#fff', fontWeight: '600', fontSize: 14 },
  badge: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    borderWidth: 1,
    borderRadius: 999,
    paddingHorizontal: 10,
    paddingVertical: 4,
  },
  dot: { width: 8, height: 8, borderRadius: 4 },
  badgeText: { fontSize: 12, fontWeight: '600' },
  label: { color: C.muted, fontSize: 12, marginTop: 10, marginBottom: 4, textTransform: 'uppercase' },
  mono: { color: C.text, fontFamily: 'monospace', fontSize: 12, lineHeight: 18 },
  cmd: {
    backgroundColor: C.bg,
    borderRadius: 8,
    padding: 10,
    marginTop: 8,
    marginBottom: 4,
  },
  capGroup: { borderTopColor: C.border, borderTopWidth: 1, marginTop: 10, paddingTop: 10 },
  capPkg: { color: C.text, fontSize: 14, fontWeight: '600' },
});
