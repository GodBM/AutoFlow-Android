package kr.bbm.foldflow;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import static kr.bbm.foldflow.Workflow.*;

/** A shortcut-local profile. Physical slot order in modem snapshots and historical counters never changes. */
record Billing(int main, int day, int minute, ZoneId zone) {
    static final Billing DEFAULT = new Billing(2, 1, 0, SimPolicy.ZONE);
    // Legacy role references keep their original identifiers and remain editable.
    // New programs select a physical slot or a user-defined SIM variable.
    static boolean usesAliases(List<Step> steps) {
        return steps.stream().anyMatch(s -> switch (s.kind()) {
            case MONTHLY_SIM -> true;
            case SET_SIM -> s.reference() && alias(s.first());
            case READ -> s.second().equals("MAIN_SIM") || s.second().equals("SHARE_SIM")
                    || SimRole.usage(s.second()) && !s.reference() && alias(s.third());
            default -> false;
        });
    }
    private static boolean alias(String value) { return value.equals("main") || value.equals("share"); }
    static List<String> targets(List<Step> steps) {
        return usesAliases(steps) ? List.of("1", "2", "main", "share") : List.of("1", "2");
    }
    Billing {
        if (main < 1 || main > 2 || day < 1 || day > 31 || minute < 0 || minute >= 1440 || zone == null)
            throw new IllegalArgumentException("SIM, 날짜, 시각을 확인하세요.");
    }

    int share() { return 3 - main; }
    int slot(String arg) {
        return switch (arg) {
            case "main" -> main;
            case "share" -> share();
            case "1" -> 1;
            case "2" -> 2;
            default -> throw new IllegalArgumentException("SIM을 선택하세요.");
        };
    }
    String label(String arg) {
        return switch (arg) {
            case "main" -> "메인 · SIM " + main;
            case "share" -> "쉐어 · SIM " + share();
            default -> "SIM " + arg;
        };
    }
    long bytes(SimPolicy.Usage counters, String arg) { return slot(arg) == 2 ? counters.main() : counters.share(); }
    private long boundary(YearMonth ym) {
        return ym.atDay(Math.min(day, ym.lengthOfMonth())).atTime(minute/60, minute%60).atZone(zone).toEpochSecond();
    }
    long cycle(Instant now) {
        var ym = YearMonth.from(now.atZone(zone));
        long start = boundary(ym);
        return start <= now.getEpochSecond() ? start : boundary(ym.minusMonths(1));
    }
    long nextCycle(Instant now) {
        var month = YearMonth.from(now.atZone(zone));
        long start = boundary(month);
        return start > now.getEpochSecond() ? start : boundary(month.plusMonths(1));
    }
    String summary() {
        return String.format(Locale.ROOT, "메인 SIM %d · 쉐어 SIM %d\n매월 %d일 %02d:%02d · %s",
                main, share(), day, minute/60, minute%60, zone.getId());
    }
    Step step() {
        return new Step(Kind.BILLING, Integer.toString(main), Integer.toString(day), minute + "|" + zone.getId(), false);
    }
    static Billing of(List<Step> steps) {
        if (steps.isEmpty() || steps.get(0).kind() != Kind.BILLING) return DEFAULT;
        var s = steps.get(0);
        try {
            int split = s.third().indexOf('|');
            return new Billing(Integer.parseInt(s.first()), Integer.parseInt(s.second()),
                    Integer.parseInt(s.third().substring(0,split)), ZoneId.of(s.third().substring(split+1)));
        } catch (RuntimeException e) { throw new IllegalArgumentException("데이터 초기화 기준을 확인하세요."); }
    }
    String periodLabel() {
        return String.format(Locale.ROOT, "매월 %d일 %02d:%02d · %s",day,minute/60,minute%60,zone.getId());
    }
    // Converting explicit slots is opt-in. Never change SIM-valued constants or variable references.
    List<Step> byRole(List<Step> steps) {
        var result = new ArrayList<Step>();
        for (var step : steps) {
            if (step.kind() == Kind.SET_SIM && step.reference() && literal(step.first()))
                step = new Step(Kind.SET_SIM, role(step.first()), step.second(), "", true);
            if (step.kind() == Kind.READ && SimRole.usage(step.second()) && !step.reference() && literal(step.third()))
                step = new Step(Kind.READ, step.first(), step.second(), role(step.third()), false);
            result.add(step);
        }
        return result;
    }
    static boolean literal(String key) { return key.equals("1") || key.equals("2"); }
    private String role(String key) { return slot(key) == main ? "main" : "share"; }
}
