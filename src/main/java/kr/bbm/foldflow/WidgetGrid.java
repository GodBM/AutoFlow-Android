package kr.bbm.foldflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Sizing and paging use dp and stable library IDs. Resizing keeps the first visible item in view. */
record WidgetGrid(boolean header, int rows, int cols, boolean labels, int first, int end, int next) {
    static List<String> members(List<String> library, Set<String> chosen, Set<String> favorites, boolean follow) {
        var ids = new ArrayList<String>();
        for (var id : library) if ((follow ? favorites : chosen).contains(id)) ids.add(id);
        return List.copyOf(ids);
    }

    static WidgetGrid fit(int w, int h, int count, int anchor) {
        boolean header = h >= 116 && w >= 138;
        int available = h - (header ? 48 : 12);
        int rows = Math.max(1, Math.min(4, available / 76));
        int cols = Math.max(1, Math.min(5, (w - 12) / (available < 60 ? 59 : 84)));
        // A single row reserves space for a paging button only when needed.
        if (!header && count > rows * cols) cols = Math.max(1, Math.min(cols, (w - 56) / 68));
        rows = Math.min(rows, Math.max(1, (count + cols - 1) / cols));
        cols = Math.min(cols, Math.max(1,count));
        int capacity = rows * cols;
        int start = anchor < 0 || anchor >= count ? 0 : anchor / capacity * capacity;
        int end = Math.min(count, start + capacity);
        return new WidgetGrid(header, rows, cols, available / rows >= 60,
                start, end, end < count ? end : 0);
    }
    int page() { return first / (rows * cols) + 1; }
    int pages(int count) { return (count + rows * cols - 1) / (rows * cols); }
    static boolean singleLabel(int w, int h) { return h >= 64 || w >= 132 && h >= 40; }
}
