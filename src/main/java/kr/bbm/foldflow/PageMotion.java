package kr.bbm.foldflow;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import androidx.activity.BackEventCompat;

/** Retain the previous page only while it is needed for an edge gesture. */
final class PageMotion {
    enum Mode { NONE, NEXT, BACK, TAB_LEFT, TAB_RIGHT, DETAIL }
    private static final PathInterpolator EASE = new PathInterpolator(.2f, 0f, 0f, 1f);
    private View moving, preview;
    private BackMotion drag;

    static View current(FrameLayout host) {
        return host == null || host.getChildCount() == 0 ? null : host.getChildAt(host.getChildCount()-1);
    }

    static void settle(View page) {
        page.animate().cancel();
        page.setAlpha(1f);
        page.setTranslationX(0);
        page.setTranslationZ(0);
    }

    boolean active() { return moving != null; }

    void start(View page, View previous, BackEventCompat event) {
        cancel(false);
        if (page == null || page.getWidth() == 0 || !ValueAnimator.areAnimatorsEnabled()) return;
        var host = (FrameLayout) page.getParent();
        if (host == null) return;
        settle(page);
        if (previous != null) {
            // Finish interrupted in-flight navigation before inserting a non-interactive preview.
            while (host.getChildCount() > 1) {
                var stale = host.getChildAt(0);
                stale.animate().cancel();
                host.removeView(stale);
            }
            if (previous.getParent() != null || previous == page) return;
            settle(previous);
            previous.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            host.addView(previous, 0);
            preview = previous;
        }
        moving = page;
        drag = new BackMotion(event.getTouchX(), event.getSwipeEdge() == BackEventCompat.EDGE_RIGHT);
        progress(event);
    }

    void progress(BackEventCompat event) {
        if (moving != null)
            moving.setTranslationX(drag.position(moving.getWidth(), event.getTouchX(), event.getProgress()));
    }

    // Hand the current position to show() or pop(). Only a committed back changes navigation state.
    void commit() {
        if (preview != null && preview.getParent() instanceof FrameLayout parent) parent.removeView(preview);
        moving = preview = null;
        drag = null;
    }

    void cancel(boolean animate) {
        if (moving == null) return;
        View page = moving, behind = preview;
        moving = preview = null;
        drag = null;
        Runnable remove = () -> {
            if (behind != null && behind.getParent() instanceof FrameLayout parent) parent.removeView(behind);
        };
        int duration = BackMotion.duration(page.getWidth(), page.getTranslationX());
        if (!animate || duration == 0 || !ValueAnimator.areAnimatorsEnabled()) {
            settle(page);
            remove.run();
        } else page.animate().translationX(0).setDuration(Math.min(210, duration))
                .setInterpolator(EASE).withEndAction(remove).start();
    }

    static void enter(FrameLayout host, View page) {
        host.addView(page);
        if (host.getWidth() == 0 || !ValueAnimator.areAnimatorsEnabled()) return;
        page.setTranslationX(host.getWidth());
        page.animate().translationX(0).setDuration(300).setInterpolator(EASE).start();
    }

    static void pop(FrameLayout host, View page) {
        page.animate().cancel();
        page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        float end = host.getWidth();
        int ms = BackMotion.duration(host.getWidth(), end - page.getTranslationX());
        if (ms == 0 || !ValueAnimator.areAnimatorsEnabled()) host.removeView(page);
        else page.animate().translationX(end).setDuration(ms).setInterpolator(EASE)
                .withEndAction(() -> host.removeView(page)).start();
    }

    static void show(FrameLayout host, View page, Mode mode) {
        while (host.getChildCount() > 1) {
            host.getChildAt(0).animate().cancel();
            host.removeViewAt(0);
        }
        View old = current(host);
        int width = host.getWidth();
        if (old != null) old.animate().cancel();
        if (old == null || width == 0 || mode == Mode.NONE || !ValueAnimator.areAnimatorsEnabled()) {
            host.removeAllViews();
            host.addView(page);
            return;
        }
        old.setTranslationZ(0);
        old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        host.addView(page);
        if (mode == Mode.BACK) {
            old.setTranslationZ(1f);
            pop(host, old);
            return;
        }
        if (mode == Mode.DETAIL) {
            page.setAlpha(0f);
            old.animate().alpha(0f).setDuration(110).setInterpolator(EASE)
                    .withEndAction(() -> host.removeView(old)).start();
            page.animate().alpha(1f).setDuration(170).setInterpolator(EASE).start();
            return;
        }
        boolean tab = mode == Mode.TAB_LEFT || mode == Mode.TAB_RIGHT;
        float distance = tab ? width * (mode == Mode.TAB_LEFT ? -.09f : .09f) : width;
        page.setTranslationX(distance);
        page.setAlpha(tab ? .15f : 1f);
        int ms = tab ? 240 : 300;
        old.animate().translationX(-.2f * distance).alpha(tab ? 0f : .88f)
                .setInterpolator(EASE).setDuration(ms).withEndAction(() -> host.removeView(old)).start();
        page.animate().translationX(0).alpha(1f).setInterpolator(EASE).setDuration(ms).start();
    }
}
