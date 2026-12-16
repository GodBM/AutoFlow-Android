package kr.bbm.foldflow;

import static kr.bbm.foldflow.Workflow.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Performs structural checks without reading a device, invoking a target or writing state. */
final class Program {
    static final String ADB = "wireless_adb";
    static boolean wireless(Step step) {
        return step != null && step.kind() == Kind.ACTION && ADB.equals(step.second()) && step.third().isEmpty();
    }
    static boolean declares(Step step) {
        return step.kind() == Kind.READ || step.kind() == Kind.CONSTANT || step.kind() == Kind.ACTION;
    }
    static String unique(List<Step> steps, String base) {
        var names = new HashSet<String>();
        for (Step s : steps) if (declares(s)) names.add(s.first());
        String candidate = trim(base, 40);
        for (int i = 2; names.contains(candidate); i++) {
            String suffix = " " + i;
            candidate = trim(base, 40 - suffix.length()) + suffix;
        }
        return candidate;
    }
    private static String trim(String text, int length) {
        if (text.length() <= length) return text;
        return text.substring(0, Character.isHighSurrogate(text.charAt(length-1)) ? length-1 : length).trim();
    }
    static List<Step> duplicate(List<Step> steps, int index) {
        Step s = steps.get(index);
        if (!declares(s)) throw new IllegalArgumentException("변수만 복제할 수 있습니다.");
        var copy = new ArrayList<>(steps);
        copy.add(index + 1, new Step(s.kind(), unique(steps, s.first()), s.second(), s.third(), s.reference(), s.restore(), s.period()));
        return copy;
    }
    static List<Step> targets(List<Step> steps) {
        var result = new ArrayList<Step>();
        var actions = new HashMap<String, Step>();
        for (int i=0; i<steps.size(); i++) {
            var s = steps.get(i);
            if (s.kind() == Kind.ACTION) actions.put(s.first(), s);
            if (s.kind() == Kind.OPEN) result.add(RestorePolicy.attached(steps,i,s));
            if (s.kind() == Kind.RUN && actions.containsKey(s.first()))
                result.add(RestorePolicy.attached(steps,i,actions.get(s.first())));
        }
        return result.stream().distinct().collect(java.util.stream.Collectors.toList());
    }

    private static Type type(Step s) {
        if (s.kind() == Kind.ACTION) return Type.ACTION;
        if (s.kind() == Kind.CONSTANT) return Value.parse(Type.valueOf(s.second()), s.third()).type();
        return switch (Source.valueOf(s.second())) {
            case CHARGING, NEW_MONTH, MARKED, WIFI, POWER_SAVE, AUTO_ROTATE, METERED, ONLINE,
                    DARK, MOBILE_ENABLED, AIRPLANE, WIRELESS_ADB, DEVICE_FLAG, GPS, VPN, AUTO_TIME, AUTO_ZONE, HEADSET -> Type.BOOLEAN;
            case MUSIC, ALARM_VOLUME, RING_VOLUME, HOUR, MINUTE, DAY, BATTERY, TIMEOUT, USAGE_GB, CALL_MINUTES, SMS_COUNT, BRIGHTNESS, FONT_SCALE, MAIN_BYTES, SHARE_BYTES -> Type.NUMBER;
            case MAIN_SIM, SHARE_SIM, DATA_SIM, VOICE_SIM, SMS_SIM -> Type.SIM;
            case RINGER, APP_VERSION -> Type.TEXT;
            case SAVED -> null; // Typed at run time by the stored value.
        };
    }

    private static Type require(Map<String, Type> vars, String name) {
        if (!vars.containsKey(name)) throw new IllegalArgumentException("‘" + name + "’ 변수를 이 동작보다 앞에, 같은 경로에 두세요.");
        return vars.get(name);
    }

    private static void condition(Map<String, Type> vars, Step s) {
        Type left = require(vars, s.first());
        Type right = s.reference() ? require(vars, s.third()) : left;
        if (left == Type.ACTION || right == Type.ACTION) throw new IllegalArgumentException("실행 변수 대신 상태 값을 조건으로 사용하세요.");
        if (left != null && right != null && left != right) throw new IllegalArgumentException("비교할 두 값의 유형이 다릅니다.");
        if (left != null && !s.reference()) Value.parse(left, s.third());
        Compare op = Compare.valueOf(s.second());
        if (op != Compare.EQ && op != Compare.NE && (left != null && left != Type.NUMBER || right != null && right != Type.NUMBER))
            throw new IllegalArgumentException("크기 비교에는 숫자만 사용할 수 있습니다.");
    }

    // The union prevents duplicate writes. The intersection proves an explicit
    // restore action has a setting to restore for every path reaching the launch.
    private record Branch(Map<String, Type> before, int priorEffect, int thenEffect, int priorMask, int thenMask) {}
    static void check(List<Step> steps, Trigger trigger) {
        Workflow.validate(steps);
        var defined = new HashSet<String>();
        var vars = new HashMap<String, Type>();
        var stack = new ArrayDeque<Branch>();
        int effect = 0, guaranteed = 0;
        var actions = new HashMap<String,Step>();
        int index = 0;
        try {
            for (Step s : steps) {
                index++;
                if (declares(s)) {
                    if (!defined.add(s.first())) throw new IllegalArgumentException("‘" + s.first() + "’ 변수 이름이 중복됩니다.");
                    vars.put(s.first(), type(s));
                    if (s.kind() == Kind.ACTION) actions.put(s.first(),s);
                }
                switch (s.kind()) {
                    case IF -> {
                        condition(vars, s);
                        stack.push(new Branch(new HashMap<>(vars), effect, 0, guaranteed, guaranteed));
                    }
                    case ELSE -> {
                        var b = stack.pop();
                        stack.push(new Branch(b.before(), b.priorEffect(), effect, b.priorMask(), guaranteed));
                        vars = new HashMap<>(b.before());
                        effect = b.priorEffect();
                        guaranteed = b.priorMask();
                    }
                    case END -> {
                        var b = stack.pop();
                        vars = new HashMap<>(b.before());
                        effect |= b.thenEffect();
                        guaranteed &= b.thenMask();
                    }
                    case READ -> {
                        if (s.reference() && SimRole.usage(s.second())) {
                            Type t = require(vars,s.third());
                            if (t != null && t != Type.SIM) throw new IllegalArgumentException("사용량을 조회할 SIM 변수를 선택하세요.");
                        }
                    }
                    case SAVE, OUTPUT -> {
                        if (require(vars, s.first()) == Type.ACTION && s.kind() == Kind.SAVE)
                            throw new IllegalArgumentException("실행 변수는 이 단축어 안에서만 사용하세요.");
                    }
                    case RUN, OPEN, SET_SIM, MONTHLY_SIM -> {
                        if (s.kind() == Kind.RUN && require(vars, s.first()) != Type.ACTION)
                            throw new IllegalArgumentException("실행할 앱이나 기능 변수를 선택하세요.");
                        if (s.kind() == Kind.SET_SIM && !s.reference()) {
                            Type t = require(vars, s.first());
                            if (t != null && t != Type.SIM) throw new IllegalArgumentException("SIM 유형 변수를 선택하세요.");
                        }
                        if (s.kind() == Kind.MONTHLY_SIM)
                            for (String name : List.of(s.first(), s.second())) {
                                Type t = require(vars, name);
                                if (t != null && t != Type.NUMBER) throw new IllegalArgumentException("한도는 숫자 변수로 지정하세요.");
                            }
                        var target = s.kind() == Kind.RUN ? actions.get(s.first()) : s;
                        var bound = RestorePolicy.attached(steps,index-1,target);
                        if (target != bound) bound.restore().validate(bound,guaranteed);
                        target = bound;
                        target.restore().validate(target, effect);
                        effect = DeviceOption.extend(effect, target);
                        var opt = DeviceOption.of(target);
                        if (opt != null) guaranteed |= opt.bit();
                    }
                    default -> {}
                }
            }
            index = 0;
            if (RestorePolicy.configured(steps)) {
                if (trigger != null) throw new IllegalArgumentException("설정 복원은 시간이나 변수 조건과 함께 사용할 수 없어요. ‘앱을 열 때’ 조건을 확인하세요.");
                var targets = targets(steps);
                for (Step step : steps)
                    if (step.kind()!=Kind.RESTORE && step.restore() != RestorePolicy.NONE && !targets.contains(step))
                        throw new IllegalArgumentException("복원할 앱의 실행 동작이 필요해요.");
                for (var step : targets)
                    if (DeviceOption.debug(List.of(step)) && !"off".equals(step.third()))
                        throw new IllegalArgumentException("디버깅 동작을 ‘끄기’로 지정하세요.");
            }
            if (trigger != null && trigger.mode() == Trigger.Mode.SMART) SmartPolicy.validate(steps, trigger.key());
            if (trigger != null && trigger.mode() == Trigger.Mode.CHANGE) require(vars, trigger.key());
            if (trigger != null && trigger.mode() == Trigger.Mode.MATCH)
                condition(vars, new Step(Kind.IF, trigger.key(), trigger.comparison(), trigger.right(), trigger.reference()));
        } catch (IllegalArgumentException error) {
            String why = error instanceof NumberFormatException ? "숫자 값을 확인하세요." : error.getMessage();
            throw new IllegalArgumentException((index > 0 ? index + "번째 동작 · " : "실행 조건 · ") + why);
        }
    }
}
