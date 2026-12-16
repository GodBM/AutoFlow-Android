package kr.bbm.foldflow;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.color.MaterialColors;
import java.util.ArrayList;

/** Full-window settings pages above the live list/editor. Popping never submits a form. */
final class SettingsPages extends FrameLayout {
    private final ArrayList<LinearLayout> pages = new ArrayList<>();
    private Runnable changed = () -> {};
    private final int background, ink;

    SettingsPages(Context context) {
        super(context);
        background = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface);
        ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    void onChanged(Runnable listener) { changed = listener; }
    int depth() { return pages.size(); }
    LinearLayout top() { return pages.isEmpty() ? null : pages.get(depth() - 1); }

    private void hideKeyboard() {
        if (findFocus() == null) return;
        findFocus().clearFocus();
        var insets = getWindowInsetsController();
        if (insets != null) insets.hide(WindowInsets.Type.ime());
    }

    void push(String title, LinearLayout form, View action) {
        push(title, form, action, true);
    }

    void push(String title, LinearLayout form, View action, boolean scrollable) {
        hideKeyboard();
        if (top() != null) {
            PageMotion.settle(top());
            top().setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            top().setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        }
        var page = new LinearLayout(getContext());
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(background);
        page.setClickable(true);
        page.setAccessibilityPaneTitle(title);
        var bar = new MaterialToolbar(getContext());
        bar.setTitle(title);
        bar.setTitleTextColor(ink);
        bar.setNavigationIcon(R.drawable.ic_arrow_back);
        bar.setNavigationIconTint(ink);
        bar.setNavigationContentDescription("뒤로");
        bar.setNavigationOnClickListener(v -> { if (page == top()) pop(); });
        bar.setBackgroundColor(background);
        if (action != null) {
            var lp = new androidx.appcompat.widget.Toolbar.LayoutParams(-2,-2,Gravity.END | Gravity.CENTER_VERTICAL);
            lp.setMarginEnd(dp(12));
            bar.addView(action, lp);
        }
        page.addView(bar, new LinearLayout.LayoutParams(-1,dp(64)));
        var scroll = new ScrollView(getContext());
        var content = new FrameLayout(getContext()) {
            @Override protected void onMeasure(int w, int h) {
                int width = Math.min(dp(660), MeasureSpec.getSize(w));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), h);
            }
        };
        int inset = getResources().getDimensionPixelSize(R.dimen.page_inset);
        form.setPadding(inset, dp(12), inset, dp(32));
        content.addView(form, new FrameLayout.LayoutParams(-1, scrollable ? -2 : -1));
        FrameLayout viewport = scrollable ? scroll : new FrameLayout(getContext());
        viewport.addView(content, new FrameLayout.LayoutParams(-1, scrollable ? -2 : -1, Gravity.CENTER_HORIZONTAL));
        page.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));
        pages.add(page);
        PageMotion.enter(this, page);
        changed.run();
    }

    void pop() { popTo(depth() - 1); }
    void popTo(int depth) {
        if (depth < 0 || depth >= depth()) return;
        hideKeyboard();
        var old = pages.remove(depth() - 1);
        old.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        while (depth() > depth) {
            var discarded = pages.remove(depth() - 1);
            discarded.animate().cancel();
            removeView(discarded);
        }
        if (top() != null) {
            top().setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            top().setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        }
        PageMotion.pop(this, old);
        changed.run();
    }
}
