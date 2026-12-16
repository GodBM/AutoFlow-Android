package kr.bbm.foldflow;

import java.util.List;
import static kr.bbm.foldflow.Workflow.*;

/** A foreground event substitutes for the saved launch step. It cannot run a second app or a SIM write. */
final class AppOpenPolicy {
    static String target(List<Step> steps) {
        if (!HomePolicy.eligible(steps)) return "";
        String pkg = HomePolicy.launcher(steps);
        if (pkg.isEmpty()) return "";
        for (Step action : Program.targets(steps)) {
            if (DeviceOption.of(action) != null) {
                if (!"off".equals(action.third()) && !"on".equals(action.third())) return "";
            } else if (!action.restore().automatic) return "";
        }
        return pkg;
    }

    static boolean matches(String pkg, Result result) {
        Step app = result.destination();
        return RestorePolicy.launch(app) && app.restore().automatic && app.third().equals(pkg)
                && !result.settings().isEmpty() && result.monthly() == null && result.targets().isEmpty();
    }

    // Keep the saved launch unchanged for manual runs. A watched app is never launched a second time.
    static Result observed(AutomationRule rule, String primary, String pkg, Result result) {
        if (!rule.packages().contains(primary) || !rule.packages().contains(pkg) || !matches(primary, result))
            return null;
        Step app = result.destination();
        Step actual = new Step(app.kind(), app.first(), app.second(), pkg, app.reference(), app.restore(), app.period());
        return new Result(result.messages(), result.saved(), null, null, actual, result.settings(),
                result.variables(), result.stamps(), result.targets());
    }

    static boolean fresh(long seen, long armed, long consumed, long now) {
        return seen > armed && seen > consumed && seen <= now && now - seen <= 2500L;
    }
}
