package kr.bbm.foldflow;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.UUID;
import org.json.JSONObject;

/** All transitions (including quick settings and service callbacks) run on Automations.IO.
 * Persist the original snapshot before changing anything, independent of the shortcut library. */
final class SettingHold {
    static final String KEY = "setting_hold_v1", LAST = "last_hold_result";
    private static final String CHECK = "단축어 탭 → 유지 중인 설정에서 직접 복원하세요.";
    private static final long RESTART_WAIT_MS = 45_000L;
    private final Context app;
    private final SharedPreferences prefs;

    SettingHold(Context context) {
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences("fold_flow", Context.MODE_PRIVATE);
    }
    boolean active() { return prefs.contains(KEY); }
    boolean belongsTo(String shortcut) {
        try { return active() && shortcut.equals(load().optString("shortcut")); }
        catch (Exception unreadable) { return false; }
    }
    String last() { return prefs.getString(LAST, ""); }
    private JSONObject load() throws Exception {
        return new JSONObject(prefs.getString(KEY, "{}"));
    }
    String status() {
        if (!active()) return "";
        try {
            var data = load();
            int extra = data.has("members") ? data.getJSONObject("members").length() : 0;
            return data.getString("label") + (extra > 0 ? " 외 " + extra + "개" : "") + " · " + data.getString("status");
        } catch (Exception e) { return "저장한 설정을 확인하세요."; }
    }
    private void save(JSONObject data, String message) throws Exception {
        data.put("status", message);
        if (!prefs.edit().putString(KEY, data.toString()).commit())
            throw new IllegalStateException("복원 정보를 저장하지 못했어요.");
    }
    private void note(JSONObject data, String message) throws Exception {
        if (!message.equals(data.optString("status"))) save(data, message);
    }
    private void finish(String message) {
        if (!prefs.edit().remove(KEY).putString(LAST, message).commit())
            throw new IllegalStateException("복원 기록을 저장하지 못했어요.");
        RestoreService.stopIfIdle(app);
    }
    private static RestorePolicy.Snapshot snapshot(JSONObject data) throws Exception {
        return new RestorePolicy.Snapshot(data.getInt("mask"), data.getInt("original"), data.getInt("applied"));
    }
    private static RestorePolicy policy(JSONObject data) throws Exception {
        return RestorePolicy.valueOf(data.getString("policy"));
    }
    private int boot() { return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
    private boolean locked() { return app.getSystemService(KeyguardManager.class).isDeviceLocked(); }
    private boolean wifi() {
        var cm = app.getSystemService(ConnectivityManager.class);
        var caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    void guard(int mask) throws Exception {
        if (mask != 0 && active() && (snapshot(load()).mask() & mask) != 0)
            throw new IllegalStateException("다른 단축어에서 유지 중인 설정이에요. 먼저 복원하세요.");
    }
    private PackageInfo target(String name) throws Exception {
        if (name.equals(app.getPackageName())) throw new IllegalArgumentException("다른 앱을 선택하세요.");
        return app.getPackageManager().getPackageInfo(name, 0);
    }

    // Covers both preview and execution. No settings change, service start or token use here.
    String inspect(Workflow.Result result) throws Exception {
        var dest = result.destination();
        var mode = dest.restore();
        int mask = DeviceOption.mask(result.settings());
        mode.validate(dest, mask);
        mode.desired(result.settings(), 0);
        var info = target(dest.third());
        String description = "설정 복원 · " + mode.label;
        if (mode.automatic) {
            if (!LocalSim.granted(app)) throw new IllegalStateException("앱 종료를 확인하려면 DUMP 권한이 필요해요.");
            exits(info.packageName);
        }
        if (mode.pauseNext) {
            if (!NextLink.supported(app) || !NextLink.configured(app))
                throw new IllegalStateException("단축어의 더보기 → 필요한 권한에서 Shizuku-Next 인증 토큰을 등록하세요.");
            description += "\nShizuku-Next가 실행 중이면 일시 중지 후 복원";
        }
        return description;
    }
    private java.util.List<ApplicationExitInfo> exits(String pkg) {
        return app.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(pkg, 0, 30);
    }

    // A repeat invocation reopens the app without capturing an already-disabled state.
    String begin(String shortcutId, Workflow.Result result) throws Exception {
        return beginObserved(shortcutId, result, 0);
    }
    String beginObserved(String shortcutId, Workflow.Result result, long observedAt) throws Exception {
        var dest = result.destination();
        var mode = dest.restore();
        var target = target(dest.third());
        int mask = DeviceOption.mask(result.settings());
        if (locked()) throw new IllegalStateException("잠금을 해제한 후 다시 실행하세요.");
        if (boot() < 0) throw new IllegalStateException("기기 재시작 여부를 확인할 수 없어요.");
        try (var controls = new DeviceControls(app)) {
            int before = controls.options.read(mask);
            if (active()) {
                if (observedAt > 0) throw new IllegalStateException("다른 앱의 설정을 유지하고 있어요.");
                var old = load();
                var values = snapshot(old);
                if (!old.getString("shortcut").equals(shortcutId) || !old.getString("pkg").equals(dest.third())
                        || !old.getString("phase").equals("held") || policy(old) != mode
                        || values.mask() != mask || !values.held(before)
                        || mode.desired(result.settings(), values.original()) != before
                        || !sameInstall(old, target) || old.getInt("boot") != boot())
                    throw new IllegalStateException("기존 설정 복원이 끝나지 않았어요. " + CHECK);
                RestoreService.ensure(app);
                old.put("time", System.currentTimeMillis());
                save(old, mode.label + " 복원");
                return null;
            }
            int wanted = mode.desired(result.settings(), before);
            if (wanted == before) return null;
            boolean pause = mode.pauseNext && NextLink.running();
            if (pause && (!ShizukuClient.authorized() || (before & DeviceOption.WIRELESS.bit()) == 0))
                throw new IllegalStateException("무선 디버깅으로 시작한 Shizuku-Next와 AutoFlow 연결을 확인하세요.");
            String id = UUID.randomUUID().toString();
            var data = new JSONObject().put("id", id).put("shortcut", shortcutId)
                    .put("pkg", target.packageName).put("process", target.applicationInfo.processName)
                    .put("label", new Destinations(app).label(target.packageName))
                    .put("uid", target.applicationInfo.uid).put("updated", target.lastUpdateTime)
                    .put("mask", mask).put("original", before).put("applied", wanted)
                    .put("boot", boot()).put("policy", mode.name()).put("phase", "preparing")
                    .put("time", System.currentTimeMillis()).put("restart", false);
            if (observedAt > 0) {
                data.put("time", observedAt);
                if (closed(data, System.currentTimeMillis())) throw new IllegalStateException("앱이 이미 닫혔어요.");
            }
            save(data, "설정 준비 중");
            try {
                RestoreService.ensure(app);
                if (pause) {
                    NextLink.request(app, false);
                    long deadline = SystemClock.elapsedRealtime() + 5000;
                    while (NextLink.running() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100);
                    if (NextLink.running()) throw new IllegalStateException("Shizuku-Next가 중지되지 않았어요. 인증 토큰을 확인하세요.");
                    data.put("restart", true);
                    save(data, "Shizuku-Next 일시 중지");
                }
                if (locked()) throw new IllegalStateException("잠금 해제 후 다시 시도하세요.");
                if (controls.options.change(mask, before, wanted) != wanted || controls.options.read(mask) != wanted)
                    throw new IllegalStateException("기기 설정이 변경됐어요. 다른 자동화를 확인하세요.");
                data.put("time", observedAt > 0 ? observedAt : System.currentTimeMillis()).put("phase", "opening");
                save(data, observedAt > 0 ? "앱 실행 감지 · 설정 적용 중" : "앱 여는 중");
                return id;
            } catch (Exception failure) {
                if (active()) {
                    if (!data.getBoolean("restart") && controls.options.read(mask) == before)
                        finish("설정 변경 중단 · 원래 상태 유지");
                    else rollback(data);
                }
                throw failure;
            }
        }
    }

    // The snapshot belongs to the shortcut. Only packages actually observed share it.
    // Never recapture the already-applied settings when a second selected app opens.
    void join(String shortcut, String pkg, long time) throws Exception {
        var data = load();
        if (!shortcut.equals(data.optString("shortcut")) || !policy(data).automatic ||
                !java.util.Set.of("opening", "held").contains(data.getString("phase")) || boot() != data.getInt("boot")) return;
        var members = data.optJSONObject("members");
        if (members == null) members = new JSONObject();
        var current = data.getString("pkg").equals(pkg) ? data : members.optJSONObject(pkg);
        var info = target(pkg);
        if (current != null) {
            if (!sameInstall(current, info)) { attention(); return; }
            if (time <= current.getLong("time")) return;
            current.put("time", time);
        } else {
            var member = new JSONObject().put("pkg", pkg).put("process", info.applicationInfo.processName)
                    .put("uid", info.applicationInfo.uid).put("updated", info.lastUpdateTime).put("time", time);
            if (closed(member, System.currentTimeMillis())) return;
            members.put(pkg, member);
            data.put("members", members);
        }
        save(data, data.getString("status"));
    }

    private boolean allClosed(JSONObject data, long now) throws Exception {
        if (!closed(data, now)) return false;
        var members = data.optJSONObject("members");
        if (members == null) return true;
        for (var names = members.keys(); names.hasNext();) {
            String name = names.next();
            var member = members.getJSONObject(name);
            if (!sameInstall(member, target(name)) || now < member.getLong("time"))
                throw new IllegalStateException("감지한 앱의 설치 정보가 바뀌었어요.");
            if (!closed(member, now)) return false;
        }
        return true;
    }

    private boolean sameInstall(JSONObject data, PackageInfo info) throws Exception {
        return info.applicationInfo.uid == data.getInt("uid") && info.lastUpdateTime == data.getLong("updated");
    }
    void launched(String id, boolean success) {
        if (id == null) return;
        Automations.IO.execute(() -> {
            try {
                if (!active()) return;
                var data = load();
                if (!id.equals(data.getString("id")) || !"opening".equals(data.getString("phase"))) return;
                if (!success) { rollback(data); return; }
                data.put("phase", "held");
                save(data, policy(data).label + " 복원");
            } catch (Exception e) { attention(); }
        });
    }
    private void rollback(JSONObject data) throws Exception {
        data.put("phase", "restore");
        save(data, "실행 취소 · 설정 복원 중");
        try { restore(data); } catch (Exception e) { attention(); }
    }
    private void attention() {
        try {
            if (active()) {
                var data = load();
                data.put("phase", "check");
                save(data, "자동 복원 보류 · " + CHECK);
            }
        } catch (Exception ignored) { /* Keep the durable snapshot. */ }
    }

    private boolean closed(JSONObject data, long now) throws Exception {
        if (!LocalSim.granted(app)) throw new IllegalStateException("DUMP 권한이 필요해요.");
        for (var record : exits(data.getString("pkg"))) {
            var event = new RestorePolicy.Exit(record.getProcessName(), record.getPackageUid(),
                    record.getTimestamp(), record.getReason() == ApplicationExitInfo.REASON_USER_REQUESTED);
            if (RestorePolicy.closed(event, data.getString("process"), data.getInt("uid"), data.getLong("time"), now))
                return true;
        }
        return false;
    }
    void poll() {
        if (!active()) return;
        try {
            var data = load();
            String phase = data.getString("phase");
            if (phase.equals("check")) return;
            long now = System.currentTimeMillis();
            if (data.getInt("boot") != boot() || now < data.getLong("time")) { attention(); return; }
            switch (phase) {
                case "preparing", "opening" -> {
                    // Process lost before launch was acknowledged. Never guess that an app closed.
                    if (now - data.getLong("time") > 30_000L) attention();
                }
                case "held" -> {
                    if (!sameInstall(data, target(data.getString("pkg")))) { attention(); return; }
                    var mode = policy(data);
                    if (mode.automatic && allClosed(data, now)) {
                        data.put("phase", "restore");
                        save(data, "종료 확인 · 설정 복원 중");
                        restore(data);
                    } else {
                        var values = snapshot(data);
                        if ((values.mask() & DeviceOption.DEBUG) != 0) {
                            try (var controls = new DeviceControls(app)) {
                                if (!values.held(controls.options.read(values.mask()))) {
                                    note(data, "설정 충돌 · 다른 앱의 변경을 확인하세요.");
                                    return;
                                }
                            }
                            note(data, mode.label + " 복원");
                        }
                    }
                }
                case "restore" -> restore(data);
                case "restarting" -> {
                    if (NextLink.running()) finish("이전 설정과 Shizuku-Next를 복원했어요.");
                    else if (now - data.getLong("sent") > RESTART_WAIT_MS)
                        note(data.put("phase", "check"), "기기 설정 복원 완료 · Shizuku-Next 시작을 확인하세요.");
                }
                default -> attention();
            }
        } catch (Exception e) { attention(); }
    }

    private void restore(JSONObject data) throws Exception {
        if (locked()) { note(data, "잠금 해제 후 복원 대기"); return; }
        var values = snapshot(data);
        try (var controls = new DeviceControls(app)) {
            int current = controls.options.read(values.mask());
            int pending = values.pending(current);
            if ((pending & values.original() & DeviceOption.WIRELESS.bit()) != 0 && !wifi()) {
                note(data, "Wi-Fi 연결 후 복원 대기");
                return;
            }
            if (pending != 0) {
                note(data, "설정 복원 중 · 필요한 경우 Wi-Fi 연결을 승인하세요.");
                controls.options.change(pending, current & pending, values.original() & pending);
                if (values.pending(controls.options.read(values.mask())) != 0)
                    throw new IllegalStateException("기기에서 설정을 확인하세요.");
            }
        }
        if (data.getBoolean("restart") && !NextLink.running()) {
            NextLink.request(app, true);
            data.put("sent", System.currentTimeMillis()).put("phase", "restarting");
            save(data, "기기 설정 복원 완료 · Shizuku-Next 연결 대기");
        } else finish("변경했던 설정을 복원했어요.");
    }

    String currentId() {
        try { return load().optString("id"); } catch (Exception e) { return ""; }
    }
    String resolve(String expected, boolean restore) throws Exception {
        if (!active() || !expected.equals(currentId())) throw new IllegalStateException("유지 중인 설정이 달라졌어요.");
        if (restore) {
            var data = load();
            if (data.getInt("boot") != boot())
                throw new IllegalStateException("재부팅 전 기록이에요. 설정을 직접 확인하고 기록을 지우세요.");
            data.put("phase", "restore");
            save(data, "직접 복원 요청");
            try {
                restore(data);
                if (active()) RestoreService.ensure(app);
            } catch (Exception failure) { attention(); throw failure; }
        } else finish("기기 설정을 그대로 두고 복원 기록을 지웠어요.");
        return active() ? status() : last();
    }
}
