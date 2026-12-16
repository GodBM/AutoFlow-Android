package kr.bbm.foldflow;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** All effects and trigger evaluations run on the same worker, including manual runs. */
final class Automations {
    static final int JOB_ID = 150100;
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    static final String ACTIVE = "active_shortcuts";
    private static final String OLD_ACTIVE = "scheduled_shortcut";
    private final Context context;
    private final JobScheduler scheduler;
    private final ShortcutStore store;
    final SharedPreferences preferences;
    final SimAction sim;
    final RuleStore rules;

    Automations(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences("fold_flow", Context.MODE_PRIVATE);
        scheduler = this.context.getSystemService(JobScheduler.class);
        store = new ShortcutStore(this.context);
        rules = new RuleStore(this.context);
        sim = new SimAction(this.context, preferences);
    }

    private Set<String> ids() {
        String old = preferences.getString(OLD_ACTIVE, null);
        return new HashSet<>(preferences.getStringSet(ACTIVE, old == null ? Set.of() : Set.of(old)));
    }
    static ShortcutAccess access(SharedPreferences prefs) {
        return new ShortcutAccess(prefs.getStringSet(ShortcutAccess.KEY, Set.of()));
    }
    static boolean available(Context c, String id) {
        return access(c.getSharedPreferences("fold_flow", Context.MODE_PRIVATE)).allows(id);
    }
    boolean shortcutEnabled(String id) { return access(preferences).allows(id); }

    // Run on the same queue as manual executions, scheduled checks and app-open events.
    void setShortcutEnabled(String id, boolean enabled) throws Exception {
        store.find(id);
        var access = access(preferences);
        if (access.allows(id) == enabled) return;
        var edit = preferences.edit().putStringSet(ShortcutAccess.KEY, access.withEnabled(id, enabled).paused());
        if (!enabled) for (var r : rules.linked(id)) edit.remove("open/" + r.id());
        if (!edit.commit()) throw new IllegalStateException("단축어 상태를 저장하지 못했어요.");
        if (new AppWatch(context).enabled(id) || rules.linked(id).stream().anyMatch(r -> r.smart() && on(r.id()))) {
            if (enabled) RestoreService.resume(context);
            else RestoreService.stopIfIdle(context); // A pending restoration still owns the service.
        }
        Tiles.refresh(context, id);
    }

    private Set<String> runnable() { return AutomationRule.runnable(rules.all(), ids(), access(preferences), false); }
    List<AutomationRule> smartRules() {
        var running = runnable();
        var list = new ArrayList<AutomationRule>();
        for (var r : rules.all()) if (r.smart() && running.contains(r.id())) list.add(r);
        return list;
    }

    // A smart-only configuration need not wake the process every fifteen minutes.
    // Preserve the old shared cadence if any ordinary rule still needs it.
    private void schedule(Set<String> enabled) {
        if (enabled.isEmpty()) { scheduler.cancel(JOB_ID); return; }
        int minutes = rules.all().stream().filter(r -> enabled.contains(r.id()) && !r.app())
                .mapToInt(r -> r.smart() ? r.trigger().minutes() : 15).min().orElse(15);
        long interval = TimeUnit.MINUTES.toMillis(minutes);
        var existing = scheduler.getPendingJob(JOB_ID);
        if (existing != null && existing.getIntervalMillis() == interval) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, SimCheckJob.class))
                .setPeriodic(interval).setPersisted(true).build();
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS || !scheduled())
            throw new IllegalStateException("예약을 등록할 수 없습니다.");
    }

    boolean enabled() { return !runnable().isEmpty(); }
    boolean on(String id) { return ids().contains(id); }
    boolean active(String shortcutId) { return rules.linked(shortcutId).stream().anyMatch(r -> !r.app() && on(r.id())); }

    void validateManual(ShortcutStore.Shortcut shortcut) throws Exception {
        access(preferences).requireEnabled(shortcut.id());
        if (!shortcut.equals(store.find(shortcut.id())))
            throw new IllegalStateException("단축어가 바뀌었어요. 다시 실행하세요.");
        if (shortcut.writesSim()) {
            if (sim.pending(shortcut.id())) throw new IllegalStateException("이전 전환을 먼저 확인하세요.");
            checkWriter(shortcut.id(), null);
        }
    }

    void validate(String id, List<Workflow.Step> steps) {
        Program.check(steps, null);
        for (var r : rules.linked(id)) r.validate(steps);
    }

    void stop(AutomationRule r) {
        if (r.app()) new AppWatch(context).disable(r.id());
        else disable(r.id());
        var edit = preferences.edit();
        for (String key : List.of("last/","sample/","open/","sim_status_","sim_checked_")) edit.remove(key + r.id());
        edit.apply();
    }

    void change(AutomationRule before, AutomationRule after, int position) throws Exception {
        if (before != null && sim.pending(before.shortcutId()))
            throw new IllegalStateException("이전 회선 전환을 확인한 후 변경하세요.");
        if (after != null) after.validate(store.find(after.shortcutId()).steps());
        var next = AutomationRule.replace(rules.all(), before, after, position);
        if (before != null) stop(before);
        rules.save(next, null);
    }
    String status(String id) { return preferences.getString("sim_status_" + id, "아직 실행 기록이 없습니다."); }
    String checked(String id) { return preferences.getString("sim_checked_" + id, ""); }

    boolean scheduled() { return scheduler.getPendingJob(JOB_ID) != null; }

    ShortcutStore.Evaluation inspectForEnable(AutomationRule rule, Instant now, boolean arm) throws Exception {
        var shortcut = store.find(rule.shortcutId()).configured(rule.trigger());
        if (shortcut.trigger() == null || shortcut.steps().isEmpty())
            throw new IllegalStateException("동작과 실행 조건을 먼저 설정하세요.");
        Program.check(shortcut.steps(),shortcut.trigger());
        var dry = store.inspect(shortcut, now);
        checkDestination(dry.result());
        shortcut.trigger().check(dry.result().variables(), null);
        int mask = DeviceOption.mask(Program.targets(shortcut.steps()));
        if (mask != 0) try (var controls = new DeviceControls(context)) { controls.options.read(mask); }
        if (shortcut.writesSim()) {
            checkWriter(shortcut.id(), rule.id());
            sim.check(shortcut.id(), dry, true, () -> arm);
        }
        return dry;
    }

    void enable(String id) throws Exception {
        var rule = rules.find(id);
        access(preferences).requireEnabled(rule.shortcutId());
        if (on(id) && scheduled()) return;
        var shortcut = store.find(rule.shortcutId()).configured(rule.trigger());
        Instant now = Instant.now();
        if (rule.smart() && !SmartMonitor.allowed(context))
            throw new IllegalStateException("스마트 감지에는 사용정보 접근 허용이 필요해요.");
        var dry = inspectForEnable(rule, now, true);
        var check = shortcut.trigger().check(dry.result().variables(), null);
        var enabled = ids();
        enabled.add(id);
        var editor = preferences.edit().remove(OLD_ACTIVE).putStringSet(ACTIVE, enabled)
                .remove("last/" + id).remove("sample/" + id);
        if (rule.smart()) SmartMonitor.record(editor, rule, shortcut, dry);
        if (shortcut.trigger().mode() == Trigger.Mode.CHANGE) editor.putString("sample/" + id, check.sample());
        if (shortcut.trigger().mode() == Trigger.Mode.DAILY) editor.putLong("last/" + id, now.getEpochSecond());
        if (!preferences.contains("month/" + shortcut.id()) && SimAction.previousMonth(preferences, shortcut.id()) == 0)
            editor.putLong("month/" + shortcut.id(), dry.cycle());
        if (!preferences.contains("observed/" + shortcut.id()) &&
                shortcut.steps().stream().anyMatch(s -> s.period()!=Workflow.Period.PROFILE))
            editor.putLong("observed/" + shortcut.id(), now.getEpochSecond());
        if (!editor.commit()) throw new IllegalStateException("자동 실행 상태를 저장하지 못했습니다.");
        try {
            schedule(enabled);
            if (rule.smart()) RestoreService.ensure(context);
        } catch (Exception error) {
            disable(id);
            throw error;
        }
        report(id, rule.smart() ? "스마트 감지 대기" : "다음 점검 대기");
        // An already-crossed threshold may have no future traffic. Recheck after explicit activation.
        if (rule.smart() && (!dry.result().targets().isEmpty() ||
                preferences.getLong("month/" + shortcut.id(), 0) != dry.cycle()))
            IO.execute(() -> smartTick(rule, dry.observed().toEpochMilli(), true));
    }

    void disable(String id) {
        Set<String> enabled = ids();
        if (!enabled.remove(id)) return;
        boolean smart = preferences.contains(SmartMonitor.PREFIX + id);
        var edit = preferences.edit().remove(OLD_ACTIVE).putStringSet(ACTIVE, enabled).remove("open/" + id);
        SmartMonitor.clear(edit, id);
        if (!edit.commit())
            throw new IllegalStateException("자동 실행을 중지하지 못했습니다.");
        if (smart) RestoreService.stopIfIdle(context);
        if (enabled.isEmpty() || rules.all().stream().noneMatch(r -> enabled.contains(r.id()) && !r.smart()))
            schedule(enabled);
        report(id, "자동 실행 꺼짐");
    }

    private void checkWriter(String id, String ruleId) throws Exception {
        int extra = 0;
        for (var r : rules.linked(id))
            if (!r.app() && on(r.id()) && !r.id().equals(ruleId)) extra++;
        boolean conflict = false;
        for (var other : store.library())
            if (!id.equals(other.id()) && (sim.pending(other.id()) || active(other.id()) && other.writesSim()))
                conflict = true;
        SimPolicy.checkWriter(extra, ruleId == null, conflict);
    }

    static String options(Context context, List<Workflow.Step> actions, boolean write) throws Exception {
        int mask = DeviceOption.mask(actions);
        if (mask == 0) return "";
        if (write) new SettingHold(context).guard(mask);
        try (var controls = new DeviceControls(context)) {
            int before = controls.options.read(mask);
            int after = DeviceOption.desired(actions,before);
            if (write) {
                if ((mask & DeviceOption.DEBUG) != 0 && context.getSystemService(android.app.KeyguardManager.class).isDeviceLocked())
                    throw new IllegalStateException("잠금 상태에서는 디버깅을 변경하지 않아요.");
                if ((after & ~before & DeviceOption.WIRELESS.bit()) != 0) {
                    var cm = context.getSystemService(android.net.ConnectivityManager.class);
                    var wifi = cm.getNetworkCapabilities(cm.getActiveNetwork());
                    if (wifi == null || !wifi.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))
                        throw new IllegalStateException("무선 디버깅을 켜려면 Wi-Fi에 연결하세요.");
                }
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                after = controls.options.change(mask,before,after);
            }
            var result = new ArrayList<String>();
            for (var opt : DeviceOption.values()) if ((mask & opt.bit()) != 0)
                result.add(opt.label + " · " + DeviceOption.status(opt.bit(),before) + " → " + DeviceOption.status(opt.bit(),after));
            return String.join("\n", result);
        }
    }

    private void checkDestination(Workflow.Result result) {
        // Check the selected branch before applying changes, including tile runs.
        if (!result.settings().isEmpty() && result.destination() != null)
            new Destinations(context).resolve(result.destination());
    }

    ShortcutStore.Evaluation manual(ShortcutStore.Shortcut shortcut, boolean execute) throws Exception {
        // Direct service calls cannot authorize a SIM write without foreground confirmation.
        return manual(shortcut,execute,() -> false);
    }

    ShortcutStore.Evaluation manual(ShortcutStore.Shortcut shortcut, boolean execute,
                                    java.util.function.BooleanSupplier foreground) throws Exception {
        if (execute) validateManual(shortcut);
        java.util.function.BooleanSupplier allowed = () -> !Thread.currentThread().isInterrupted()
                && foreground.getAsBoolean() && shortcutEnabled(shortcut.id())
                && !context.getSystemService(android.app.KeyguardManager.class).isDeviceLocked();
        if (execute && shortcut.writesSim() && !allowed.getAsBoolean())
            throw new IllegalStateException("잠금을 해제하고 다시 실행하세요.");
        Program.check(shortcut.steps(), shortcut.trigger());
        var result = store.inspect(shortcut, Instant.now());
        checkDestination(result.result());
        if (!execute && (SimRole.mask(shortcut.steps()) & ~1) != 0)
            try (var bridge = new ShizukuClient(context)) { bridge.checkRoles(SimRole.mask(shortcut.steps())); }
        var destination = result.result().destination();
        boolean restore = destination != null && destination.restore() != RestorePolicy.NONE;
        if (restore || !result.result().settings().isEmpty()) {
            var hold = new SettingHold(context);
            String detail = restore ? "\n" + hold.inspect(result.result()) : "";
            String status = options(context, result.result().settings(), execute && !restore);
            String id = restore && execute ? hold.begin(shortcut.id(), result.result()) : null;
            result = new ShortcutStore.Evaluation(result.result(), result.snapshot(), result.lines(),
                    result.usage(), result.cycle(), status + detail, id, result.observed(), result.measured());
        }
        if (execute) {
            if (shortcut.writesSim()) {
                validateManual(shortcut);
                if (!allowed.getAsBoolean()) throw new IllegalStateException("회선 변경을 취소했어요.");
                sim.check(shortcut.id(), result, false, allowed);
            }
            try {
                store.commit(shortcut, result);
                for (var r : rules.linked(shortcut.id())) if (r.smart() && on(r.id())) {
                    var edit = preferences.edit();
                    SmartMonitor.record(edit, r, shortcut, result);
                    edit.apply();
                }
            }
            catch (Exception failure) {
                new SettingHold(context).launched(result.session(), false);
                throw failure;
            }
        }
        return result;
    }

    void tick() {
        for (String id : new java.util.TreeSet<>(runnable())) {
            if (Thread.currentThread().isInterrupted()) return;
            try {
                if (on(id)) tickOne(rules.find(id), Instant.now(), false);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception error) {
                if (on(id)) report(id, "보류 · " + message(error));
            }
        }
    }

    void smartTick(AutomationRule expected, long sample, boolean event) {
        String id = expected.id();
        try {
            if (!expected.smart() || !runnable().contains(id) || !expected.equals(rules.find(id)) ||
                    sample >= 0 && sample != preferences.getLong(SmartMonitor.PREFIX + id, 0)) return;
            tickOne(expected, Instant.now(), event);
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (Exception error) { if (on(id)) report(id, "보류 · " + message(error)); }
    }

    private void tickOne(AutomationRule r, Instant now, boolean event) throws Exception {
        String id = r.id();
        var shortcut = store.find(r.shortcutId());
        if (sim.pending(shortcut.id())) {
            sim.verify(shortcut.id());
            report(id, "이전 회선 전환 확인 완료");
            return;
        }
        Trigger rule = r.trigger();
        if (rule == null) { disable(id); return; }
        if (r.smart()) {
            if (!SmartMonitor.due(preferences, r, now, Billing.of(shortcut.steps()).cycle(now), event)) return;
        } else if (!rule.due(now, preferences.getLong("last/" + id, 0))) return;
        if (RestorePolicy.configured(shortcut.steps()))
            throw new IllegalStateException("설정 복원은 앱, 홈 화면 바로가기, 빠른 설정에서 직접 실행할 때만 사용해요.");
        var value = store.inspect(shortcut, now);
        var result = value.result();
        var decision = rule.check(result.variables(), preferences.getString("sample/" + id, null));
        if (!on(id) || Thread.currentThread().isInterrupted()) return;
        if (!decision.fire()) {
            preferences.edit().putString("sample/" + id, decision.sample()).apply();
            report(id, "조건 대기");
            return;
        }
        if (shortcut.writesSim()) {
            checkWriter(shortcut.id(), id);
            sim.check(shortcut.id(), value, false, () -> on(id) && !Thread.currentThread().isInterrupted());
        }
        if (!on(id) || Thread.currentThread().isInterrupted()) return;
        apply(id, shortcut, value, now, decision.sample());
    }

    void apply(String id, ShortcutStore.Shortcut shortcut, ShortcutStore.Evaluation value, Instant now, String sample) throws Exception {
        var result = value.result();
        checkDestination(result);
        String settingResult = options(context, result.settings(), true);
        store.commit(shortcut, value);
        var editor = preferences.edit().putLong("last/" + id, now.getEpochSecond())
                .putString("sample/" + id, sample);
        var rule = rules.find(id);
        if (rule.smart()) SmartMonitor.record(editor, rule, shortcut, value);
        var messages = new ArrayList<>(result.messages());
        if (!settingResult.isEmpty()) messages.add(settingResult);
        if (result.destination() != null) {
            editor.putInt("open/" + id, shortcut.steps().indexOf(result.destination()));
            messages.add(result.destination().first() + " · 열기 대기");
        }
        if (!result.targets().isEmpty()) messages.add(result.targetSummary() + " 확인");
        if (messages.isEmpty() && !result.variables().isEmpty() && !shortcut.writesSim()) {
            result.variables().forEach((name, value1) -> messages.add(name + " · " + value1.display()));
        }
        if (!editor.commit()) throw new IllegalStateException("점검 결과를 저장하지 못했습니다.");
        String summary = messages.isEmpty() ? "점검 완료" : String.join("\n", messages);
        report(id, summary.length() > 280 ? summary.substring(0, 280) + "…" : summary);
        AutomationNotifications.completed(context, id, shortcut);
    }

    Workflow.Step queued(String id, ShortcutStore.Shortcut shortcut) {
        int index = preferences.getInt("open/" + id, -1);
        if (!shortcutEnabled(shortcut.id()) || index < 0 || index >= shortcut.steps().size()) return null;
        var step = shortcut.steps().get(index);
        return DeviceOption.of(step) == null && (step.kind() == Workflow.Kind.OPEN || step.kind() == Workflow.Kind.ACTION) ? step : null;
    }

    void opened(String id) {
        preferences.edit().remove("open/" + id).apply();
        report(id, "화면 열기 요청 완료");
    }

    void reportFailure(String id, String reason) { report(id, "등록 실패 · " + reason); }

    void report(String id, String text) {
        String now = java.time.ZonedDateTime.now(SimPolicy.ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern("MM.dd HH:mm"));
        preferences.edit().putString("sim_status_" + id, text).putString("sim_checked_" + id, now).apply();
    }

    static String message(Throwable error) {
        if (error instanceof java.util.concurrent.TimeoutException) return "Shizuku가 제때 응답하지 않았습니다.";
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }
}
