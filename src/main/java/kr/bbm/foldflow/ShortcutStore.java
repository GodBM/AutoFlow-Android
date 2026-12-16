package kr.bbm.foldflow;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.provider.Settings;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

final class ShortcutStore {
    static final String LIBRARY = "shortcut_library_v1";
    record Shortcut(String id, String title, List<Workflow.Step> steps, Trigger trigger) {
        Shortcut(String id, String title, List<Workflow.Step> steps) { this(id, title, steps, null); }
        boolean writesSim() {
            return ShortcutOptions.writesSim(steps);
        }
        boolean has(Workflow.Kind kind) { return steps.stream().anyMatch(step -> step.kind() == kind); }
        Shortcut configured(Trigger value) { return new Shortcut(id, title, steps, value); }
        static Shortcut create() { return new Shortcut(java.util.UUID.randomUUID().toString(), "이름 없는 단축어", List.of()); }
    }

    static Trigger trigger(JSONObject o) throws Exception {
        return new Trigger(Trigger.Mode.valueOf(o.getString("mode")), o.getInt("minutes"), o.optString("key"),
                o.optString("comparison"), o.optString("right"), o.optBoolean("reference"),
                java.time.ZoneId.of(o.optString("zone",SimPolicy.ZONE.getId())));
    }

    static JSONObject encodeTrigger(Trigger rule) throws Exception {
        return new JSONObject().put("mode", rule.mode().name()).put("minutes", rule.minutes())
                .put("key", rule.key()).put("comparison", rule.comparison())
                .put("right", rule.right()).put("reference", rule.reference()).put("zone",rule.zone().getId());
    }

    private final Context context;
    private final SharedPreferences preferences;

    ShortcutStore(Context context) {
        this.context = context.getApplicationContext();
        preferences = context.getSharedPreferences("fold_flow", Context.MODE_PRIVATE);
    }

    List<Shortcut> library() throws Exception {
        String content = preferences.getString(LIBRARY, null);
        if (content == null) {
            String old = preferences.getString("blocks", null);
            // Preserve a pre-library draft, but never seed a new installation with personal workflows.
            List<Shortcut> initial = old == null ? List.of() : List.of(
                    new Shortcut("battery-example", "이전 단축어", decode(new JSONArray(old))));
            saveLibrary(initial);
            ShortcutIcon.keepAppearance(preferences, initial);
            return initial;
        }
        var library = decodeLibrary(content);
        // A widget or tile can be the first entry point after updating.
        ShortcutIcon.keepAppearance(preferences, library);
        return library;
    }

    static List<Shortcut> decodeLibrary(String content) throws Exception {
        JSONArray array = new JSONArray(content);
        List<Shortcut> shortcuts = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            JSONObject item = array.getJSONObject(index);
            List<Workflow.Step> old = decode(item.getJSONArray("steps"));
            boolean oldCycle = !item.has("revision") && (item.optBoolean("cycle") ||
                    old.stream().anyMatch(step -> step.kind() == Workflow.Kind.MONTHLY_SIM));
            List<Workflow.Step> steps = oldCycle ? Workflow.migrateCycle(old) : old;
            Trigger rule = oldCycle ? Trigger.interval(15) : item.has("trigger") ? trigger(item.getJSONObject("trigger")) : null;
            shortcuts.add(new Shortcut(item.getString("id"), item.getString("title"), steps, rule));
        }
        return shortcuts;
    }

    Shortcut find(String id) throws Exception {
        for (Shortcut shortcut : library()) if (shortcut.id().equals(id)) return shortcut;
        throw new IllegalStateException("단축어를 찾을 수 없습니다.");
    }

    static String encodeLibrary(List<Shortcut> shortcuts) throws Exception {
        JSONArray array = new JSONArray();
        for (Shortcut shortcut : shortcuts) {
            array.put(new JSONObject().put("id", shortcut.id()).put("title", shortcut.title())
                    .put("revision", 5).put("trigger", shortcut.trigger() == null ? null : encodeTrigger(shortcut.trigger())).put("steps", encode(shortcut.steps())));
        }
        return array.toString();
    }

    void saveLibrary(List<Shortcut> shortcuts) throws Exception {
        var edit = preferences.edit().putString(LIBRARY, encodeLibrary(shortcuts));
        if (preferences.contains(LIBRARY)) {
            var profiles = new java.util.HashMap<String,Billing>();
            for (var old : library()) profiles.put(old.id(), Billing.of(old.steps()));
            for (var s : shortcuts) {
                var prior = profiles.get(s.id());
                var next = Billing.of(s.steps());
                if (prior == null || next.equals(prior)) continue;
                if (prior.day() == next.day() && prior.minute() == next.minute() && prior.zone().equals(next.zone())) continue;
                // Keep the last verified subscription identities. A new cycle must not inherit old byte totals.
                long cycle = next.cycle(Instant.now());
                String key = "sim_record_" + s.id();
                var record = new JSONObject(preferences.getString(key, "{}"));
                if (record.has("pending")) throw new IllegalStateException("이전 회선 전환을 먼저 확인하세요.");
                if (record.has("state")) {
                    record.getJSONObject("state").put("cycle",cycle).put("mainBytes",0).put("shareBytes",0);
                    edit.putString(key,record.toString());
                }
                edit.putLong("month/" + s.id(),cycle);
                for (String k : preferences.getAll().keySet()) if (k.startsWith("mark/" + s.id() + "/")) edit.remove(k);
            }
        }
        if (!edit.commit())
            throw new IllegalStateException("단축어 목록을 저장하지 못했습니다.");
    }

    static List<Workflow.Step> decode(JSONArray array) throws Exception {
        List<Workflow.Step> steps = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            JSONObject block = array.getJSONObject(index);
            steps.add(new Workflow.Step(Workflow.Kind.valueOf(block.getString("kind")),
                    block.getString("first"), block.getString("second"), block.getString("third"),
                    block.getBoolean("reference"), RestorePolicy.valueOf(block.optString("restore", "NONE")),
                    Workflow.Period.valueOf(block.optString("period","PROFILE"))));
        }
        return steps;
    }

    static JSONArray encode(List<Workflow.Step> steps) throws Exception {
        JSONArray array = new JSONArray();
        for (Workflow.Step step : steps) {
            var json = new JSONObject().put("kind", step.kind().name()).put("first", step.first())
                    .put("second", step.second()).put("third", step.third()).put("reference", step.reference()).put("restore", step.restore().name());
            // Do not alter fingerprints of installed widgets, pins or app-open approvals.
            if (step.period() != Workflow.Period.PROFILE) json.put("period",step.period().name());
            array.put(json);
        }
        return array;
    }

    record Evaluation(Workflow.Result result, SimPolicy.Snapshot snapshot, SimPolicy.Lines lines,
                      SimPolicy.Usage usage, long cycle, String optionStatus, String session, Instant observed, Map<Workflow.Source,long[]> measured) {}

    Evaluation inspect(Shortcut shortcut, Instant now) throws Exception {
        try (DeviceValues values = new DeviceValues(shortcut.id(), now, Billing.of(shortcut.steps()))) {
            Workflow.Result result = Workflow.run(shortcut.steps(), values, saved());
            if (result.monthly() != null) values.usage();
            return new Evaluation(result, values.snapshot, values.lines, values.usage, values.billing.cycle(now), "", null, now, Map.copyOf(values.measured));
        }
    }

    void commit(Shortcut shortcut, Evaluation evaluation) throws Exception {
        var editor = preferences.edit();
        if (shortcut.has(Workflow.Kind.SAVE)) putValues(editor, evaluation.result().saved());
        for (var stamp : evaluation.result().stamps()) {
            long start = stamp.period() == Workflow.Period.PROFILE ? evaluation.cycle() :
                    stamp.period().start(evaluation.observed(),java.time.ZoneId.systemDefault(),Billing.of(shortcut.steps()));
            editor.putLong(stamp.period().key(shortcut.id(),stamp.name()),start);
        }
        if (shortcut.steps().stream().anyMatch(s -> s.period()!=Workflow.Period.PROFILE))
            editor.putLong("observed/" + shortcut.id(), evaluation.observed().getEpochSecond());
        editor.putLong("month/" + shortcut.id(), evaluation.cycle());
        if (!editor.commit()) throw new IllegalStateException("실행 결과를 저장하지 못했습니다.");
    }

    private Map<String, Workflow.Value> saved() throws Exception {
        JSONObject table = new JSONObject(preferences.getString("variables", "{}"));
        Map<String, Workflow.Value> values = new LinkedHashMap<>();
        for (java.util.Iterator<String> keys = table.keys(); keys.hasNext();) {
            String key = keys.next();
            JSONObject value = table.getJSONObject(key);
            values.put(key, Workflow.Value.parse(Workflow.Type.valueOf(value.getString("type")), value.getString("value")));
        }
        return values;
    }

    private void putValues(SharedPreferences.Editor editor, Map<String, Workflow.Value> values) throws Exception {
        JSONObject table = new JSONObject();
        for (Map.Entry<String, Workflow.Value> entry : values.entrySet()) {
            Workflow.Value value = entry.getValue();
            table.put(entry.getKey(), new JSONObject().put("type", value.type().name()).put("value", value.raw()));
        }
        editor.putString("variables", table.toString());
    }

    private final class DeviceValues implements AutoCloseable, Workflow.Reader {
        private final String id;
        private final Instant now;
        private final Billing billing;
        DeviceValues(String id, Instant now, Billing billing) { this.id = id; this.now = now; this.billing = billing; }
        private final DeviceControls controls = new DeviceControls(context);
        private SimPolicy.Snapshot snapshot;
        private SimPolicy.Lines lines;
        private SimPolicy.Usage usage;
        private final Map<Workflow.Source,long[]> measured = new java.util.EnumMap<>(Workflow.Source.class);

        private SimPolicy.Lines lines() throws Exception {
            if (lines == null) {
                if (LocalSim.available(context)) lines = LocalSim.lines();
                else {
                    snapshot = controls.bridge().snapshot();
                    lines = snapshot.lines();
                }
            }
            return lines;
        }

        private SimPolicy.Usage usage() throws Exception {
            if (usage == null) {
                var sims = lines();
                long cycle = billing.cycle(now);
                usage = snapshot == null ? LocalSim.read(context, sims, cycle)
                        : controls.bridge().usage(sims.subId(2), sims.subId(1), cycle);
                if (cycle != billing.cycle(Instant.now())) throw new IllegalStateException("조회 중 초기화 주기가 바뀌었어요.");
            }
            return usage;
        }

        @Override public Workflow.Value read(Workflow.Source source) throws Exception { return read(source, ""); }

        @Override public Workflow.Value read(Workflow.Source source, String arg, Workflow.Period period) throws Exception {
            if (period == Workflow.Period.PROFILE) return read(source,arg);
            var zone = java.time.ZoneId.systemDefault();
            long start = period.start(now,zone,billing);
            return switch (source) {
                case HOUR -> number(now.atZone(zone).getHour());
                case MINUTE -> number(now.atZone(zone).getMinute());
                case DAY -> number(now.atZone(zone).getDayOfMonth());
                case NEW_MONTH -> {
                    long prior = preferences.getLong("observed/" + id, 0);
                    if (prior > now.getEpochSecond()) throw new IllegalStateException("기기 날짜를 확인하세요.");
                    yield flag(prior != 0 && prior < start);
                }
                case MARKED -> flag(preferences.getLong(period.key(id,arg),0) == start);
                default -> read(source,arg);
            };
        }

        @Override public Workflow.Value read(Workflow.Source source, String arg) throws Exception {
            return switch (source) {
                case WIRELESS_ADB -> flag(controls.options.read(DeviceOption.WIRELESS.bit()) != 0);
                case DEVICE_FLAG -> {
                    var opt = DeviceOption.lookup(arg);
                    if (opt == null) throw new IllegalArgumentException("지원하지 않는 설정입니다.");
                    yield flag(controls.options.read(opt.bit()) != 0);
                }
                case GPS -> flag(context.getSystemService(android.location.LocationManager.class).isLocationEnabled());
                case VPN -> {
                    var cm = context.getSystemService(ConnectivityManager.class);
                    var net = cm.getNetworkCapabilities(cm.getActiveNetwork());
                    yield flag(net != null && net.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN));
                }
                case AUTO_TIME -> flag(Settings.Global.getInt(context.getContentResolver(),Settings.Global.AUTO_TIME) == 1);
                case AUTO_ZONE -> flag(Settings.Global.getInt(context.getContentResolver(),Settings.Global.AUTO_TIME_ZONE) == 1);
                case RINGER -> Workflow.Value.parse(Workflow.Type.TEXT, switch (audio().getRingerMode()) {
                    case 0 -> "무음"; case 1 -> "진동"; default -> "소리";
                });
                case MUSIC -> number(audio().getStreamVolume(android.media.AudioManager.STREAM_MUSIC));
                case ALARM_VOLUME -> number(audio().getStreamVolume(android.media.AudioManager.STREAM_ALARM));
                case RING_VOLUME -> number(audio().getStreamVolume(android.media.AudioManager.STREAM_RING));
                case HEADSET -> flag(java.util.Arrays.stream(audio().getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS))
                        .anyMatch(v -> switch (v.getType()) {
                            case android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
                                android.media.AudioDeviceInfo.TYPE_USB_HEADSET, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                                android.media.AudioDeviceInfo.TYPE_BLE_HEADSET -> true;
                            default -> false;
                        }));
                case CHARGING -> flag(context.getSystemService(BatteryManager.class).isCharging());
                case HOUR -> number(now.atZone(billing.zone()).getHour());
                case MINUTE -> number(now.atZone(billing.zone()).getMinute());
                case DAY -> number(now.atZone(billing.zone()).getDayOfMonth());
                case NEW_MONTH -> {
                    long month = billing.cycle(now);
                    long prior = preferences.getLong("month/" + id, 0);
                    if (prior == 0) prior = SimAction.previousMonth(preferences, id);
                    if (prior > month) throw new IllegalStateException("이전 월로 돌아가 실행을 보류합니다.");
                    yield flag(prior != 0 && prior < month);
                }
                case MARKED -> flag(preferences.getLong("mark/" + id + "/" + arg, 0) == billing.cycle(now));
                case CALL_MINUTES, SMS_COUNT -> {
                    boolean calls = source == Workflow.Source.CALL_MINUTES;
                    long[] counts = measured.get(source);
                    if (counts == null) {
                        counts = UsageTotals.count(context,lines(),calls,billing.cycle(now),now.toEpochMilli());
                        measured.put(source,counts);
                    }
                    yield Workflow.Value.parse(Workflow.Type.NUMBER, UsageTotals.number(counts[billing.slot(arg)],calls));
                }
                case USAGE_GB -> {
                    long bytes = billing.bytes(usage(), arg);
                    yield Workflow.Value.parse(Workflow.Type.NUMBER, java.math.BigDecimal.valueOf(bytes, 9).toPlainString());
                }
                case APP_VERSION -> {
                    var info = context.getPackageManager().getPackageInfo(arg, 0);
                    yield Workflow.Value.parse(Workflow.Type.TEXT, info.versionName == null
                            ? Long.toString(info.getLongVersionCode()) : info.versionName);
                }
                case AUTO_ROTATE -> flag(Settings.System.getInt(context.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION) != 0);
                case TIMEOUT -> number(Settings.System.getLong(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT) / 1000);
                case POWER_SAVE -> flag(context.getSystemService(android.os.PowerManager.class).isPowerSaveMode());
                case DARK -> flag((android.content.res.Resources.getSystem().getConfiguration().uiMode & 48) == 32);
                case METERED -> flag(context.getSystemService(ConnectivityManager.class).isActiveNetworkMetered());
                case ONLINE -> {
                    ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
                    NetworkCapabilities cap = cm.getNetworkCapabilities(cm.getActiveNetwork());
                    yield flag(cap != null && cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                }
                case BATTERY -> {
                    int value = context.getSystemService(BatteryManager.class)
                            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                    if (value < 0 || value > 100) throw new IllegalStateException("배터리 값을 읽을 수 없습니다.");
                    yield number(value);
                }
                case WIFI -> {
                    ConnectivityManager network = context.getSystemService(ConnectivityManager.class);
                    NetworkCapabilities capabilities = network.getNetworkCapabilities(network.getActiveNetwork());
                    yield flag(capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI));
                }
                case BRIGHTNESS -> number(Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS));
                case FONT_SCALE -> Workflow.Value.parse(Workflow.Type.NUMBER,
                        Float.toString(Settings.System.getFloat(context.getContentResolver(), Settings.System.FONT_SCALE)));
                case MOBILE_ENABLED -> flag(Settings.Global.getInt(context.getContentResolver(), "mobile_data") != 0);
                case AIRPLANE -> flag(Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON) != 0);
                case MAIN_SIM, SHARE_SIM -> Workflow.Value.parse(Workflow.Type.SIM,
                        Integer.toString(source == Workflow.Source.MAIN_SIM ? billing.main() : billing.share()));
                case MAIN_BYTES -> number(billing.bytes(usage(),"main"));
                case SHARE_BYTES -> number(billing.bytes(usage(),"share"));
                case DATA_SIM -> sim(lines().data());
                case VOICE_SIM -> sim(lines().voice());
                case SMS_SIM -> sim(lines().sms());
                case SAVED -> throw new IllegalArgumentException("저장한 변수 이름이 필요합니다.");
            };
        }

        private android.media.AudioManager audio() { return context.getSystemService(android.media.AudioManager.class); }

        private Workflow.Value sim(int subscription) throws Exception {
            for (Map.Entry<Integer, Integer> entry : lines().sims().entrySet()) {
                if (entry.getValue() == subscription)
                    return Workflow.Value.parse(Workflow.Type.SIM, entry.getKey().toString());
            }
            throw new IllegalStateException("지정된 기본 SIM이 없습니다.");
        }

        @Override public void close() { controls.close(); }
    }

    private static Workflow.Value number(long value) { return new Workflow.Value(Workflow.Type.NUMBER, Long.toString(value)); }
    private static Workflow.Value flag(boolean value) { return new Workflow.Value(Workflow.Type.BOOLEAN, Boolean.toString(value)); }
}
