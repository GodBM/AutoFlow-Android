package kr.bbm.foldflow;

import java.util.List;
import static kr.bbm.foldflow.Workflow.*;

/** A home shortcut is an explicit, one-tap run of an already saved workflow. */
final class HomePolicy {
    static boolean eligible(List<Step> steps) {
        if (steps.isEmpty() || steps.stream().anyMatch(s ->
                s.kind() == Kind.SET_SIM || s.kind() == Kind.MONTHLY_SIM)) return false;
        try { Program.check(steps, null); }
        catch (IllegalArgumentException invalid) { return false; }
        return !Program.targets(steps).isEmpty();
    }

    // Use app branding only for one unambiguous launcher destination. Unused variables don't count.
    static String launcher(List<Step> steps) {
        String pkg = "";
        for (var target : Program.targets(steps)) {
            if (DeviceOption.of(target) != null) continue;
            if (!RestorePolicy.launch(target) || (!pkg.isEmpty() && !pkg.equals(target.third()))) return "";
            pkg = target.third();
        }
        return pkg;
    }
}
