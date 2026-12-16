package kr.bbm.foldflow;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** A trigger observes a dry run. Only a firing decision may commit that run's effects. */
record Trigger(Mode mode, int minutes, String key, String comparison, String right, boolean reference, java.time.ZoneId zone) {
    Trigger(Mode mode, int minutes, String key, String comparison, String right, boolean reference) {
        this(mode, minutes, key, comparison, right, reference, SimPolicy.ZONE);
    }
    enum Mode { INTERVAL, DAILY, CHANGE, MATCH, SMART }
    record Decision(boolean fire, String sample) {}
    static final List<Integer> INTERVALS = List.of(15, 30, 60, 120, 360, 720, 1440);
    static final String[] OPERATORS = {"=", "≠", "≥", ">", "≤", "<"};

    static Trigger interval(int minutes) { return new Trigger(Mode.INTERVAL, minutes, "", "", "", false); }

    Trigger {
        if (mode != Mode.MATCH) { comparison = ""; right = ""; reference = false; }
        if (mode == Mode.INTERVAL || mode == Mode.DAILY) key = "";
        else if (mode != Mode.SMART) minutes = 0;
        if (mode == Mode.SMART && !SmartPolicy.BACKUPS.contains(minutes))
            throw new IllegalArgumentException("스마트 감지의 보조 점검 간격을 확인하세요.");
        if (mode != Mode.DAILY) zone = SimPolicy.ZONE;
        if (mode == Mode.INTERVAL && minutes < 15)
            throw new IllegalArgumentException("15분 이상의 실행 간격을 입력하세요.");
        if (mode == Mode.DAILY && (minutes < 0 || minutes >= 1440))
            throw new IllegalArgumentException("시각을 확인하세요.");
        if ((mode == Mode.CHANGE || mode == Mode.MATCH) && key.isBlank())
            throw new IllegalArgumentException("기준 변수를 선택하세요.");
        if (mode == Mode.MATCH) Workflow.Compare.valueOf(comparison);
    }

    String label() {
        return switch (mode) {
            case SMART -> "스마트 감지 · 모바일 데이터 · " + interval(minutes).label() + " 보조 점검";
            case INTERVAL -> minutes % 60 == 0 ? minutes / 60 + "시간마다" : minutes + "분마다";
            case DAILY -> String.format(Locale.ROOT, "매일 %02d:%02d", minutes / 60, minutes % 60) + " · " + zone.getId();
            case CHANGE -> key + " 값이 바뀔 때";
            case MATCH -> key + " " + OPERATORS[Workflow.Compare.valueOf(comparison).ordinal()] +
                    (reference ? " 변수 " : " ") + right;
        };
    }

    boolean due(Instant now, long lastSeconds) {
        if (lastSeconds > now.getEpochSecond()) return false;
        if (mode == Mode.INTERVAL) {
            // Jobs may run slightly before the nominal interval. Run at most once per time bucket.
            long period = minutes * 60L;
            return lastSeconds == 0 || now.getEpochSecond() / period > lastSeconds / period;
        }
        if (mode != Mode.DAILY) return true;
        var time = now.atZone(zone);
        long scheduled = time.toLocalDate().atTime(minutes/60,minutes%60).atZone(zone).toEpochSecond();
        return now.getEpochSecond() >= scheduled && lastSeconds < scheduled;
    }

    Decision check(Map<String, Workflow.Value> variables, String previous) {
        if (mode == Mode.SMART || mode == Mode.INTERVAL || mode == Mode.DAILY) return new Decision(true, "");
        Workflow.Value value = variables.get(key);
        if (value == null) throw new IllegalArgumentException("이 경로에 기준 변수가 없어요. " + key);
        if (mode == Mode.CHANGE) {
            String sample = value.type().name() + "/" + value.raw();
            return new Decision(previous != null && !Objects.equals(previous, sample), sample);
        }
        var predicate = new Workflow.Step(Workflow.Kind.IF, key, comparison, right, reference);
        boolean matched = Workflow.comparison(value, predicate, variables);
        return new Decision(matched && !"true".equals(previous), Boolean.toString(matched));
    }
}
