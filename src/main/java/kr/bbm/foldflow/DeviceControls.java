package kr.bbm.foldflow;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.Settings;

/** One lazy connection for non-debug options, shared with any SIM reads in this evaluation. */
final class DeviceControls implements AutoCloseable {
    private final Context context;
    private ShizukuClient client;
    final DeviceOption.Batch options;

    DeviceControls(Context context) {
        this.context = context;
        options = new DeviceOption.Split(new DebugSettings(), new DeviceOption.Batch() {
            public int read(int mask) throws Exception { return bridge().readOptions(mask); }
            public int change(int mask, int before, int target) throws Exception {
                return bridge().setOptions(mask, before, target);
            }
        });
    }

    ShizukuClient bridge() throws Exception {
        if (client == null) client = new ShizukuClient(context);
        return client;
    }
    @Override public void close() { if (client != null) client.close(); }

    static boolean granted(Context context) {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private final class DebugSettings implements DeviceOption.Access, DeviceOption.Batch {
        private void check(int mask) {
            if (mask == 0 || (mask & ~DeviceOption.DEBUG) != 0)
                throw new IllegalArgumentException("디버깅 설정만 지원합니다.");
            if (!granted(context)) throw new IllegalStateException("단축어의 더보기 → 필요한 권한에서 시스템 설정 쓰기를 확인하세요.");
        }
        private boolean flag(String key) {
            String value = Settings.Global.getString(context.getContentResolver(), key);
            if (!"0".equals(value) && !"1".equals(value))
                throw new IllegalStateException("디버깅 설정값을 확인할 수 없어요.");
            return "1".equals(value);
        }
        public int read(int mask) {
            check(mask);
            int state = 0;
            for (var opt : DeviceOption.values())
                if ((opt.bit() & mask) != 0 && flag(opt.key)) state |= opt.bit();
            return state;
        }
        public void set(DeviceOption opt, boolean enabled) throws InterruptedException {
            check(opt.bit());
            if (context.getSystemService(android.app.KeyguardManager.class).isDeviceLocked())
                throw new IllegalStateException("잠금 해제 후 다시 시도하세요.");
            if (!flag(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED))
                throw new IllegalStateException("개발자 옵션이 꺼져 있거나 기기에서 상태 확인을 제한했어요.");
            if (!Settings.Global.putInt(context.getContentResolver(), opt.key, enabled ? 1 : 0))
                throw new IllegalStateException(opt.label + " 변경을 시스템이 거절했어요.");
            if (opt == DeviceOption.WIRELESS && enabled) {
                // Android can clear the bit while it asks the user to approve this Wi-Fi.
                // Only Android handles that consent. Do not start changing USB in the meantime.
                long deadline = SystemClock.elapsedRealtime() + 20_000;
                Thread.sleep(1000);
                while (!flag(opt.key)) {
                    if (SystemClock.elapsedRealtime() >= deadline)
                        throw new IllegalStateException("무선 디버깅이 켜지지 않았어요. Wi-Fi 허용 여부를 확인하세요.");
                    Thread.sleep(250);
                }
            }
        }
        public void settle() { SystemClock.sleep(750); }
        public int change(int mask, int before, int target) throws Exception {
            check(mask);
            return DeviceOption.apply(this, mask, before, target);
        }
    }
}
