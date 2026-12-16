package kr.bbm.foldflow;

import android.content.Context;
import android.content.SharedPreferences;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Role-aware actuator. Legacy programs select only the data default. */
final class SimAction {
    static final String CONFIRM = "저장한 조건을 지금 확인하고 필요하면 데이터 회선만 변경해요. 통신이 잠시 끊길 수 있어요. 통화·문자 기본 회선은 유지해요.";
    static String confirm(java.util.List<Workflow.Step> steps) {
        var roles = SimRole.written(steps);
        if (roles.equals(java.util.Set.of(SimRole.DATA))) return CONFIRM;
        return "변경 가능한 기본 회선 · " + SimRole.labels(roles) +
                "\n선택한 회선만 변경해요. 두 SIM 모두 해당 서비스를 지원하는지 확인하세요. 통신 중단이나 추가 요금이 발생할 수 있어요. 여러 항목 중 일부만 적용되면 다음 전환을 보류해요.";
    }
    private final Context context;
    private final SharedPreferences preferences;
    SimAction(Context context, SharedPreferences prefs) { this.context = context; preferences = prefs; }

    private static JSONObject record(SharedPreferences prefs, String id) throws Exception {
        return new JSONObject(prefs.getString("sim_record_" + id, "{}"));
    }
    static long previousMonth(SharedPreferences prefs, String id) throws Exception {
        JSONObject state = record(prefs, id).optJSONObject("state");
        return state == null ? 0 : state.getLong("cycle");
    }
    boolean pending(String id) {
        try { return record(preferences, id).has("pending"); }
        catch (Exception error) { return true; }
    }

    void verify(String id) throws Exception {
        JSONObject pending = record(preferences, id).getJSONObject("pending");
        try (var bridge = new ShizukuClient(context)) { reconcile(id, bridge.snapshot(), pending); }
    }

    void check(String id, ShortcutStore.Evaluation evaluation, boolean arm, BooleanSupplier allowed) throws Exception {
        long cycle = evaluation.cycle();
        var result = evaluation.result();
        var steps = new ShortcutStore(context).find(id).steps();
        var billing = Billing.of(steps);
        int mask = SimRole.mask(steps);
        boolean expanded = (mask & ~SimRole.DATA.bit()) != 0;
        var record = record(preferences, id);
        if (record.has("pending")) throw new IllegalStateException("이전 전환을 먼저 확인하세요.");
        // Preflight already holds a fresh snapshot. Rebinding immediately after a Shizuku
        // disconnect may race service teardown. Actual writes always re-read the device.
        try (var bridge = arm && !expanded && evaluation.snapshot() != null ? null : new ShizukuClient(context)) {
            var current = bridge == null ? evaluation.snapshot() : bridge.snapshot();
            int main = current.subId(2), share = current.subId(1);
            current.verifyPair(main, share);
            if ((evaluation.snapshot() != null && !current.equals(evaluation.snapshot()))
                    || (evaluation.lines() != null && !current.lines().equals(evaluation.lines())))
                throw new IllegalStateException("조회 중 회선 상태가 바뀌었습니다.");
            if (!current.idle() || !SimPolicy.confirmed(current, current.data(), current.voice(), current.sms())
                    || (current.data() != main && current.data() != share))
                throw new IllegalStateException("통화 또는 회선 전환이 끝날 때까지 보류합니다.");
            if (expanded) bridge.checkRoles(mask);
            JSONObject previous = record.optJSONObject("checks");
            JSONObject checks = new JSONObject().put("cycle",cycle);
            if (previous != null && previous.optLong("cycle")==cycle) {
                checks = new JSONObject(previous.toString());
            }
            for (var role : new SimRole[]{SimRole.VOICE, SimRole.SMS}) {
                if ((mask & role.bit())!=0) {
                    int selected = role==SimRole.VOICE ? current.voice() : current.sms();
                    if (previous!=null && previous.optInt(role.name(),selected)!=selected)
                        throw new IllegalStateException(role.label+" 기본 회선이 앱 밖에서 변경되어 보류했어요.");
                    checks.put(role.name(),selected);
                }
                long[] totals = evaluation.measured().get(role.source);
                if (totals!=null) for (int i=1;i<=2;i++) {
                    String key = role.source.name()+i;
                    if (totals[i] < checks.optLong(key,0)) throw new IllegalStateException(role.label+" 기록이 줄어 전환을 보류했어요.");
                    checks.put(key,totals[i]);
                }
            }
            var old = record.has("state") ? decode(record.getJSONObject("state")) : null;
            if (old != null) {
                current.verifyPair(old.main(), old.share());
                if (cycle < old.cycle()) throw new IllegalStateException("기기 날짜를 확인하세요.");
                if (current.data() != (old.phase() == SimPolicy.Phase.SHARE ? share : main))
                    throw new IllegalStateException("회선이 앱 밖에서 변경되어 보류했습니다.");
            }
            var usage = evaluation.usage() != null ? evaluation.usage() :
                    old != null && old.cycle() == cycle ? old.usage() : new SimPolicy.Usage(0, 0);
            if (old != null && old.cycle() == cycle &&
                    (usage.main() < old.usage().main() || usage.share() < old.usage().share()))
                throw new IllegalStateException("사용량이 줄어 전환을 보류합니다.");
            var phase = current.data() == share ? SimPolicy.Phase.SHARE : SimPolicy.Phase.MAIN;
            var state = new SimPolicy.State(phase, cycle, main, share, usage);
            Integer slot = result.targetSlot();
            // Backwards compatibility for nonstandard pre-0.3 programs only.
            if (result.monthly() != null) {
                if (billing.main() == 2) {
                    var next = SimPolicy.plan(old == null ? state : old, current, cycle, usage, result.monthly()).next();
                    slot = next.phase().slot();
                } else {
                    slot = old != null && cycle > old.cycle() || billing.bytes(usage,"share") >= result.monthly().share()
                            ? billing.main() : billing.bytes(usage,"main") >= result.monthly().main() ? billing.share() : null;
                }
            }
            if (billing.cycle(Instant.now()) != cycle) throw new IllegalStateException("조회 중 기준 월이 바뀌었습니다.");
            if (arm) {
                if (old == null && allowed.getAsBoolean()) write(id, state, null, false,checks);
                return;
            }
            if (!allowed.getAsBoolean()) throw new InterruptedException();
            int target = slot==null ? current.data() : current.subId(slot);
            int voice = result.targets().containsKey(SimRole.VOICE) ? current.subId(result.targets().get(SimRole.VOICE)) : current.voice();
            int sms = result.targets().containsKey(SimRole.SMS) ? current.subId(result.targets().get(SimRole.SMS)) : current.sms();
            if (SimPolicy.confirmed(current,target,voice,sms)) {
                write(id,state,null,false,checks);
                return;
            }
            SimPolicy.checkInterval(preferences.getLong("last_data_switch_ms",0),System.currentTimeMillis());
            var next = new SimPolicy.State(target == share ? SimPolicy.Phase.SHARE : SimPolicy.Phase.MAIN,cycle,main,share,usage);
            var afterChecks = new JSONObject(checks.toString());
            if ((mask & SimRole.VOICE.bit())!=0) afterChecks.put("VOICE",voice);
            if ((mask & SimRole.SMS.bit())!=0) afterChecks.put("SMS",sms);
            var pending = new JSONObject().put("target",target).put("voice",voice).put("sms",sms)
                    .put("next",encode(next)).put("checks",afterChecks);
            write(id,old == null ? state : old,pending,false,checks);
            if (!allowed.getAsBoolean()) {
                write(id, old == null ? state : old, null,false,checks);
                throw new InterruptedException();
            }
            var after = expanded ? bridge.setDefaults(main,share,current,mask,target,voice,sms) : bridge.setData(main, share, current, target);
            if (after == null) {
                write(id, old == null ? state : old, null,false,checks);
                throw new IllegalStateException("회선 상태가 변경되어 전환을 보류했습니다.");
            }
            reconcile(id, after, pending);
        }
    }

    private void reconcile(String id, SimPolicy.Snapshot snapshot, JSONObject pending) throws Exception {
        SimPolicy.State next = decode(pending.getJSONObject("next"));
        snapshot.verifyPair(next.main(), next.share());
        if (!SimPolicy.confirmed(snapshot, pending.getInt("target"), pending.getInt("voice"), pending.getInt("sms")))
            throw new IllegalStateException("이전 전환을 확인하지 못했습니다. 추가 전환을 보류합니다.");
        // Commit cooldown and confirmed state together, including crash recovery.
        write(id,next,null,true,pending.optJSONObject("checks"));
    }

    private void write(String id, SimPolicy.State state, JSONObject pending, boolean switched, JSONObject checks) throws Exception {
        JSONObject json = new JSONObject().put("state", encode(state)).put("checks",checks);
        if (pending != null) json.put("pending", pending);
        var edit = preferences.edit().putString("sim_record_" + id, json.toString());
        if (switched) edit.putLong("last_data_switch_ms",System.currentTimeMillis());
        if (!edit.commit())
            throw new IllegalStateException("전환 상태를 기기에 저장하지 못했습니다.");
    }

    private static JSONObject encode(SimPolicy.State state) throws Exception {
        return new JSONObject().put("phase", state.phase().name()).put("cycle", state.cycle())
                .put("main", state.main()).put("share", state.share())
                .put("mainBytes", state.usage().main()).put("shareBytes", state.usage().share());
    }

    private static SimPolicy.State decode(JSONObject state) throws Exception {
        return new SimPolicy.State(SimPolicy.Phase.valueOf(state.getString("phase")), state.getLong("cycle"),
                state.getInt("main"), state.getInt("share"),
                new SimPolicy.Usage(state.getLong("mainBytes"), state.getLong("shareBytes")));
    }

}
