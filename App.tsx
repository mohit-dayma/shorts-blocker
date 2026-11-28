import { StatusBar } from 'expo-status-bar';
import { type ReactNode, useEffect, useState } from 'react';
import {
  Alert,
  AppState,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  TextInput,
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
  input: '#111318',
};

const Native = ShortsBlocker;

function loadRules(): BlockRule[] {
  if (!Native) return [];
  const raw = Native.getRules();
  if (raw) {
    try {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed) && parsed.length > 0) {
        // Pick up default rules added in newer versions of the app.
        const stored = parsed as BlockRule[];
        const missing = DEFAULT_RULES.filter((d) => !stored.some((r) => r.id === d.id));
        if (missing.length === 0) return stored;
        const merged = [...stored, ...missing];
        Native.setRules(JSON.stringify(merged));
        return merged;
      }
    } catch {
      // fall through to seeding
    }
  }
  Native.setRules(JSON.stringify(DEFAULT_RULES));
  return DEFAULT_RULES;
}

type NativeApi = NonNullable<typeof Native>;

function readSnapshot(native: NativeApi) {
  return {
    serviceOn: native.isServiceEnabled(),
    batteryOk: native.isIgnoringBatteryOptimizations(),
    master: native.getMasterEnabled(),
    capture: native.getCaptureMode(),
    stats: native.getStats(),
    captured: native.getCapturedIds(),
  };
}
type Snapshot = ReturnType<typeof readSnapshot>;

const splitList = (s: string) =>
  s
    .split(',')
    .map((x) => x.trim())
    .filter(Boolean);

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
  const { serviceOn, batteryOk, master, capture, stats, captured } = snap;
  const [rules, setRules] = useState<BlockRule[]>(loadRules);
  const [rulesVersion, setRulesVersion] = useState(0);
  const [expanded, setExpanded] = useState<string | null>(null);

  const patchSnap = (patch: Partial<Snapshot>) => setSnap((s) => ({ ...s, ...patch }));

  useEffect(() => {
    const sub = AppState.addEventListener('change', (s) => {
      if (s === 'active') setSnap(readSnapshot(native));
    });
    // Counters and captured IDs change in the background service.
    const timer = setInterval(() => {
      if (AppState.currentState === 'active') {
        setSnap((s) => ({ ...s, stats: native.getStats(), captured: native.getCapturedIds() }));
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

  const resetDefaults = () =>
    Alert.alert('Reset rules?', 'Replaces all rules and view IDs with the built-in defaults.', [
      { text: 'Cancel', style: 'cancel' },
      {
        text: 'Reset',
        style: 'destructive',
        onPress: () => {
          saveRules(DEFAULT_RULES);
          setRulesVersion((v) => v + 1);
        },
      },
    ]);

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
      </View>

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
        <Pressable onPress={resetDefaults} hitSlop={8}>
          <Text style={styles.link}>Reset to defaults</Text>
        </Pressable>
      </View>
      {rules.map((rule) => (
        <RuleCard
          key={`${rule.id}:${rulesVersion}`}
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
  const [ids, setIds] = useState(rule.viewIds.join(', '));
  const [patterns, setPatterns] = useState(rule.urlPatterns.join(', '));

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
              <Text style={styles.label}>View IDs (comma-separated, short or pkg:id/x)</Text>
              <TextInput
                style={styles.input}
                value={ids}
                onChangeText={setIds}
                onEndEditing={() => onChange({ viewIds: splitList(ids) })}
                autoCapitalize="none"
                autoCorrect={false}
                multiline
                placeholder="reel_recycler, other_id"
                placeholderTextColor={C.muted}
              />
            </>
          )}
          {isBrowser && (
            <>
              <Text style={styles.label}>URL bar IDs</Text>
              <Text style={styles.mono}>{rule.urlBarIds.join(', ')}</Text>
              <Text style={styles.label}>URL patterns (comma-separated, * = wildcard)</Text>
              <TextInput
                style={styles.input}
                value={patterns}
                onChangeText={setPatterns}
                onEndEditing={() => onChange({ urlPatterns: splitList(patterns) })}
                autoCapitalize="none"
                autoCorrect={false}
                multiline
                placeholderTextColor={C.muted}
              />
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
  input: {
    backgroundColor: C.input,
    borderColor: C.border,
    borderWidth: 1,
    borderRadius: 8,
    color: C.text,
    fontFamily: 'monospace',
    fontSize: 13,
    padding: 10,
    minHeight: 44,
  },
  capGroup: { borderTopColor: C.border, borderTopWidth: 1, marginTop: 10, paddingTop: 10 },
  capPkg: { color: C.text, fontSize: 14, fontWeight: '600' },
});
