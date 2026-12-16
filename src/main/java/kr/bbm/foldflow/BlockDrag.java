package kr.bbm.foldflow;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.function.IntConsumer;

/** The order in storage is unchanged until the finger lifts and validation passes. */
final class BlockDrag implements View.OnTouchListener, Runnable {
    private final LinearLayout list;
    private final View block;
    private final ScrollView scroll;
    private final int from, edge;
    private final IntConsumer commit;
    private final int[] bounds = new int[2];
    private int to, startScroll, pointer;
    private float startY, y;
    private boolean tracking, dragging;

    BlockDrag(LinearLayout list, View block, ScrollView scroll, int index, IntConsumer commit) {
        this.list = list;
        this.block = block;
        this.scroll = scroll;
        from = index;
        this.commit = commit;
        edge = Math.round(54 * block.getResources().getDisplayMetrics().density);
    }

    @Override public boolean onTouch(View handle, MotionEvent e) {
        if (!handle.isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                list.requestDisallowInterceptTouchEvent(true);
                tracking = true; dragging = false;
                pointer = e.getPointerId(0);
                startY = y = e.getRawY();
                startScroll = scroll.getScrollY();
                to = from;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (!tracking || e.getPointerId(0) != pointer) return true;
                y = e.getRawY();
                if (!dragging && Math.abs(y - startY) > ViewConfiguration.get(handle.getContext()).getScaledTouchSlop()) {
                    dragging = true;
                    block.animate().cancel();
                    handle.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    block.setTranslationZ(edge / 6f);
                    block.animate().scaleX(.98f).scaleY(.98f).setDuration(130).start();
                    block.postOnAnimation(this);
                }
                if (dragging) position();
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                if (!tracking) return true;
                tracking = false;
                list.requestDisallowInterceptTouchEvent(false);
                block.removeCallbacks(this);
                if (!dragging && e.getActionMasked() == MotionEvent.ACTION_UP) handle.performClick();
                if (dragging) {
                    for (int i = 0; i < list.getChildCount(); i++)
                        list.getChildAt(i).animate().translationY(0).translationZ(0).scaleX(1).scaleY(1).setDuration(160).start();
                    if (e.getActionMasked() == MotionEvent.ACTION_UP && to != from) commit.accept(to);
                }
                dragging = false;
            }
        }
        return true;
    }

    @Override public void run() {
        if (!tracking || !dragging || !block.isAttachedToWindow()) return;
        scroll.getLocationOnScreen(bounds);
        float top = y - bounds[1], bottom = scroll.getHeight() - top;
        if (Math.min(top, bottom) < edge) {
            int distance = Math.round(Math.min(edge, edge - Math.min(top, bottom)) / 5f);
            scroll.scrollBy(0, top < bottom ? -distance : distance);
            position();
        }
        block.postOnAnimation(this);
    }

    private void position() {
        float delta = y - startY + scroll.getScrollY() - startScroll;
        delta = Math.max(-block.getTop(), Math.min(delta, list.getHeight() - block.getBottom()));
        block.setTranslationY(delta);
        int next = from;
        for (int i = 0; i < list.getChildCount(); i++) {
            View v = list.getChildAt(i);
            float middle = (v.getTop() + v.getBottom()) / 2f;
            if (i < from && block.getTop() + delta < middle) next = Math.min(next, i);
            if (i > from && block.getBottom() + delta > middle) next = Math.max(next, i);
        }
        if (next == to) return;
        to = next;
        int spacing = ((LinearLayout.LayoutParams) list.getChildAt(1).getLayoutParams()).topMargin;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (i == from) continue;
            int sign = i > from && i <= to ? -1 : i < from && i >= to ? 1 : 0;
            list.getChildAt(i).animate().translationY(sign * (block.getHeight() + spacing)).setDuration(160).start();
        }
    }
}
