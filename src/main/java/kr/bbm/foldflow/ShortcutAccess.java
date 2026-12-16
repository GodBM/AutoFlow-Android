package kr.bbm.foldflow;

import java.util.HashSet;
import java.util.Set;

/** A shortcut can be paused without rewriting its schedule, approvals or watch configuration. */
record ShortcutAccess(Set<String> paused) {
    static final String KEY = "paused_shortcut_ids";
    static final String HINT = "꺼진 단축어예요. 단축어 탭에서 먼저 켜세요.";

    ShortcutAccess { paused = Set.copyOf(paused); }

    boolean allows(String id) { return !paused.contains(id); }

    void requireEnabled(String id) {
        if (!allows(id)) throw new IllegalStateException(HINT);
    }

    ShortcutAccess withEnabled(String id, boolean enabled) {
        var next = new HashSet<>(paused);
        if (enabled) next.remove(id); else next.add(id);
        return new ShortcutAccess(next);
    }

    Set<String> runnable(Set<String> configured) {
        if (paused.isEmpty() || configured.isEmpty()) return configured;
        var ids = new HashSet<>(configured);
        ids.removeAll(paused);
        return Set.copyOf(ids);
    }
}
