package kr.bbm.foldflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;

/** A rule owns a trigger and its own cursor. Steps and saved variables belong to the shortcut. */
record AutomationRule(String id, String shortcutId, Trigger trigger, List<String> packages) {
    AutomationRule(String id, String shortcutId, Trigger trigger, String pkg) {
        this(id, shortcutId, trigger, pkg.isEmpty() ? List.of() : List.of(pkg));
    }
    String pkg() { return packages.isEmpty() ? "" : packages.get(0); }
    boolean smart() { return trigger != null && trigger.mode() == Trigger.Mode.SMART; }
    boolean overlaps(AutomationRule other) {
        return app() && other.app() && !java.util.Collections.disjoint(packages, other.packages);
    }
    AutomationRule {
        packages = List.copyOf(packages);
        if (packages.stream().anyMatch(String::isBlank) || new HashSet<>(packages).size() != packages.size())
            throw new IllegalArgumentException("중복되거나 이름이 없는 앱을 확인하세요.");
        if (id.isBlank() || shortcutId.isBlank() || (trigger == null) == packages.isEmpty())
            throw new IllegalArgumentException("단축어와 실행 조건 하나를 선택하세요.");
    }
    boolean app() { return trigger == null; }

    void validate(List<Workflow.Step> steps) {
        if (steps.isEmpty()) throw new IllegalArgumentException("단축어에 동작을 먼저 추가하세요.");
        Program.check(steps, trigger);
        if (!app()) return;
        if (RestorePolicy.configured(steps)) {
            if (!packages.contains(AppOpenPolicy.target(steps)))
                throw new IllegalArgumentException("단축어에 지정한 기본 실행 앱을 포함하세요.");
        } else {
            for (var step : steps)
                if (step.kind() == Workflow.Kind.SET_SIM || step.kind() == Workflow.Kind.MONTHLY_SIM)
                    throw new IllegalArgumentException("앱을 열 때는 기본 회선을 변경할 수 없어요. 시간이나 변수 조건을 선택하세요.");
            for (var step : Program.targets(steps))
                if (DeviceOption.of(step) != null && step.third().isEmpty())
                    throw new IllegalArgumentException("앱을 다시 열어도 상태가 뒤집히지 않도록 설정을 ‘켜기’나 ‘끄기’로 지정하세요.");
        }
    }

    static Set<String> runnable(List<AutomationRule> all, Set<String> enabled, ShortcutAccess access, boolean app) {
        var result = new HashSet<String>();
        for (var r : all)
            if (r.app() == app && enabled.contains(r.id) && access.allows(r.shortcutId)) result.add(r.id);
        return result;
    }

    // Imported IDs are deliberately stable: old samples and app approvals are keyed by shortcut ID.
    static AutomationRule legacy(String id, Trigger trigger, String pkg) {
        if (trigger == null && pkg.isEmpty()) return null;
        return new AutomationRule(id, id, trigger, pkg);
    }

    static List<AutomationRule> replace(List<AutomationRule> all, AutomationRule before, AutomationRule after, int position) {
        var list = new ArrayList<>(all);
        if (before != null) {
            position = list.indexOf(before);
            if (position < 0) throw new IllegalArgumentException("자동화가 바뀌었어요. 다시 열어 주세요.");
            list.remove(position);
        }
        if (after != null) {
            for (var r : list) {
                if (after.id.equals(r.id)) throw new IllegalArgumentException("이미 있는 자동화예요.");
                if (after.shortcutId.equals(r.shortcutId) && (after.overlaps(r) ||
                        !after.app() && after.trigger.equals(r.trigger)))
                    throw new IllegalArgumentException("같은 단축어에 동일한 실행 조건이 있어요.");
            }
            list.add(Math.min(position, list.size()), after);
        }
        return List.copyOf(list);
    }
}
