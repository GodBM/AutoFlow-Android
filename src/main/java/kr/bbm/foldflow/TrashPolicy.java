package kr.bbm.foldflow;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Changing back from manual retention always gives already trashed items a full grace period. */
record TrashPolicy(boolean automatic, long enabledAt) {
    static final long PERIOD = TimeUnit.DAYS.toMillis(30);

    long deadline(long deleted) {
        if (!automatic) return Long.MAX_VALUE;
        long start = Math.max(deleted, enabledAt);
        return start > Long.MAX_VALUE - PERIOD ? Long.MAX_VALUE : start + PERIOD;
    }
    boolean expired(long deleted, long now) { return automatic && now >= deadline(deleted); }

    static <T> void insert(List<T> list, T item, int index) {
        list.add(Math.max(0,Math.min(index,list.size())),item);
    }
}
