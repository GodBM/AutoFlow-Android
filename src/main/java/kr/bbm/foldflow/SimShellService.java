package kr.bbm.foldflow;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.telephony.SubscriptionInfo;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

public final class SimShellService extends Binder {
    static final String INTERFACE = "kr.bbm.foldflow.DataSim";
    static final int SNAPSHOT = IBinder.FIRST_CALL_TRANSACTION;
    static final int USAGE = SNAPSHOT + 1;
    static final int SWITCH = SNAPSHOT + 2;
    static final int OPTION_READ = SWITCH + 1;
    static final int OPTION_SET = SWITCH + 2;
    static final int CHECK_ROLES = OPTION_SET + 1;
    static final int SET_DEFAULTS = OPTION_SET + 2;
    private static final int DESTROY = 16777115;
    private static final int SHELL_UID = 2000;
    private static final Pattern CALL = Pattern.compile("mCallState=(\\d+)");
    private static final Pattern DATA = Pattern.compile("mActiveDataSubId=(-?\\d+)");
    private final int owner;
    private final Class<?> subscriptionApi;
    private final Object subscription;

    public SimShellService() throws Exception {
        if (Process.myUid() != SHELL_UID) throw new SecurityException("무루팅 Shizuku 셸이 필요합니다.");
        owner = ownerUid();
        Class<?> services = Class.forName("android.os.ServiceManager");
        IBinder binder = (IBinder) services.getMethod("getService", String.class).invoke(null, "isub");
        if (binder == null) throw new IllegalStateException("Android 구독 서비스를 찾을 수 없습니다.");
        subscriptionApi = Class.forName("com.android.internal.telephony.ISub");
        Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
        subscription = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
        attachInterface(null, INTERFACE);
    }

    @Override
    protected synchronized boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == INTERFACE_TRANSACTION) {
            reply.writeString(INTERFACE);
            return true;
        }
        int caller = Binder.getCallingUid();
        if (code == DESTROY && (caller == SHELL_UID || caller == owner)) {
            System.exit(0);
            return true;
        }
        if (code < SNAPSHOT || code > SET_DEFAULTS) return super.onTransact(code, data, reply, flags);
        if (caller != owner) throw new SecurityException("호출 앱이 일치하지 않습니다.");
        data.enforceInterface(INTERFACE);
        long identity = Binder.clearCallingIdentity();
        JSONObject result;
        try {
            result = switch (code) {
                case OPTION_READ -> new JSONObject().put("value", readOptions(data.readInt()));
                case OPTION_SET -> changeOptions(data.readInt(),data.readInt(),data.readInt());
                case CHECK_ROLES -> { capabilities(snapshot(),data.readInt()); yield new JSONObject(); }
                case SET_DEFAULTS -> defaults(data.readInt(),data.readInt(),data.readInt(),data.readInt(),
                        data.readInt(),data.readInt(),data.readInt(),data.readInt(),data.readInt());
                case SNAPSHOT -> DeviceJson.snapshot(snapshot());
                case USAGE -> usage(data.readInt(), data.readInt(), data.readLong());
                case SWITCH -> attempt(data.readInt(), data.readInt(), data.readInt(), data.readInt(),
                        data.readInt(), data.readInt());
                default -> throw new IllegalStateException();
            };
        } catch (Exception failure) {
            Throwable cause = failure instanceof InvocationTargetException && failure.getCause() != null
                    ? failure.getCause() : failure;
            reply.writeNoException();
            reply.writeInt(0);
            reply.writeString(cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
            return true;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        reply.writeNoException();
        reply.writeInt(1);
        reply.writeString(result.toString());
        return true;
    }

    private static boolean setting(String table, String key) throws Exception {
        java.lang.Process process = command("/system/bin/settings", "get", table, key);
        String value;
        try (var lines = reader(process)) { value = lines.readLine(); }
        if (process.waitFor() != 0 || !("1".equals(value) || "0".equals(value)))
            throw new IllegalStateException("기기에서 이 설정의 상태를 지원하지 않아요.");
        return "1".equals(value);
    }

    private static String optionKey(DeviceOption opt) {
        if (opt == DeviceOption.PERCENT && "samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER))
            return "display_battery_percentage";
        return opt.key;
    }

    private static int readOptions(int mask) throws Exception {
        if (mask <= 0 || (mask & ~DeviceOption.ALL) != 0 || (mask & DeviceOption.DEBUG) != 0)
            throw new IllegalArgumentException("지원하지 않는 설정입니다.");
        int state = 0;
        for (var opt : DeviceOption.values()) if ((mask & opt.bit()) != 0) {
            try { if (setting(opt.table, optionKey(opt))) state |= opt.bit(); }
            catch (Exception e) { throw new IllegalStateException(opt.label + " · " + e.getMessage()); }
        }
        return state;
    }

    // Only an authenticated app may select these fixed options. Pairing and policy remain under Android control.
    private static JSONObject changeOptions(int mask, int before, int target) throws Exception {
        int developer = DeviceOption.TOUCHES.bit() | DeviceOption.POINTER.bit();
        if ((mask & developer) != 0 && !setting("global","development_settings_enabled"))
            throw new IllegalStateException("개발자 옵션이 꺼져 있습니다.");
        int value = DeviceOption.apply(new DeviceOption.Access() {
            public int read(int bits) throws Exception { return readOptions(bits); }
            public void set(DeviceOption opt, boolean enabled) throws Exception {
                java.lang.Process p = command("/system/bin/settings", "put", opt.table, optionKey(opt), enabled ? "1" : "0");
                if (p.waitFor() != 0) throw new IllegalStateException(opt.label + " 변경을 시스템이 거절했어요.");
            }
            public void settle() { SystemClock.sleep(150); }
        },mask,before,target);
        return new JSONObject().put("value",value);
    }

    private static int ownerUid() throws Exception {
        java.lang.Process process = command("/system/bin/cmd", "package", "list", "packages", "-U",
                "--user", "0", "kr.bbm.foldflow");
        Pattern owner = Pattern.compile("package:kr\\.bbm\\.foldflow uid:(\\d+)");
        int uid = -1;
        try (BufferedReader output = reader(process)) {
            for (String line; (line = output.readLine()) != null;) {
                Matcher match = owner.matcher(line.trim());
                if (match.matches()) uid = Integer.parseInt(match.group(1));
            }
        }
        if (process.waitFor() != 0 || uid < 10000)
            throw new SecurityException("앱의 Android 사용자 ID를 확인할 수 없습니다.");
        return uid;
    }

    private static java.lang.Process command(String... args) throws IOException {
        return new ProcessBuilder(args).redirectErrorStream(true).start();
    }

    private static BufferedReader reader(java.lang.Process process) {
        return new BufferedReader(new InputStreamReader(process.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
    }

    private int get(String name) throws Exception {
        return (int) subscriptionApi.getMethod(name).invoke(subscription);
    }

    private SimPolicy.Snapshot snapshot() throws Exception {
        java.lang.Process dump = command("/system/bin/dumpsys", "-t", "3", "telephony.registry");
        int active = -1;
        int calls = 0;
        boolean idle = true;
        try (BufferedReader output = reader(dump)) {
            for (String line; (line = output.readLine()) != null;) {
                Matcher data = DATA.matcher(line.trim());
                if (data.matches()) active = Integer.parseInt(data.group(1));
                Matcher call = CALL.matcher(line.trim());
                if (call.matches()) {
                    calls++;
                    idle &= call.group(1).equals("0");
                }
            }
        }
        if (dump.waitFor() != 0 || calls < 2) throw new IOException("두 회선의 통화 상태를 확인할 수 없습니다.");
        int[] ids = (int[]) subscriptionApi.getMethod("getActiveSubIdList", boolean.class).invoke(subscription, true);
        Map<Integer, Integer> sims = new HashMap<>();
        Method slot = subscriptionApi.getMethod("getSlotIndex", int.class);
        Method info = subscriptionApi.getMethod("getActiveSubscriptionInfo", int.class, String.class, String.class);
        for (int id : ids) {
            int oneBased = (int) slot.invoke(subscription, id) + 1;
            if (oneBased <= 0 || sims.put(oneBased, id) != null)
                throw new IOException("SIM 슬롯을 확인할 수 없습니다.");
            SubscriptionInfo profile = (SubscriptionInfo) info.invoke(subscription, id, "com.android.shell", null);
            if (profile == null || profile.getSubscriptionId() != id || profile.getSimSlotIndex() != oneBased - 1)
                throw new IOException("활성 회선의 ID와 SIM 슬롯이 일치하지 않아요.");
        }
        return new SimPolicy.Snapshot(get("getDefaultDataSubId"), active, get("getDefaultVoiceSubId"),
                get("getDefaultSmsSubId"), idle, Map.copyOf(sims));
    }

    private JSONObject usage(int main, int share, long start) throws Exception {
        snapshot().verifyPair(main, share);
        SimPolicy.Usage usage = NetworkUsage.read(main, share, start);
        return new JSONObject().put("main", usage.main()).put("share", usage.share());
    }

    private Method setter(SimRole role) throws Exception {
        return subscriptionApi.getMethod(switch (role) {
            case VOICE -> "setDefaultVoiceSubId";
            case SMS -> "setDefaultSmsSubId";
            case DATA -> "setDefaultDataSubId";
        },int.class);
    }

    private void capabilities(SimPolicy.Snapshot current,int mask) throws Exception {
        if (mask <= 0 || (mask & ~7)!=0 || android.os.Build.VERSION.SDK_INT < 35)
            throw new IllegalStateException("전화·문자 전환에는 Android 15 이상과 회선 지원 정보가 필요해요.");
        current.verifyPair(current.subId(2),current.subId(1));
        Method info = subscriptionApi.getMethod("getActiveSubscriptionInfo", int.class, String.class, String.class);
        for (var role : SimRole.values()) if ((mask & role.bit())!=0) {
            int selected = switch (role) { case DATA -> current.data(); case VOICE -> current.voice(); case SMS -> current.sms(); };
            if (!current.sims().containsValue(selected)) throw new IllegalStateException(role.label+" 기본 회선을 먼저 확인하세요.");
            setter(role);
            int capability = switch (role) {
                case DATA -> android.telephony.SubscriptionManager.SERVICE_CAPABILITY_DATA;
                case VOICE -> android.telephony.SubscriptionManager.SERVICE_CAPABILITY_VOICE;
                case SMS -> android.telephony.SubscriptionManager.SERVICE_CAPABILITY_SMS;
            };
            for (int id : current.sims().values()) {
                var sub = (SubscriptionInfo)info.invoke(subscription,id,"com.android.shell",null);
                if (sub==null || sub.getSubscriptionId()!=id || !sub.getServiceCapabilities().contains(capability))
                    throw new IllegalStateException("두 SIM 모두 "+role.label+" 기능을 지원하는지 확인할 수 없어요.");
            }
        }
    }

    // No atomic multi-default API exists. After a first write, any failure must leave
    // the outstanding journal intact. Never retry or roll back a partially changed set.
    private JSONObject defaults(int main,int share,int data,int voice,int sms,int mask,int toData,int toVoice,int toSms) throws Exception {
        var current = snapshot();
        current.verifyPair(main,share);
        capabilities(current,mask);
        int[] expected = {data,voice,sms};
        int[] desired = {toData,toVoice,toSms};
        for (var role : SimRole.values()) {
            int i=role.ordinal();
            if (desired[i]!=expected[i] && ((mask & role.bit())==0 || (desired[i]!=main && desired[i]!=share)))
                throw new IllegalArgumentException("선택하지 않은 회선 변경입니다.");
        }
        boolean wrote = false;
        for (var role : new SimRole[]{SimRole.VOICE,SimRole.SMS,SimRole.DATA}) {
            int i=role.ordinal();
            if (expected[i]==desired[i]) continue;
            current = snapshot();
            current.verifyPair(main,share);
            if (!current.idle() || !SimPolicy.confirmed(current,expected[0],expected[1],expected[2])) {
                if (!wrote) return new JSONObject().put("accepted",false);
                break;
            }
            setter(role).invoke(subscription,desired[i]);
            wrote = true;
            expected[i] = desired[i];
            long deadline = SystemClock.elapsedRealtime() + 10000;
            do {
                current = snapshot();
                current.verifyPair(main,share);
                if (SimPolicy.confirmed(current,expected[0],expected[1],expected[2]) || !current.idle()) break;
                SystemClock.sleep(350);
            } while (SystemClock.elapsedRealtime() < deadline);
            if (!SimPolicy.confirmed(current,expected[0],expected[1],expected[2]) || !current.idle()) break;
        }
        return new JSONObject().put("accepted",true).put("snapshot",DeviceJson.snapshot(current));
    }

    private JSONObject attempt(int main, int share, int from, int target, int voice, int sms) throws Exception {
        SimPolicy.Snapshot before = snapshot();
        before.verifyPair(main, share);
        if ((target != main && target != share) || from == target
                || !before.idle() || !SimPolicy.confirmed(before, from, voice, sms)) {
            return new JSONObject().put("accepted", false);
        }
        subscriptionApi.getMethod("setDefaultDataSubId", int.class).invoke(subscription, target);
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        SimPolicy.Snapshot after;
        do {
            after = snapshot();
            if (SimPolicy.confirmed(after, target, voice, sms) || after.voice() != voice || after.sms() != sms) break;
            SystemClock.sleep(350);
        } while (SystemClock.elapsedRealtime() < deadline);
        return new JSONObject().put("accepted", true).put("snapshot", DeviceJson.snapshot(after));
    }
}
