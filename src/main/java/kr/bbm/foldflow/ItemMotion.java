package kr.bbm.foldflow;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import androidx.core.view.OneShotPreDrawListener;
import java.util.Map;
import java.util.HashMap;

/** Preserve positions across a page rebuild. The outgoing view lives only in a noninteractive overlay. */
final class ItemMotion<K> {
    private final Map<K, int[]> from = new HashMap<>();
    private static final PathInterpolator EASE = new PathInterpolator(.2f, 0f, 0f, 1f);
    private boolean pending;
    private int generation;

    void update(ViewGroup stage, Map<K, View> old, Map<K, View> next, boolean same, K created) {
        int current = ++generation;
        if (!ValueAnimator.areAnimatorsEnabled() || !same && created == null) {
            pending = false;
            from.clear();
            return;
        }
        if (!pending && (old.keySet().equals(next.keySet()) || !same) && created == null) return;
        if (!pending) {
            pending = true;
            old.forEach((key, view) -> {
                if (!view.isLaidOut()) return;
                int[] xy = new int[2];
                view.getLocationInWindow(xy);
                from.put(key, xy);
                if (next.containsKey(key) || !view.getLocalVisibleRect(new Rect())) return;
                view.animate().cancel();
                stage.getOverlay().add(view);
                view.animate().alpha(0).scaleX(.58f).scaleY(.58f).setDuration(175)
                        .withEndAction(() -> stage.getOverlay().remove(view)).start();
            });
        }
        OneShotPreDrawListener.add(stage, () -> {
            if (current != generation) return;
            for (var entry : next.entrySet()) {
                View view = entry.getValue();
                int[] before = from.get(entry.getKey());
                if (!view.getLocalVisibleRect(new Rect())) continue;
                if (before == null) {
                    if (!same && !entry.getKey().equals(created)) continue;
                    view.setScaleX(.74f); view.setScaleY(.74f); view.setAlpha(0f);
                } else {
                    int[] to = new int[2];
                    view.getLocationInWindow(to);
                    view.setTranslationX(before[0] - to[0]);
                    view.setTranslationY(before[1] - to[1]);
                }
                view.animate().scaleX(1).scaleY(1).alpha(1).translationX(0).translationY(0)
                        .setInterpolator(EASE).setDuration(290).start();
            }
            from.clear();
            pending = false;
        });
    }
}
