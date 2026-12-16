package kr.bbm.foldflow;

import java.util.List;
import static kr.bbm.foldflow.Workflow.*;

/** Policy belongs to a launch variable. Target and values come from the selected path. */
enum RestorePolicy {
    NONE("복원 안 함", false, false),
    EXIT("앱을 완전히 종료할 때", true, false),
    MANUAL("직접 복원할 때", false, false),
    EXIT_NEXT("앱을 완전히 종료할 때", true, true),
    MANUAL_NEXT("직접 복원할 때", false, true);

    final String label;
    final boolean automatic, pauseNext;
    RestorePolicy(String label, boolean automatic, boolean pauseNext) {
        this.label = label;
        this.automatic = automatic;
        this.pauseNext = pauseNext;
    }

    static boolean launch(Step s) {
        return s != null && (s.kind() == Kind.ACTION || s.kind() == Kind.OPEN)
                && "launch".equals(s.second()) && !s.third().isBlank();
    }
    // Resolve an actual launch, never an unused declaration or another branch's launch.
    static Step at(List<Step> steps, int i) {
        if (i < 0 || i >= steps.size()) return null;
        Step run = steps.get(i);
        if (run.kind() == Kind.OPEN && launch(run)) return run;
        if (run.kind() == Kind.RUN) for (int n=i-1; n>=0; n--) {
            var def = steps.get(n);
            if (def.kind() == Kind.ACTION && def.first().equals(run.first()))
                return launch(def) ? def : null;
        }
        return null;
    }

    static Step attached(List<Step> steps, int index, Step target) {
        if (target != null && index+1 < steps.size() && steps.get(index+1).kind() == Kind.RESTORE)
            return target.restoring(steps.get(index+1).restore());
        return target;
    }

    static Step block(Step target, RestorePolicy mode) {
        return new Step(Kind.RESTORE,target.first(),"",target.third(),false,mode);
    }

    static boolean canAttach(List<Step> steps, int i, RestorePolicy mode) {
        Step launch = at(steps,i);
        if (launch == null || launch.restore() != NONE) return false;
        var copy = new java.util.ArrayList<>(steps);
        if (i+1 < copy.size() && copy.get(i+1).kind() == Kind.RESTORE) copy.remove(i+1);
        copy.add(i+1,block(launch,mode));
        try { Program.check(copy,null); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    static boolean configured(List<Step> steps) {
        return steps.stream().anyMatch(s -> s.restore() != NONE);
    }
    void validate(Step destination, int mask) {
        if (this == NONE) return;
        if (!launch(destination)) throw new IllegalArgumentException("앱 열기에만 복원 시점을 지정할 수 있어요.");
        if (mask <= 0) throw new IllegalArgumentException("앱 열기 전에 변경할 설정을 실행하세요.");
        if ((mask & DeviceOption.DEBUG) != 0 && (mask & ~DeviceOption.DEBUG) != 0)
            throw new IllegalArgumentException("디버깅과 다른 설정은 별도 단축어로 복원하세요.");
        if (pauseNext && mask != DeviceOption.DEBUG)
            throw new IllegalArgumentException("Shizuku-Next를 일시 중지하려면 무선·USB 디버깅을 모두 끄도록 지정하세요.");
    }

    int desired(List<Step> settings, int before) {
        for (var step : settings) {
            var option = DeviceOption.of(step);
            if (option != null && (option.bit() & DeviceOption.DEBUG) != 0 && !"off".equals(step.third()))
                throw new IllegalArgumentException("디버깅을 유지하려면 동작을 ‘끄기’로 지정하세요.");
        }
        return DeviceOption.desired(settings, before);
    }

    // Never infer a close from elapsed time, task focus, a child process or a crash.
    record Exit(String process, int uid, long time, boolean userRequested) {}
    static boolean closed(Exit event, String process, int uid, long started, long now) {
        return event.userRequested() && process.equals(event.process()) && event.uid() == uid
                && event.time() > started && event.time() <= now;
    }

    record Snapshot(int mask, int original, int applied) {
        Snapshot {
            if (mask <= 0 || (mask & ~DeviceOption.ALL) != 0 || ((original | applied) & ~mask) != 0)
                throw new IllegalArgumentException("저장한 설정 범위를 확인하세요.");
        }
        // Only settings changed by this execution may be restored.
        int changed() { return (original ^ applied) & mask; }
        int pending(int current) { return (current ^ original) & changed(); }
        boolean held(int current) { return (current & mask) == applied; }
    }
}
