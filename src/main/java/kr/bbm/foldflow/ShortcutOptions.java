package kr.bbm.foldflow;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Discover editor controls from the program, without reading any device settings. */
final class ShortcutOptions {
    enum Panel {
        RULES(1, "연결된 자동화"), TILE(4, "빠른 설정창 항목");
        final int bit;
        final String title;
        Panel(int bit, String title) { this.bit = bit; this.title = title; }
    }

    enum Access { NOTIFICATIONS, APP_USAGE, SYSTEM_WRITE, STATISTICS, SHIZUKU, NEXT, CALL_LOG, SENT_SMS }

    static boolean tileEligible(List<Workflow.Step> steps) {
        if (steps.isEmpty()) return false;
        try { Program.check(steps, null); } catch (IllegalArgumentException invalid) { return false; }
        return writesSim(steps) || !Program.targets(steps).isEmpty() || steps.stream().anyMatch(s -> s.kind() == Workflow.Kind.OUTPUT);
    }

    static boolean writesSim(List<Workflow.Step> steps) {
        return steps.stream().anyMatch(s -> s.kind() == Workflow.Kind.SET_SIM || s.kind() == Workflow.Kind.MONTHLY_SIM);
    }

    static List<Panel> panels(List<Workflow.Step> steps, boolean linked, boolean tile) {
        var result = EnumSet.noneOf(Panel.class);
        if (linked) result.add(Panel.RULES);
        if (tile) result.add(Panel.TILE);
        return List.copyOf(result);
    }

    static Set<Access> access(List<Workflow.Step> steps, boolean watch, boolean localSim) {
        var result = EnumSet.noneOf(Access.class);
        var targets = Program.targets(steps);
        int mask = DeviceOption.mask(targets);
        for (var s : steps) {
            switch (s.kind()) {
                case SET_SIM, MONTHLY_SIM -> result.add(Access.SHIZUKU);
                case READ -> {
                    switch (Workflow.Source.valueOf(s.second())) {
                        case WIRELESS_ADB -> mask |= DeviceOption.WIRELESS.bit();
                        case DEVICE_FLAG -> {
                            var opt = DeviceOption.lookup(s.third());
                            if (opt != null) mask |= opt.bit();
                        }
                        case CALL_MINUTES, SMS_COUNT -> {
                            result.add(s.second().equals("CALL_MINUTES") ? Access.CALL_LOG : Access.SENT_SMS);
                            result.add(localSim ? Access.STATISTICS : Access.SHIZUKU);
                        }
                        case USAGE_GB, SHARE_BYTES, MAIN_BYTES, DATA_SIM, VOICE_SIM, SMS_SIM ->
                                result.add(localSim ? Access.STATISTICS : Access.SHIZUKU);
                        default -> {}
                    }
                }
                default -> {}
            }
        }
        if ((mask & DeviceOption.DEBUG) != 0) result.add(Access.SYSTEM_WRITE);
        if ((mask & ~DeviceOption.DEBUG) != 0) result.add(Access.SHIZUKU);
        if (watch) result.add(Access.APP_USAGE);
        if (watch || RestorePolicy.configured(steps)) result.add(Access.NOTIFICATIONS);
        if (targets.stream().anyMatch(s -> s.restore().automatic)) result.add(Access.STATISTICS);
        if (targets.stream().anyMatch(s -> s.restore().pauseNext)) result.add(Access.NEXT);
        return result;
    }
}
