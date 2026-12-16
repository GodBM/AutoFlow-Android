package kr.bbm.foldflow;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

final class SimPolicy {
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    // Scheduled and explicit runs share one serial queue. Only the same workflow
    // can share its state, and a second enabled schedule is never a manual override.
    static void checkWriter(int ownSchedules, boolean manual, boolean conflict) {
        if (ownSchedules > (manual ? 1 : 0))
            throw new IllegalStateException("한 단축어에서는 회선을 변경하는 자동화를 하나만 켤 수 있어요.");
        if (conflict) throw new IllegalStateException("다른 회선 자동화가 실행 중이거나 전환 확인을 기다리고 있어요.");
    }
    static void checkInterval(long last, long now) {
        if (last > 0 && now - last < 15000)
            throw new IllegalStateException("회선을 방금 변경했어요. 15초 후 다시 시도하세요.");
    }

    enum Phase {
        MAIN, SHARE, LIMITED;
        int slot() { return this == SHARE ? 1 : 2; }
    }

    // Public subscription information is never evidence of idle calls or the active modem.
    record Lines(int data, int voice, int sms, Map<Integer, Integer> sims) {
        int subId(int slot) {
            Integer id = sims.get(slot);
            if (id == null || id <= 0) throw new IllegalStateException("해당 슬롯의 SIM을 확인할 수 없습니다.");
            return id;
        }
        void verifyPair(int main, int share) {
            if (sims.size() != 2 || main == share || subId(2) != main || subId(1) != share)
                throw new IllegalStateException("SIM 구성이 달라졌습니다. 회선 연결을 확인하세요.");
        }
    }

    record Snapshot(int data, int active, int voice, int sms, boolean idle, Map<Integer, Integer> sims) {
        Lines lines() { return new Lines(data, voice, sms, sims); }
        int subId(int slot) { return lines().subId(slot); }
        void verifyPair(int main, int share) { lines().verifyPair(main, share); }
    }

    record Usage(long main, long share) {}
    record Limits(long main, long share) {}
    record State(Phase phase, long cycle, int main, int share, Usage usage) {}
    record Plan(State next, boolean needsSwitch) {}

    static long cycle(Instant now) {
        return now.atZone(ZONE).toLocalDate().withDayOfMonth(1).atStartOfDay(ZONE).toEpochSecond();
    }

    static State start(Snapshot snapshot, long cycle, Usage usage, Limits limits) {
        int main = snapshot.subId(2);
        int share = snapshot.subId(1);
        snapshot.verifyPair(main, share);
        if (!snapshot.idle() || snapshot.active() != snapshot.data())
            throw new IllegalStateException("통화 또는 회선 전환이 끝난 뒤 다시 확인하세요.");
        Phase phase;
        if (snapshot.data() == share) phase = Phase.SHARE;
        else if (snapshot.data() == main) {
            phase = usage.main() >= limits.main() && usage.share() >= limits.share() ? Phase.LIMITED : Phase.MAIN;
        } else throw new IllegalStateException("현재 데이터 회선을 확인할 수 없습니다.");
        return new State(phase, cycle, main, share, usage);
    }

    static Plan plan(State state, Snapshot snapshot, long cycle, Usage usage, Limits limits) {
        Integer target = null;
        if (state.phase() == Phase.MAIN && usage.main() >= limits.main()) target = 1;
        if (state.phase() == Phase.SHARE && usage.share() >= limits.share()) target = 2;
        return planTarget(state, snapshot, cycle, usage, target);
    }

    // The editable program selects the slot. The scheduler owns only safety and the monthly latch.
    static Plan planTarget(State state, Snapshot snapshot, long cycle, Usage usage, Integer requested) {
        if (requested != null && requested != 1 && requested != 2)
            throw new IllegalArgumentException("SIM 번호를 확인하세요.");
        snapshot.verifyPair(state.main(), state.share());
        int expected = state.phase() == Phase.SHARE ? state.share() : state.main();
        if (snapshot.data() != expected)
            throw new IllegalStateException("기본 데이터 SIM이 앱 밖에서 변경됐습니다. 일시 정지 후 확인하세요.");
        if (!snapshot.idle() || snapshot.active() != snapshot.data())
            throw new IllegalStateException("통화 또는 회선 전환이 끝날 때까지 보류합니다.");
        if (cycle < state.cycle()) throw new IllegalStateException("기기 날짜가 이전 주기로 돌아갔습니다.");
        Phase phase = state.phase();
        if (cycle > state.cycle()) phase = Phase.MAIN;
        else {
            if (usage.main() < state.usage().main() || usage.share() < state.usage().share())
                throw new IllegalStateException("Android 사용량이 줄었습니다. 다음 확인까지 전환을 보류합니다.");
            if (phase == Phase.MAIN && Integer.valueOf(1).equals(requested)) phase = Phase.SHARE;
            else if (phase == Phase.SHARE && Integer.valueOf(2).equals(requested)) phase = Phase.LIMITED;
        }
        int target = phase == Phase.SHARE ? state.share() : state.main();
        return new Plan(new State(phase, cycle, state.main(), state.share(), usage), target != expected);
    }

    static boolean confirmed(Snapshot actual, int target, int voice, int sms) {
        return actual.data() == target && actual.active() == target && actual.voice() == voice && actual.sms() == sms;
    }
}
