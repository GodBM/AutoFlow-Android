package kr.bbm.foldflow;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;
import java.util.function.Consumer;

/** Follow user input, not a Samsung edge spring or an animated scroll reaching the last item. */
final class MenuScrollView extends ScrollView {
    private MenuMotion motion;
    private Consumer<Boolean> changed;
    private float lastFinger;
    private boolean compact;

    MenuScrollView(Context context) {
        super(context);
        motion = new MenuMotion(getResources().getDisplayMetrics().density, false);
    }
    void observe(Consumer<Boolean> listener) { changed = listener; }
    void initial(boolean collapsed) {
        compact = collapsed;
        motion = new MenuMotion(getResources().getDisplayMetrics().density, collapsed);
    }
    private void accept(int oldY, int finger) {
        if (changed == null || getChildCount() == 0) return;
        int max = getChildAt(0).getHeight() - getHeight() + getPaddingTop() + getPaddingBottom();
        boolean small = motion.gesture(getScrollY(), oldY, max, finger);
        if (small != compact) { compact = small; changed.accept(small); }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int before = getScrollY(), action = event.getActionMasked();
        float y = event.getY();
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1)
            accept(before, Math.round(y - lastFinger));
        lastFinger = y;
        return handled;
    }
    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        int before = getScrollY();
        boolean handled = super.onGenericMotionEvent(e);
        accept(before, before - getScrollY());
        return handled;
    }
    @Override protected void onScrollChanged(int x, int y, int oldX, int oldY) {
        super.onScrollChanged(x, y, oldX, oldY);
        if (y <= 0 && oldY > 0 && changed != null) {
            compact = motion.update(0, oldY);
            changed.accept(false);
        }
    }
}
