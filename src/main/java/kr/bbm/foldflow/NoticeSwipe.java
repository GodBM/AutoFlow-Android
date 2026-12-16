package kr.bbm.foldflow;

import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import com.google.android.material.snackbar.Snackbar;

/** Keep the Material snackbar's accessibility timeout and action. Capture only drags. */
final class NoticeSwipe implements View.OnTouchListener {
    private final Snackbar bar;
    private final View surface;
    private final int slop;
    private NoticeMotion.Axis axis = NoticeMotion.Axis.NONE;
    private float x, y;
    private boolean closed;

    NoticeSwipe(Snackbar bar) {
        this.bar = bar;
        surface = bar.getView();
        slop = ViewConfiguration.get(surface.getContext()).getScaledTouchSlop();
        surface.setOnTouchListener(this);
        View action = surface.findViewById(com.google.android.material.R.id.snackbar_action);
        if (action != null) action.setOnTouchListener(this);
    }

    @Override public boolean onTouch(View target, MotionEvent event) {
        if (closed) return true;
        float dx = event.getRawX()-x, dy = event.getRawY()-y;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                x = event.getRawX();
                y = event.getRawY();
                axis = NoticeMotion.Axis.NONE;
                surface.animate().cancel();
            }
            case MotionEvent.ACTION_MOVE -> {
                if (axis == NoticeMotion.Axis.NONE) {
                    axis = NoticeMotion.axis(dx,dy,slop);
                    if (axis != NoticeMotion.Axis.NONE && target != surface) {
                        var cancel = MotionEvent.obtain(event);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        target.onTouchEvent(cancel);
                        cancel.recycle();
                    }
                }
                if (axis == NoticeMotion.Axis.SIDE) surface.setTranslationX(dx);
                if (axis == NoticeMotion.Axis.DOWN) surface.setTranslationY(Math.max(0,dy));
            }
            case MotionEvent.ACTION_POINTER_DOWN -> axis = NoticeMotion.Axis.IGNORE;
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                if (axis == NoticeMotion.Axis.NONE) {
                    if (target != surface) return false;
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) surface.performClick();
                    return true;
                }
                closed = event.getActionMasked() == MotionEvent.ACTION_UP &&
                        NoticeMotion.dismiss(axis,dx,dy,surface.getWidth(),surface.getHeight(),slop);
                if (closed) {
                    // Don't play a second downward exit after the user slid the bar sideways.
                    surface.setVisibility(View.INVISIBLE);
                    bar.dismiss();
                } else if (ValueAnimator.areAnimatorsEnabled()) {
                    surface.animate().translationX(0).translationY(0).setDuration(145).start();
                } else {
                    surface.setTranslationX(0);
                    surface.setTranslationY(0);
                }
                return true;
            }
        }
        return target == surface || axis != NoticeMotion.Axis.NONE;
    }
}
