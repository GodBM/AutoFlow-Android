package kr.bbm.foldflow;

import java.util.EnumSet;
import java.util.List;
import static kr.bbm.foldflow.Workflow.*;

enum SimRole {
    DATA("데이터", "GB", Source.USAGE_GB),
    VOICE("전화", "분", Source.CALL_MINUTES),
    SMS("문자", "건", Source.SMS_COUNT);

    final String label, unit;
    final Source source;
    SimRole(String label, String unit, Source source) {
        this.label = label; this.unit = unit; this.source = source;
    }

    // Empty is the original, data-only wire format.
    String code() { return this == DATA ? "" : name(); }
    static SimRole of(Step s) {
        if (s.kind() == Kind.MONTHLY_SIM || s.second().isEmpty()) return DATA;
        return valueOf(s.second());
    }
    static boolean usage(String key) {
        for (var role : values()) if (role.source.name().equals(key)) return true;
        return false;
    }
    static EnumSet<SimRole> written(List<Step> steps) {
        var set = EnumSet.noneOf(SimRole.class);
        for (var s : steps) if (s.kind()==Kind.SET_SIM || s.kind()==Kind.MONTHLY_SIM) set.add(of(s));
        return set;
    }
    int bit() { return 1 << ordinal(); }
    static int mask(List<Step> steps) {
        int mask=0;
        for (var r : written(steps)) mask |= r.bit();
        return mask;
    }
    static String labels(Iterable<SimRole> roles) {
        var result = new java.util.StringJoiner(" · ");
        for (var role : roles) result.add(role.label);
        return result.toString();
    }
}
