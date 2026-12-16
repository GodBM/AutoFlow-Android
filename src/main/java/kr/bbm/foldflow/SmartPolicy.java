package kr.bbm.foldflow;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static kr.bbm.foldflow.Workflow.*;

/** A traffic hint only selects when to run. The saved program always decides what to do. */
final class SmartPolicy {
    static final List<Integer> BACKUPS = List.of(30, 60, 120, 180, 360);
    static final long MIN = 2L * 1024 * 1024;
    static final long DEFAULT = 256L * 1024 * 1024;

    private static int scale(Step s) {
        if (s.kind() != Kind.READ) return -1;
        return switch (s.second()) {
            case "USAGE_GB" -> 9;
            case "MAIN_BYTES", "SHARE_BYTES" -> 0;
            default -> -1;
        };
    }

    static boolean supported(List<Step> steps) { return steps.stream().anyMatch(s -> scale(s) >= 0); }

    static List<String> marks(List<Step> steps) {
        var names = new ArrayList<String>();
        for (var s : steps) if (s.kind() == Kind.MARK && s.period() == Period.PROFILE &&
                !s.first().isBlank() && !names.contains(s.first())) names.add(s.first());
        return names;
    }

    static void validate(List<Step> steps, String mark) {
        if (!supported(steps)) throw new IllegalArgumentException("스마트 감지에는 모바일 데이터 사용량 변수가 필요해요.");
        if (!mark.isEmpty() && !marks(steps).contains(mark))
            throw new IllegalArgumentException("다음 주기까지 대기할 기준 기록을 다시 선택하세요.");
        for (var s : Program.targets(steps)) if (DeviceOption.of(s) != null && s.third().isEmpty())
            throw new IllegalArgumentException("데이터 점검 때마다 상태가 바뀌지 않도록 켜기나 끄기를 지정하세요.");
    }

    // All mobile networks combined are an upper bound on new traffic on a particular SIM.
    // Never infer SIM identity, remaining allowance, or a write decision from a callback.
    static long threshold(List<Step> steps, Map<String, Value> vars) {
        long nearest = Long.MAX_VALUE;
        for (var read : steps) {
            int scale = scale(read);
            var used = vars.get(read.first());
            if (scale < 0 || used == null || used.type() != Type.NUMBER) continue;
            for (var condition : steps) {
                if (condition.kind() != Kind.IF) continue;
                boolean left = condition.first().equals(read.first());
                boolean right = condition.reference() && condition.third().equals(read.first());
                if (!left && !right) continue;
                Value bound = right ? vars.get(condition.first()) : condition.reference() ?
                        vars.get(condition.third()) : new Value(Type.NUMBER, condition.third());
                if (bound == null || bound.type() != Type.NUMBER) continue;
                try {
                    var delta = new BigDecimal(bound.raw().trim()).subtract(new BigDecimal(used.raw())).movePointRight(scale);
                    if (delta.signum() == 0 && (left && "GT".equals(condition.second()) ||
                            right && "LT".equals(condition.second()))) nearest = MIN;
                    if (delta.signum() > 0 && delta.compareTo(BigDecimal.valueOf(nearest)) < 0)
                        nearest = Math.max(MIN, delta.longValue());
                } catch (NumberFormatException ignored) { /* A branch may not have a numeric sample. */ }
            }
        }
        return nearest == Long.MAX_VALUE ? DEFAULT : nearest;
    }

    static long remaining(long threshold, long base, long mobile) {
        if (base < 0 || mobile < base) return threshold;
        return Math.max(MIN, threshold - (mobile - base));
    }

    static boolean due(long now, long cycle, long previousCycle, long last, int minutes,
                       long base, long mobile, long threshold, boolean event) {
        if (cycle != previousCycle || last == 0 || last > now) return true;
        if (event || (base >= 0 && mobile >= base && mobile - base >= threshold)) return true;
        return now - last >= minutes * 60L - 60;
    }
}
