package kr.bbm.foldflow;

import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import java.util.function.Consumer;

/** A left swipe reveals a separate, explicit action. The handle keeps vertical reorder gestures. */
@android.annotation.SuppressLint("ViewConstructor") // Requires the editor row and action; never inflated from XML.
final class SwipeRow extends FrameLayout {
    private final View face, remove;
    private final Consumer<SwipeRow> select;
    private final int width, slop;
    private float x, y, start;
    private boolean open, dragging, blocked;
    private int direction() { return getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1; }

    SwipeRow(View face, View remove, Consumer<SwipeRow> select) {
        super(face.getContext());
        this.face = face;
        this.remove = remove;
        this.select = select;
        width = Math.round(88 * getResources().getDisplayMetrics().density);
        slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        remove.setVisibility(INVISIBLE);
        addView(remove, new LayoutParams(width, -1, Gravity.END));
        addView(face, new LayoutParams(-1, -2));
    }

    void settle(boolean show) {
        open = show;
        if (show) {
            select.accept(this);
            remove.setVisibility(VISIBLE);
        }
        remove.setEnabled(show);
        face.animate().cancel();
        face.animate().translationX(show ? -direction() * width : 0).setDuration(175)
                .withEndAction(() -> { if (!open) remove.setVisibility(INVISIBLE); }).start();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                x = e.getX(); y = e.getY();
                start = direction() * face.getTranslationX();
                dragging = false;
                float local = direction() > 0 ? x : getWidth() - x;
                blocked = open ? local >= getWidth() - width : local < width * .55f;
                if (!open) select.accept(null);
                if (open && !blocked) return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                float dx = direction() * (e.getX() - x), dy = Math.abs(e.getY() - y);
                if (dy > slop && dy > Math.abs(dx)) blocked = true;
                if (!blocked && dx < -slop && -dx > 1.3f * dy) {
                    begin();
                    return true;
                }
            }
        }
        return false;
    }

    private void begin() {
        getParent().requestDisallowInterceptTouchEvent(true);
        face.animate().cancel();
        select.accept(this);
        remove.setVisibility(VISIBLE);
        dragging = true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float dx = direction() * (e.getX() - x);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE -> {
                if (!dragging && Math.abs(dx) > slop) begin();
                if (dragging) face.setTranslationX(direction() * Math.min(0, Math.max(-width, start + dx)));
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> settle(false);
            case MotionEvent.ACTION_UP -> {
                if (!dragging) performClick();
                settle(dragging && start + dx <= -width * .42f);
            }
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
