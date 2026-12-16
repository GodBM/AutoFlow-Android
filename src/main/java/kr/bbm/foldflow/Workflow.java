package kr.bbm.foldflow;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Workflow {
    enum Kind { READ, CONSTANT, IF, ELSE, END, OUTPUT, SAVE, SET_SIM, MONTHLY_SIM, OPEN, MARK, ACTION, RUN, BILLING, RESTORE }
    enum Type { NUMBER, BOOLEAN, TEXT, SIM, ACTION }
    enum Compare { EQ, NE, GE, GT, LE, LT }
    enum Source {
        WIRELESS_ADB("무선 디버깅 켜짐"), DEVICE_FLAG("설정 켜짐"), GPS("위치 사용"), VPN("VPN 연결"),
        AUTO_TIME("자동 날짜 및 시간"), AUTO_ZONE("자동 시간대"), RINGER("소리 모드"), MUSIC("미디어 음량"),
        ALARM_VOLUME("알람 음량"), RING_VOLUME("벨소리 음량"), HEADSET("오디오 기기 연결"), CHARGING("충전 중"), HOUR("현재 시각 (시)"), MINUTE("현재 시각 (분)"), DAY("오늘 날짜 (일)"),
        NEW_MONTH("주기 변경 확인"), MARKED("기록 여부 확인"),
        BATTERY("배터리 잔량 (%)"), WIFI("Wi-Fi 연결 여부"),
        POWER_SAVE("절전 모드"), AUTO_ROTATE("자동 회전"), TIMEOUT("화면 자동 꺼짐 (초)"),
        METERED("종량제 연결"), ONLINE("인터넷 연결"), DARK("시스템 다크 모드"),
        USAGE_GB("이번 달 사용량 (GB)"), CALL_MINUTES("발신 통화 시간 (분)"), SMS_COUNT("발신 SMS (건)"), APP_VERSION("앱 버전"),
        BRIGHTNESS("화면 밝기 (설정값)"), FONT_SCALE("글자 크기 배율"),
        MOBILE_ENABLED("모바일 데이터 켜짐"), AIRPLANE("비행기 모드"),
        MAIN_SIM("메인 SIM"), SHARE_SIM("쉐어 SIM"), MAIN_BYTES("메인 이번 달 사용량 (바이트)"), SHARE_BYTES("데이터쉐어 이번 달 사용량 (바이트)"),
        DATA_SIM("현재 기본 데이터 SIM"), VOICE_SIM("현재 기본 통화 SIM"),
        SMS_SIM("현재 기본 문자 SIM"), SAVED("저장한 변수");
        final String label;
        Source(String label) { this.label = label; }
    }

    // PROFILE preserves the original persisted blocks and custom plan boundaries.
    // Independent calendar periods follow local time, including DST transitions.
    enum Period {
        DAY("매일"), WEEK("매주 월요일"), MONTH("매월 1일"), YEAR("매년 1월 1일"), PROFILE("단축어의 월간 기준");
        final String label;
        Period(String label) { this.label = label; }

        long start(java.time.Instant now, java.time.ZoneId zone, Billing profile) {
            if (this == PROFILE) return profile.cycle(now);
            var date = now.atZone(zone).toLocalDate();
            var first = switch (this) {
                case DAY -> date;
                case WEEK -> date.with(java.time.DayOfWeek.MONDAY);
                case MONTH -> date.withDayOfMonth(1);
                case YEAR -> date.withDayOfYear(1);
                default -> throw new IllegalStateException();
            };
            return first.atStartOfDay(zone).toEpochSecond();
        }
        String key(String id, String mark) {
            return this == PROFILE ? "mark/" + id + "/" + mark : "period/" + id + "/" + name() + "/" + mark;
        }
    }

    record Step(Kind kind, String first, String second, String third, boolean reference, RestorePolicy restore, Period period) {
        Step(Kind kind, String first, String second, String third, boolean reference) {
            this(kind, first, second, third, reference, RestorePolicy.NONE);
        }
        Step(Kind kind, String first, String second, String third, boolean reference, RestorePolicy restore) {
            this(kind, first, second, third, reference, restore, Period.PROFILE);
        }
        Step restoring(RestorePolicy mode) { return new Step(kind, first, second, third, reference, mode, period); }
        Step every(Period p) { return new Step(kind, first, second, third, reference, restore, p); }
    }
    record Value(Type type, String raw) {
        static Value parse(Type type, String raw) {
            if (raw.length() > 1000) throw new IllegalArgumentException("값은 최대 1000자입니다.");
            return switch (type) {
                case NUMBER -> {
                    BigDecimal number = new BigDecimal(raw.trim()).stripTrailingZeros();
                    if (number.precision() > 64 || Math.abs((long) number.scale()) > 64)
                        throw new IllegalArgumentException("숫자 변수의 자릿수가 너무 큽니다.");
                    yield new Value(type, number.toPlainString());
                }
                case BOOLEAN -> {
                    if (!raw.equals("true") && !raw.equals("false"))
                        throw new IllegalArgumentException("참/거짓 값은 true 또는 false여야 합니다.");
                    yield new Value(type, raw);
                }
                case SIM -> {
                    if (!raw.equals("1") && !raw.equals("2"))
                        throw new IllegalArgumentException("SIM 값은 1 또는 2여야 합니다.");
                    yield new Value(type, raw);
                }
                case TEXT -> new Value(type, raw);
                case ACTION -> throw new IllegalArgumentException("앱에서 실행할 기능을 선택하세요.");
            };
        }
        String display() {
            return switch (type) {
                case BOOLEAN -> raw.equals("true") ? "참" : "거짓";
                case SIM -> "SIM " + raw;
                default -> raw;
            };
        }
    }

    interface Reader {
        Value read(Source source) throws Exception;
        default Value read(Source source, String arg, Period period) throws Exception { return read(source,arg); }
        default Value read(Source source, String argument) throws Exception { return read(source); }
    }
    record Result(List<String> messages, Map<String, Value> saved, Integer targetSlot, SimPolicy.Limits monthly, Step destination, List<Step> settings, Map<String, Value> variables, List<Stamp> stamps, Map<SimRole,Integer> targets) {
        String targetSummary() {
            var summary = new java.util.StringJoiner(" · ");
            for (var role : SimRole.values()) if (targets.containsKey(role)) summary.add(role.label + " SIM " + targets.get(role));
            return summary.toString();
        }
        List<String> marks() { return stamps.stream().map(Stamp::name).collect(java.util.stream.Collectors.toList()); }
    }
    record Stamp(Period period, String name) {}
    private record Frame(boolean parent, boolean matches, boolean seenElse) {}

    static Result run(List<Step> steps, Reader reader, Map<String, Value> saved) throws Exception {
        validate(steps);
        ArrayDeque<Frame> frames = new ArrayDeque<>();
        Map<String, Value> variables = new LinkedHashMap<>();
        Map<String, Step> actions = new LinkedHashMap<>();
        Map<String, Value> persistent = new LinkedHashMap<>(saved);
        List<String> messages = new ArrayList<>();
        List<Stamp> marks = new ArrayList<>();
        boolean active = true;
        var targets = new java.util.EnumMap<SimRole,Integer>(SimRole.class);
        Step destination = null;
        var settings = new ArrayList<Step>();
        int effects = 0;
        SimPolicy.Limits monthly = null;
        var billing = Billing.of(steps);
        for (Step step : steps) {
            switch (step.kind()) {
                case IF -> {
                    boolean match = active && comparison(get(variables, step.first()), step, variables);
                    frames.push(new Frame(active, match, false));
                    active = match;
                }
                case ELSE -> {
                    Frame frame = frames.peek();
                    active = frame.parent() && !frame.matches();
                }
                case END -> active = frames.pop().parent();
                default -> {
                    if (!active) continue;
                    switch (step.kind()) {
                        case BILLING -> { }
                        case READ -> {
                            Source source = Source.valueOf(step.second());
                            String arg = step.third();
                            if (SimRole.usage(source.name()) && step.reference()) {
                                var sim = get(variables, arg);
                                if (sim.type() != Type.SIM) throw new IllegalArgumentException("회선 변수는 SIM 유형이어야 해요.");
                                arg = sim.raw();
                            }
                            variables.put(step.first(), source == Source.MAIN_SIM || source == Source.SHARE_SIM
                                    ? Value.parse(Type.SIM, Integer.toString(source == Source.MAIN_SIM ? billing.main() : billing.share()))
                                    : source == Source.SAVED
                                    ? get(persistent, step.third())
                                    : source == Source.MARKED && marks.contains(new Stamp(step.period(), arg))
                                    ? Value.parse(Type.BOOLEAN, "true") : reader.read(source, arg, step.period()));
                        }
                        case MARK -> marks.add(new Stamp(step.period(), step.first()));
                        case RESTORE -> {
                            if (!RestorePolicy.launch(destination) || !step.third().equals(destination.third()))
                                throw new IllegalArgumentException("복원할 앱을 확인하세요.");
                            destination = destination.restoring(step.restore());
                        }
                        case CONSTANT -> variables.put(step.first(), Value.parse(Type.valueOf(step.second()), step.third()));
                        case OUTPUT -> messages.add(step.first() + "  " + get(variables, step.first()).display());
                        case SAVE -> {
                            Value value = get(variables, step.first());
                            if (value.type() == Type.ACTION) throw new IllegalArgumentException("실행 변수는 해당 단축어에서만 사용하세요.");
                            persistent.put(step.second(), value);
                        }
                        case ACTION -> {
                            actions.put(step.first(), step);
                            variables.put(step.first(), new Value(Type.ACTION, step.first()));
                        }
                        case RUN -> {
                            if (get(variables, step.first()).type() != Type.ACTION || !actions.containsKey(step.first()))
                                throw new IllegalArgumentException("먼저 실행 변수를 추가하세요.");
                            var action = actions.get(step.first());
                            effects = DeviceOption.extend(effects,action);
                            if (DeviceOption.of(action) != null) settings.add(action);
                            else destination = action;
                        }
                        case OPEN -> {
                            effects = DeviceOption.extend(effects,step);
                            destination = step;
                        }
                        case SET_SIM -> {
                            Value value = step.reference() ? Value.parse(Type.SIM, Integer.toString(billing.slot(step.first()))) : get(variables, step.first());
                            if (value.type() != Type.SIM) throw new IllegalArgumentException("SIM 동작에는 SIM 유형 변수가 필요합니다.");
                            effects = DeviceOption.extend(effects, step);
                            targets.put(SimRole.of(step), Integer.parseInt(value.raw()));
                        }
                        case MONTHLY_SIM -> {
                            if (monthly != null) throw new IllegalArgumentException("단축어마다 월간 SIM 규칙은 한 개만 둘 수 있습니다.");
                            monthly = new SimPolicy.Limits(limitBytes(get(variables, step.first())),
                                    limitBytes(get(variables, step.second())));
                        }
                        default -> throw new IllegalStateException();
                    }
                }
            }
        }
        if (!targets.isEmpty() && monthly != null)
            throw new IllegalArgumentException("한 경로에서 수동 SIM 변경과 월간 SIM 변경을 함께 실행할 수 없습니다.");
        if ((destination != null || !settings.isEmpty()) && (!targets.isEmpty() || monthly != null))
            throw new IllegalArgumentException("화면 열기와 회선 변경은 별도 단축어로 만들어 주세요.");
        return new Result(List.copyOf(messages), Map.copyOf(persistent), targets.get(SimRole.DATA), monthly, destination, List.copyOf(settings),
                java.util.Collections.unmodifiableMap(new LinkedHashMap<>(variables)), List.copyOf(marks), Map.copyOf(targets));
    }

    static void validate(List<Step> steps) {
        ArrayDeque<Boolean> nested = new ArrayDeque<>();
        if (steps.size() > 64) throw new IllegalArgumentException("단축어는 최대 64개 블록입니다.");
        Billing.of(steps);
        int at = 0;
        for (Step step : steps) {
            if (step.kind() == Kind.BILLING && at != 0) throw new IllegalArgumentException("월간 기준은 맨 앞에 한 번만 둘 수 있어요.");
            at++;
            if (step.kind() == Kind.SET_SIM && step.reference()) Billing.DEFAULT.slot(step.first());
            if (step.kind() == Kind.READ && SimRole.usage(step.second()) && !step.reference()) Billing.DEFAULT.slot(step.third());
            if (step.kind() == Kind.RESTORE) {
                Step target = RestorePolicy.at(steps, at-2);
                if (target == null || step.restore() == RestorePolicy.NONE || target.restore() != RestorePolicy.NONE
                        || !target.third().equals(step.third()) || !target.first().equals(step.first()))
                    throw new IllegalArgumentException("설정 복원을 대상 앱의 실행 동작 바로 뒤에 놓으세요.");
            }
            if (step.kind() != Kind.RESTORE && step.restore() != RestorePolicy.NONE && !RestorePolicy.launch(step))
                throw new IllegalArgumentException("앱 열기에만 복원을 지정할 수 있어요.");
            switch (step.kind()) {
                case IF -> nested.push(false);
                case ELSE -> {
                    if (nested.isEmpty() || nested.pop()) throw new IllegalArgumentException("아니면 앞에 조건이 필요합니다.");
                    nested.push(true);
                }
                case END -> {
                    if (nested.isEmpty()) throw new IllegalArgumentException("조건 끝 앞에 조건이 필요합니다.");
                    nested.pop();
                }
                default -> {}
            }
            if (step.kind() != Kind.ELSE && step.kind() != Kind.END && step.kind() != Kind.OPEN) requireName(step.first());
            if (step.kind() == Kind.SAVE) requireName(step.second());
            if (step.kind() == Kind.MONTHLY_SIM) requireName(step.second());
            if (step.kind() == Kind.READ && (Source.SAVED.name().equals(step.second()) || Source.MARKED.name().equals(step.second()))) requireName(step.third());
            if (step.kind() == Kind.IF && step.reference()) requireName(step.third());
        }
        if (!nested.isEmpty()) throw new IllegalArgumentException("조건 끝 블록을 추가하세요.");
    }

    // Expand only the old three-step layout. Keep edited limits and all unrelated programs.
    static List<Step> expand(List<Step> old) {
        if (old.size() != 3 || old.get(2).kind() != Kind.MONTHLY_SIM) return old;
        Step a = old.get(0), b = old.get(1), rule = old.get(2);
        if (a.kind() != Kind.CONSTANT || b.kind() != Kind.CONSTANT ||
                !a.second().equals("NUMBER") || !b.second().equals("NUMBER") ||
                !a.first().equals(rule.first()) || !b.first().equals(rule.second()) ||
                a.first().equals(b.first())) return old;
        String main = "메인 사용량", share = "쉐어 사용량";
        while (main.equals(a.first()) || main.equals(b.first())) main += " GB";
        while (share.equals(a.first()) || share.equals(b.first())) share += " GB";
        return List.of(
                new Step(Kind.READ, main, Source.USAGE_GB.name(), "2", false),
                new Step(Kind.READ, share, Source.USAGE_GB.name(), "1", false),
                a, b, new Step(Kind.IF, share, "GE", b.first(), true),
                new Step(Kind.SET_SIM, "2", "", "", true),
                new Step(Kind.ELSE, "", "", "", false),
                new Step(Kind.IF, main, "GE", a.first(), true),
                new Step(Kind.SET_SIM, "1", "", "", true),
                new Step(Kind.END, "", "", "", false),
                new Step(Kind.END, "", "", "", false));
    }

    // Migration only. The reset and completion lock are ordinary editable steps.
    static List<Step> migrateCycle(List<Step> original) {
        List<Step> body = expand(original);
        if (body.size() > 55 || body.stream().noneMatch(s -> s.kind() == Kind.SET_SIM)
                || body.stream().anyMatch(s -> s.kind() == Kind.MONTHLY_SIM)) return body;
        String month = freeName(body, "새 달");
        String done = freeName(body, "복귀 완료");
        List<Step> steps = new ArrayList<>();
        // Keep leading inputs available in previews and for triggers even after the monthly return.
        int first = 0;
        while (first < body.size() && (body.get(first).kind() == Kind.READ || body.get(first).kind() == Kind.CONSTANT))
            steps.add(body.get(first++));
        steps.add(new Step(Kind.READ, month, Source.NEW_MONTH.name(), "", false));
        steps.add(new Step(Kind.IF, month, "EQ", "true", false));
        steps.add(new Step(Kind.SET_SIM, "2", "", "", true));
        steps.add(new Step(Kind.ELSE, "", "", "", false));
        steps.add(new Step(Kind.READ, done, Source.MARKED.name(), "복귀", false));
        steps.add(new Step(Kind.IF, done, "EQ", "false", false));
        for (Step step : body.subList(first, body.size())) {
            steps.add(step);
            if (step.kind() == Kind.SET_SIM && step.reference() && step.first().equals("2"))
                steps.add(new Step(Kind.MARK, "복귀", "", "", false));
        }
        steps.add(new Step(Kind.END, "", "", "", false));
        steps.add(new Step(Kind.END, "", "", "", false));
        return steps.size() <= 64 ? List.copyOf(steps) : body;
    }

    private static String freeName(List<Step> steps, String base) {
        var names = new java.util.HashSet<String>();
        for (Step s : steps) names.add(s.first());
        String name = base;
        for (int i = 2; names.contains(name); i++) name = base + " " + i;
        return name;
    }

    private static long limitBytes(Value value) {
        if (value.type() != Type.NUMBER) throw new IllegalArgumentException("데이터 한도에는 숫자 변수가 필요합니다.");
        try {
            long bytes = new BigDecimal(value.raw()).movePointRight(9).longValueExact();
            if (bytes <= 0) throw new ArithmeticException();
            return bytes;
        } catch (ArithmeticException error) {
            throw new IllegalArgumentException("데이터 한도는 양수 GB여야 합니다.", error);
        }
    }

    private static void requireName(String name) {
        if (name.isBlank() || name.length() > 40) throw new IllegalArgumentException("변수 이름은 1~40자로 입력하세요.");
    }

    private static Value get(Map<String, Value> variables, String key) {
        Value value = variables.get(key);
        if (value == null) throw new IllegalArgumentException("정의되지 않은 변수: " + key);
        return value;
    }

    static boolean comparison(Value left, Step step, Map<String, Value> variables) {
        Value right = step.reference() ? get(variables, step.third()) : Value.parse(left.type(), step.third());
        if (left.type() != right.type()) throw new IllegalArgumentException("조건의 두 값은 유형이 같아야 합니다.");
        Compare operation = Compare.valueOf(step.second());
        if (left.type() != Type.NUMBER && operation != Compare.EQ && operation != Compare.NE)
            throw new IllegalArgumentException("크기 비교는 숫자 변수에만 사용할 수 있습니다.");
        int order = left.type() == Type.NUMBER ? new BigDecimal(left.raw()).compareTo(new BigDecimal(right.raw()))
                : left.raw().compareTo(right.raw());
        return switch (operation) {
            case EQ -> order == 0;
            case NE -> order != 0;
            case GE -> order >= 0;
            case GT -> order > 0;
            case LE -> order <= 0;
            case LT -> order < 0;
        };
    }
}
