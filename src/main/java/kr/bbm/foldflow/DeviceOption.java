package kr.bbm.foldflow;

import java.util.ArrayList;
import java.util.List;
import static kr.bbm.foldflow.Workflow.*;

/** Fixed options only. Neither a key nor a shell command can be supplied by a shortcut. */
enum DeviceOption {
    WIRELESS("wireless_adb", "무선 디버깅", "developer", "global", "adb_wifi_enabled"),
    USB("usb_adb", "USB 디버깅", "developer", "global", "adb_enabled"),
    ROTATION("rotate_switch", "자동 회전", "display", "system", "accelerometer_rotation"),
    AUTO_LIGHT("auto_light", "밝기 최적화", "display", "system", "screen_brightness_mode"),
    HAPTIC("haptics", "터치 진동", "sound", "system", "haptic_feedback_enabled"),
    TOUCH("touch_sound", "터치 소리", "sound", "system", "sound_effects_enabled"),
    DIAL("dial_sound", "다이얼 키패드 소리", "sound", "system", "dtmf_tone"),
    LOCK_SOUND("lock_sound", "화면 잠금 소리", "sound", "system", "lockscreen_sounds_enabled"),
    RING_VIBRATE("ring_vibrate", "벨소리와 함께 진동", "sound", "system", "vibrate_when_ringing"),
    CHARGE_SOUND("charge_sound", "충전 소리", "sound", "secure", "charging_sounds_enabled"),
    CHARGE_VIBRATE("charge_vibrate", "충전 진동", "sound", "secure", "charging_vibration_enabled"),
    CAPTIONS("captions_switch", "자막", "captions", "secure", "accessibility_captioning_enabled"),
    INVERT("invert", "색상 반전", "accessibility", "secure", "accessibility_display_inversion_enabled"),
    TOUCHES("touches", "탭 표시", "developer", "system", "show_touches"),
    POINTER("pointer", "포인터 위치", "developer", "system", "pointer_location"),
    PERCENT("percentage", "배터리 잔량 표시", "battery", "system", "status_bar_show_battery_percent");

    final String id, label, page, table, key;
    DeviceOption(String id, String label, String page, String table, String key) {
        this.id = id; this.label = label; this.page = page; this.table = table; this.key = key;
    }
    String detailAction() {
        return this == WIRELESS ? "android.settings.WIRELESS_DEBUGGING_SETTINGS" : null;
    }
    int bit() { return 1 << ordinal(); }
    static final int DEBUG = WIRELESS.bit() | USB.bit();
    static final int ALL = (1 << values().length) - 1;
    static DeviceOption lookup(String id) {
        for (var option : values()) if (option.id.equals(id)) return option;
        return null;
    }
    static DeviceOption of(Step step) {
        return step != null && step.kind() == Kind.ACTION ? lookup(step.second()) : null;
    }
    static int mask(List<Step> items) {
        int mask = 0;
        for (var step : items) {
            var opt = of(step);
            if (opt != null) mask |= opt.bit();
        }
        return mask;
    }
    static boolean only(List<Step> targets) {
        return !targets.isEmpty() && targets.stream().allMatch(s -> of(s) != null);
    }
    static boolean debug(List<Step> targets) { return (mask(targets) & DEBUG) != 0; }
    static String labels(int mask) {
        var labels = new ArrayList<String>();
        for (var opt : values()) if ((mask & opt.bit()) != 0) labels.add(opt.label);
        return String.join(" · ", labels);
    }
    static String mode(Step step) {
        return switch (step.third()) {
            case "" -> "켜기/끄기";
            case "on" -> "켜기";
            case "off" -> "끄기";
            default -> throw new IllegalArgumentException("설정 동작을 다시 선택하세요.");
        };
    }
    static String status(int mask, int state) {
        return (state & mask) == mask ? "켜짐" : (state & mask) == 0 ? "꺼짐" : "일부 켜짐";
    }
    static int extend(int prior, Step action) {
        // Negative terminal effects still exclude app launches and settings. Merged
        // branches reserve each affected role independently, including legacy data.
        if (action.kind() == Kind.SET_SIM) {
            int bit = SimRole.of(action).bit() << 20;
            if ((prior & ALL) != 0 || (prior & bit) != 0)
                throw new IllegalArgumentException("한 경로에서는 같은 종류의 SIM을 한 번만 지정하고 설정 변경과 분리하세요.");
            return prior | Integer.MIN_VALUE | bit;
        }
        var opt = of(action);
        if (opt == null) {
            // Nonnegative values collect settings. Opening a screen or changing
            // the data SIM ends this path, including when branches merge.
            if (prior < 0) throw new IllegalArgumentException("한 경로에서는 화면 열기나 회선 변경을 한 번만 실행할 수 있어요.");
            if (prior != 0 && (action.kind() == Kind.SET_SIM || action.kind() == Kind.MONTHLY_SIM))
                throw new IllegalArgumentException("설정 변경과 회선 변경은 경로를 분리하세요.");
            return -1;
        }
        mode(action);
        if (prior < 0) throw new IllegalArgumentException("설정 변경을 화면 열기 앞으로 옮기세요. 회선 변경은 별도 경로에 두세요.");
        if ((prior & opt.bit()) != 0) throw new IllegalArgumentException(opt.label + " 동작이 한 경로에 두 번 있어요.");
        return prior | opt.bit();
    }
    // All implicit toggles on this path share one switch. Mixed states converge to off.
    static int desired(List<Step> actions, int before) {
        int seen = 0, flip = 0, on = 0;
        for (Step action : actions) {
            seen = extend(seen,action);
            if (seen < 0) throw new IllegalArgumentException("설정 동작만 선택하세요.");
            var opt = of(action);
            if ("on".equals(action.third())) on |= opt.bit();
            if (action.third().isEmpty()) flip |= opt.bit();
        }
        return on | ((before & flip) == 0 ? flip : 0);
    }

    interface Access {
        int read(int mask) throws Exception;
        void set(DeviceOption opt, boolean enabled) throws Exception;
        void settle() throws Exception;
    }
    interface Batch {
        int read(int mask) throws Exception;
        int change(int mask, int before, int target) throws Exception;
    }

    // Apply the shell-dependent part first. Disabling debugging may end that connection.
    static final class Split implements Batch {
        private final Batch local, other;
        Split(Batch local, Batch other) { this.local = local; this.other = other; }
        private int direct(int mask) {
            if (mask <= 0 || (mask & ~ALL) != 0) throw new IllegalArgumentException("지원하지 않는 설정입니다.");
            return mask & DEBUG;
        }
        @Override public int read(int mask) throws Exception {
            int debug = direct(mask), rest = mask & ~debug;
            return (debug == 0 ? 0 : local.read(debug)) | (rest == 0 ? 0 : other.read(rest));
        }
        @Override public int change(int mask, int before, int target) throws Exception {
            int debug = direct(mask), rest = mask & ~debug;
            if (((before | target) & ~mask) != 0) throw new IllegalArgumentException("잘못된 설정 조합입니다.");
            if (debug == 0) return other.change(mask, before, target);
            if (rest == 0) return local.change(mask, before, target);
            int updated = other.change(rest, before & rest, target & rest);
            try {
                return updated | local.change(debug, before & debug, target & debug);
            } catch (Exception failure) {
                if (updated != (before & rest)) try {
                    other.change(rest, updated, before & rest);
                } catch (Exception rollback) {
                    failure.addSuppressed(rollback);
                    throw new IllegalStateException("일부 설정을 복원하지 못했어요. 설정에서 확인하세요.", failure);
                }
                throw failure;
            }
        }
    }
    static int apply(Access access, int mask, int before, int target) throws Exception {
        if (mask <= 0 || (mask & ~ALL) != 0 || ((before | target) & ~mask) != 0)
            throw new IllegalArgumentException("잘못된 설정 조합입니다.");
        if (access.read(mask) != before) throw new IllegalStateException("설정 상태가 달라졌어요. 다시 시도하세요.");
        if (target == before) return before;
        var attempted = new ArrayList<DeviceOption>();
        try {
            for (var opt : values()) if (((before ^ target) & opt.bit()) != 0) {
                attempted.add(opt);
                access.set(opt, (target & opt.bit()) != 0);
            }
            access.settle();
            int actual = access.read(mask);
            if (actual != target) throw new IllegalStateException("기기에서 변경이 적용되지 않았어요.");
            return actual;
        } catch (Exception error) {
            for (int i = attempted.size()-1; i >= 0; i--) {
                var opt = attempted.get(i);
                try {
                    if (access.read(opt.bit()) != (before & opt.bit())) access.set(opt,(before & opt.bit()) != 0);
                } catch (Exception ignored) {}
            }
            boolean restored;
            try { access.settle(); restored = access.read(mask) == before; } catch (Exception ignored) { restored = false; }
            throw new IllegalStateException(error.getMessage() + (restored ? " 이전 상태를 확인했어요." :
                    " 일부 설정을 복원하지 못했어요. 설정에서 확인하세요."),error);
        }
    }
}
