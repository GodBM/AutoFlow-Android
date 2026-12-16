package kr.bbm.foldflow;

import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.TrafficStats;
import android.os.Handler;
import android.os.Process;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Service-owned traffic callbacks. Only Automations.IO evaluates programs and commits effects. */
final class SmartMonitor {
    static final String PREFIX = "smart/";
    private final Context app;
    private final Runnable statusChanged;
    private final Handler main;
    private final NetworkStatsManager stats;
    private final AlarmManager alarms;
    private final Automations automation;
    private final HashMap<String, Registration> live = new HashMap<>();
    private final HashMap<String, Long> failed = new HashMap<>();
    private final AlarmManager.OnAlarmListener boundary = this::onBoundary;
    private List<AutomationRule> rules = List.of();
    private long next;
    private boolean degraded;

    SmartMonitor(Context app, Handler main, Runnable statusChanged) {
        this.statusChanged = statusChanged;
        this.app = app;
        this.main = main;
        stats = app.getSystemService(NetworkStatsManager.class);
        alarms = app.getSystemService(AlarmManager.class);
        automation = new Automations(app);
    }

    static boolean allowed(Context c) {
        return c.getSystemService(AppOpsManager.class).checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    static boolean any(Context context) {
        return !new Automations(context).smartRules().isEmpty();
    }

    private static long traffic() {
        long rx = TrafficStats.getMobileRxBytes(), tx = TrafficStats.getMobileTxBytes();
        return rx < 0 || tx < 0 ? -1 : rx + tx;
    }

    static void record(SharedPreferences.Editor edit, AutomationRule r, ShortcutStore.Shortcut shortcut,
                       ShortcutStore.Evaluation run) {
        String key = PREFIX + r.id();
        edit.putLong(key + "/threshold", SmartPolicy.threshold(shortcut.steps(), run.result().variables()))
                .putLong(key + "/base", traffic()).putLong(key + "/cycle", run.cycle())
                .putLong(key, run.observed().toEpochMilli());
    }

    static void clear(SharedPreferences.Editor edit, String id) {
        String key = PREFIX + id;
        edit.remove(key).remove(key + "/threshold").remove(key + "/base").remove(key + "/cycle");
    }

    static boolean resting(SharedPreferences prefs, AutomationRule r, long cycle) {
        String mark = r.trigger().key();
        return !mark.isEmpty() && prefs.getLong(Workflow.Period.PROFILE.key(r.shortcutId(), mark), 0) == cycle;
    }

    static boolean due(SharedPreferences prefs, AutomationRule r, Instant now, long cycle, boolean event) {
        if (resting(prefs, r, cycle)) return false;
        String key = PREFIX + r.id();
        return SmartPolicy.due(now.getEpochSecond(), cycle, prefs.getLong(key + "/cycle", 0),
                prefs.getLong(key, 0) / 1000, r.trigger().minutes(), prefs.getLong(key + "/base", -1),
                traffic(), prefs.getLong(key + "/threshold", SmartPolicy.DEFAULT), event);
    }

    boolean active() { return !rules.isEmpty(); }
    boolean pinned() {
        var prefs = automation.preferences;
        return prefs.getBoolean(AutomationNotifications.PIN, true) && rules.stream().anyMatch(r ->
                prefs.getBoolean(AutomationNotifications.PIN + "/" + r.shortcutId(), true));
    }
    String status() {
        if (degraded) return "스마트 감지 제한 · 보조 점검 사용 중";
        return live.isEmpty() ? "스마트 감지 · 다음 주기 대기" : "모바일 데이터 스마트 감지 중";
    }

    private final class Registration extends NetworkStatsManager.UsageCallback {
        final AutomationRule rule;
        final long sample;
        Registration(AutomationRule r, long sample) { this.rule = r; this.sample = sample; }
        @Override public void onThresholdReached(int networkType, String subscriberId) {
            if (live.get(rule.id()) != this) return;
            remove(rule.id());
            Automations.IO.execute(() -> {
                try { automation.smartTick(rule, sample, true); }
                finally { main.post(() -> {
                    if (closed) return;
                    // Avoid a 2 MiB retry loop when statistics or the SIM actuator are unavailable.
                    if (automation.preferences.getLong(PREFIX + rule.id(), 0) == sample) {
                        failed.put(rule.id(), sample);
                        main.postDelayed(() -> {
                            if (!closed && failed.remove(rule.id(), sample)) { sync(); statusChanged.run(); }
                        }, 5 * 60_000L);
                    }
                    sync();
                    statusChanged.run();
                }); }
            });
        }
    }

    private void remove(String id) {
        var old = live.remove(id);
        if (old != null) try { stats.unregisterUsageCallback(old); } catch (RuntimeException ignored) {}
    }

    private void onBoundary() {
        next = 0;
        if (closed) return;
        for (var r : rules) Automations.IO.execute(() -> automation.smartTick(r, -1, false));
        sync();
    }

    private boolean closed;

    // Catch a missed cycle after process death. Never evaluate inactive or newly saved rules.
    void catchUp() {
        var now = Instant.now();
        for (var rule : rules) {
            long sample = automation.preferences.getLong(PREFIX + rule.id(), 0);
            if (sample > 0 && sample < now.toEpochMilli() - 60_000L)
                Automations.IO.execute(() -> automation.smartTick(rule, sample, false));
        }
    }

    void close() {
        closed = true;
        for (String id : Set.copyOf(live.keySet())) remove(id);
        if (next != 0) alarms.cancel(boundary);
    }

    @SuppressWarnings("deprecation")
    void sync() {
        if (closed) return;
        rules = automation.smartRules();
        var needed = new java.util.HashSet<String>();
        var prefs = automation.preferences;
        var now = Instant.now();
        long earliest = Long.MAX_VALUE;
        degraded = false;
        for (var rule : rules) {
            String id = rule.id(), key = PREFIX + id;
            try {
                var billing = Billing.of(new ShortcutStore(app).find(rule.shortcutId()).steps());
                earliest = Math.min(earliest, billing.nextCycle(now));
                if (resting(prefs, rule, billing.cycle(now))) continue;
                if (!allowed(app)) { degraded = true; continue; }
                long sample = prefs.getLong(key, 0);
                if (failed.getOrDefault(id, -1L) == sample) { degraded = true; continue; }
                var old = live.get(id);
                if (old == null || !rule.equals(old.rule) || old.sample != sample) {
                    remove(id);
                    long bytes = SmartPolicy.remaining(prefs.getLong(key + "/threshold", SmartPolicy.DEFAULT),
                            prefs.getLong(key + "/base", -1), traffic());
                    var registration = new Registration(rule, sample);
                    stats.registerUsageCallback(ConnectivityManager.TYPE_MOBILE, null, bytes, registration, main);
                    live.put(id, registration);
                }
                needed.add(id);
            } catch (Exception unavailable) { degraded = true; }
        }
        for (String id : Set.copyOf(live.keySet())) if (!needed.contains(id)) remove(id);
        if (earliest == Long.MAX_VALUE) earliest = 0;
        if (earliest != next) {
            if (next != 0) alarms.cancel(boundary);
            next = 0;
            if (earliest != 0) try {
                alarms.set(AlarmManager.RTC_WAKEUP, earliest * 1000, "AutoFlow cycle", boundary, main);
                next = earliest;
            } catch (RuntimeException ignored) { degraded = true; }
        }
    }
}
