package kr.bbm.foldflow;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import static kr.bbm.foldflow.ShortcutStore.Shortcut;

/** Local, opt-in app-open rules. Android filters by the approved packages and two event types.
 * Keep the event cursor in memory; never save a history of foreground applications. */
final class AppWatch {
    static final String IDS = "app_open_ids", STATUS = "app_open_status";
    private final Context app;
    private final SharedPreferences prefs;
    private final UsageStatsManager usage;
    private final RuleStore rules;
    private final KeyguardManager lock;
    private final PowerManager power;
    private final HashMap<String,String> idsByPackage = new HashMap<>();
    private Set<String> loaded = Set.of();
    private String configuration = "";
    private long armed, consumed, previous;

    AppWatch(Context c) {
        app = c.getApplicationContext();
        prefs = app.getSharedPreferences("fold_flow", 0);
        rules = new RuleStore(app);
        usage = app.getSystemService(UsageStatsManager.class);
        lock = app.getSystemService(KeyguardManager.class);
        power = app.getSystemService(PowerManager.class);
        reset();
    }

    static boolean supported() { return Build.VERSION.SDK_INT >= 35; }
    static boolean allowed(Context c) {
        return supported() && c.getSystemService(AppOpsManager.class).checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }
    private Set<String> ids() { return prefs.getStringSet(IDS, Set.of()); }
    private Set<String> runnableIds() { return AutomationRule.runnable(rules.all(), ids(), Automations.access(prefs), true); }
    boolean pinned() {
        if (!prefs.getBoolean(AutomationNotifications.PIN, true)) return false;
        var active = runnableIds();
        for (var rule : rules.all())
            if (active.contains(rule.id()) && prefs.getBoolean(AutomationNotifications.PIN + "/" + rule.shortcutId(), true))
                return true;
        return false;
    }
    boolean any() { return !runnableIds().isEmpty(); }
    boolean multi() {
        var active = runnableIds();
        return rules.all().stream().anyMatch(r -> active.contains(r.id()) && r.packages().size() > 1);
    }
    boolean on(String id) { return ids().contains(id); }
    boolean enabled(String id) { return rules.linked(id).stream().anyMatch(r -> r.app() && on(r.id())); }
    String status() { return prefs.getString(STATUS, "앱 실행 감지 대기 중"); }
    void note(String note) {
        if (!note.equals(status())) prefs.edit().putString(STATUS, note).apply();
    }
    void reset() { armed = consumed = previous = System.currentTimeMillis(); }
    private static String prefix(String id) { return "app_open/" + id + "/"; }

    void enable(AutomationRule rule, Shortcut s) throws Exception {
        Automations.access(prefs).requireEnabled(s.id());
        if (!allowed(app)) throw new IllegalStateException("사용정보 접근을 허용하세요.");
        rule.validate(s.steps());
        String pkg = rule.pkg();
        if (pkg.isEmpty() || rule.packages().contains(app.getPackageName()) ||
                !rule.equals(rules.find(rule.id())) || !s.id().equals(rule.shortcutId()) ||
                !new ShortcutStore(app).find(s.id()).equals(s)) throw new IllegalStateException("저장한 앱 열기 동작을 확인하세요.");
        if (RestorePolicy.configured(s.steps()) && !LocalSim.granted(app)) throw new IllegalStateException("종료 확인에 시스템 통계 읽기 권한이 필요해요.");
        if (DeviceOption.debug(Program.targets(s.steps())) && !DeviceControls.granted(app))
            throw new IllegalStateException("디버깅 제어 권한이 필요해요.");
        if (s.steps().stream().anyMatch(t -> t.restore().pauseNext) && (!NextLink.supported(app) || !NextLink.configured(app)))
            throw new IllegalStateException("Shizuku-Next 연동을 확인하세요.");
        var approved = new org.json.JSONObject();
        for (String name : rule.packages()) {
            var info = app.getPackageManager().getPackageInfo(name, 0);
            approved.put(name, new org.json.JSONObject().put("uid", info.applicationInfo.uid)
                    .put("installed", info.firstInstallTime));
        }
        var ids = new HashSet<>(ids());
        for (var other : rules.all())
            if (ids.contains(other.id()) && !other.id().equals(rule.id()) && rule.overlaps(other))
                throw new IllegalStateException("같은 앱을 감지하는 다른 자동화를 먼저 꺼 주세요.");
        ids.add(rule.id());
        String key = prefix(rule.id());
        if (!prefs.edit().putStringSet(IDS, ids).putString(key+"pkg", pkg).putString(key+"approved", approved.toString())
                .putString(key+"steps", HomePins.fingerprint(s)).putString(STATUS, "앱 실행 감지 대기 중").commit())
            throw new IllegalStateException("감지 설정을 저장할 수 없어요.");
        try { RestoreService.ensure(app); }
        catch (Exception e) { disable(rule.id()); throw e; }
    }

    void disable(String id) {
        var rules = new HashSet<>(ids());
        if (!rules.remove(id)) return;
        String key = prefix(id);
        prefs.edit().putStringSet(IDS, rules).remove("open/" + id).remove(key+"pkg").remove(key+"installed")
                .remove(key+"uid").remove(key+"approved").remove(key+"steps").apply();
        if (rules.isEmpty()) RestoreService.stopIfIdle(app);
    }

    private void rebuild(Set<String> ids) {
        idsByPackage.clear();
        for (var rule : rules.all()) if (ids.contains(rule.id()))
            for (String pkg : rule.packages()) idsByPackage.put(pkg, rule.id());
        configuration = prefs.getString(RuleStore.KEY, "");
        loaded = Set.copyOf(ids);
        reset();
    }

    // Called only from Automations.IO. No app launches or UI interaction on this path.
    long poll() {
        try {
            var runnable = runnableIds();
            if (!loaded.equals(runnable) || !configuration.equals(prefs.getString(RuleStore.KEY, ""))) rebuild(runnable);
            if (idsByPackage.isEmpty()) return 0;
            if (!power.isInteractive() || lock.isDeviceLocked()) { reset(); return 0; }
            if (Build.VERSION.SDK_INT < 35 || !allowed(app)) {
                note("사용정보 접근 허용 필요");
                return 4000;
            }
            return readEvents();
        } catch (Exception e) {
            note("감지 보류 · " + Automations.message(e));
            return 2000;
        }
    }

    @androidx.annotation.RequiresApi(35)
    private long readEvents() throws Exception {
        long now = System.currentTimeMillis();
        if (now < previous) { reset(); return 320; }
        long since = Math.max(armed, Math.max(now - 2500L, previous - 1000L));
        previous = now;
        var query = new UsageEventsQuery.Builder(since, now+1)
                .setPackageNames(idsByPackage.keySet().toArray(new String[0]))
                .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED)
                .build();
        var events = usage.queryEvents(query);
        if (events == null) return 1200;
        var event = new UsageEvents.Event();
        var resumed = new java.util.LinkedHashMap<String, Long>();
        String pkg = null;
        long at = consumed;
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            if (!idsByPackage.containsKey(event.getPackageName()) ||
                    !AppOpenPolicy.fresh(event.getTimeStamp(), armed, consumed, now) || event.getTimeStamp() < at) continue;
            at = event.getTimeStamp();
            if (event.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                pkg = event.getPackageName();
                resumed.put(pkg, at);
            } else if (event.getPackageName().equals(pkg)) pkg = null;
        }
        consumed = at;
        // Start only for a still-open app. During an active hold also track quick A → B → Home transitions.
        var hold = new SettingHold(app);
        if (pkg != null) handle(pkg, resumed.get(pkg));
        if (hold.active()) for (var entry : resumed.entrySet()) {
            if (entry.getKey().equals(pkg)) continue;
            var rule = rules.find(idsByPackage.get(entry.getKey()));
            if (rule.packages().size() > 1 && hold.belongsTo(rule.shortcutId()))
                handle(entry.getKey(), entry.getValue());
        }
        return resumed.isEmpty() ? 800 : 320;
    }

    private void handle(String pkg, long at) throws InterruptedException {
        String id = idsByPackage.get(pkg);
        try { apply(id,pkg,at); }
        catch (Exception e) {
            new Automations(app).report(id, "감지 보류 · " + Automations.message(e));
            if (e instanceof InterruptedException interrupted) throw interrupted;
        }
    }

    private void apply(String id, String pkg, long at) throws Exception {
        if (!runnableIds().contains(id)) return;
        var hold = new SettingHold(app);
        var store = new ShortcutStore(app);
        var rule = rules.find(id);
        if (hold.active() && !hold.belongsTo(rule.shortcutId())) return;
        var shortcut = store.find(rule.shortcutId());
        android.content.pm.PackageInfo target;
        try { target = app.getPackageManager().getPackageInfo(pkg, 0); }
        catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            disable(id);
            throw new IllegalStateException("앱 설치 상태를 확인한 뒤 감지를 다시 켜세요.");
        }
        String key = prefix(id);
        // Legacy single-app approvals remain scoped to exactly one package until the user edits the rule.
        var approved = new org.json.JSONObject(prefs.getString(key+"approved", "{}"));
        var entry = approved.optJSONObject(pkg);
        boolean legacy = !prefs.contains(key+"approved") && rule.packages().size() == 1
                && pkg.equals(prefs.getString(key+"pkg",""));
        if (!rule.app() || !rule.packages().contains(pkg) ||
                !HomePins.fingerprint(shortcut).equals(prefs.getString(key+"steps", "")) ||
                (!legacy && (entry == null || approved.length() != rule.packages().size())) ||
                target.applicationInfo.uid != (legacy ? prefs.getInt(key+"uid", -1) : entry.optInt("uid",-1)) ||
                target.firstInstallTime != (legacy ? prefs.getLong(key+"installed", -1) : entry.optLong("installed",-1))) {
            disable(id);
            throw new IllegalStateException("앱이나 단축어가 바뀌었어요. 감지를 다시 켜세요.");
        }
        rule.validate(shortcut.steps());
        if (hold.active()) {
            if (RestorePolicy.configured(shortcut.steps()) && allowed(app) && runnableIds().contains(id))
                hold.join(shortcut.id(), pkg, at);
            return;
        }
        var evaluated = store.inspect(shortcut, Instant.now());
        if (!RestorePolicy.configured(shortcut.steps())) {
            if (!runnableIds().contains(id) || !allowed(app) || !AppOpenPolicy.fresh(at, armed, 0, System.currentTimeMillis())) return;
            new Automations(app).apply(id, shortcut, evaluated, Instant.now(), "");
            note("앱 실행 감지 대기 중");
            return;
        }
        var result = AppOpenPolicy.observed(rule, AppOpenPolicy.target(shortcut.steps()), pkg, evaluated.result());
        if (result == null) {
            new Automations(app).report(id, "실행 조건이 맞지 않아요.");
            return;
        }
        hold.inspect(result);
        if (!runnableIds().contains(id) || !allowed(app) || !AppOpenPolicy.fresh(at, armed, 0, System.currentTimeMillis())) return;
        String session = hold.beginObserved(shortcut.id(), result, at);
        try { store.commit(shortcut, evaluated); }
        catch (Exception failure) { hold.launched(session, false); throw failure; }
        hold.launched(session, true);
        new Automations(app).report(id, "앱 실행 감지 완료");
        AutomationNotifications.completed(app, id, shortcut);
        note(session == null ? "이미 지정한 설정이에요." : "앱 실행 감지 대기 중");
    }
}
