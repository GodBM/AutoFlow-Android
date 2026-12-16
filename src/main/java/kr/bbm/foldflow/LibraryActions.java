package kr.bbm.foldflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class LibraryActions {
    static final int FAVORITES = 4;
    static final int KITS = 5;
    static final int[] ORDER = { FAVORITES, 1, 2, KITS, 3 };

    static int position(int tab) {
        for (int i = 0; i < ORDER.length; i++) if (tab == ORDER[i]) return i;
        throw new IllegalArgumentException("알 수 없는 메뉴");
    }

    static String automationLabel(boolean linked, boolean on, boolean available) {
        if (!linked) return "";
        if (!on) return "자동화 꺼짐";
        return available ? "자동화 켜짐" : "자동화 일시 중지";
    }

    static boolean notify(boolean global, boolean local) { return global && local; }

    static String copyTitle(String title, Set<String> names) {
        for (int n = 1; ; n++) {
            String suffix = n == 1 ? " 복사본" : " 복사본 " + n;
            int length = Math.min(title.length(), 50 - suffix.length());
            if (length > 0 && Character.isHighSurrogate(title.charAt(length - 1))) length--;
            String name = title.substring(0,length).trim() + suffix;
            if (!names.contains(name)) return name;
        }
    }

    // Reorder only the visible subsequence. Hidden groups keep their absolute positions.
    static <T> List<T> move(List<T> all, List<T> visible, Set<T> selected, int to) {
        var moved = new ArrayList<T>();
        var rest = new ArrayList<T>();
        for (var item : visible) (selected.contains(item) ? moved : rest).add(item);
        rest.addAll(Math.min(Math.max(0,to),rest.size()), moved);
        var order = new ArrayList<>(all);
        int at = 0;
        for (int i = 0; i < all.size(); i++) if (visible.contains(all.get(i))) order.set(i,rest.get(at++));
        return order;
    }
}
