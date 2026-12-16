package kr.bbm.foldflow;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.util.function.IntConsumer;

/** Persistent phone controls. A page transition never recreates the selected indicator. */
final class FloatingMenu extends FrameLayout {
    static final String COLLAPSE = "adaptive_controls", SOLID = "solid_controls";
    static final int[] IDS = LibraryActions.ORDER;
    static final String[] NAMES = {"즐겨찾기","단축어","자동화","추천","설정"};
    static final int[] OUTLINE = {R.drawable.ic_star, R.drawable.ic_widgets, R.drawable.ic_bolt, R.drawable.ic_explore, R.drawable.ic_settings};
    static final int[] FILLED = {R.drawable.ic_star_active, R.drawable.ic_widgets_active, R.drawable.ic_bolt_active, R.drawable.ic_explore_active, R.drawable.ic_settings_active};
    private static final PathInterpolator EASE = new PathInterpolator(.22f,.76f,.24f,1f);
    private final Tabs tabs;
    private final ImageView create;
    private int active = -1;
    private boolean compact, adaptive, allowCreate, vertical;
    private float shrink, action;
    private ValueAnimator resizing, moving;
    private ScrollView watched;

    FloatingMenu(GlassStage stage, IntConsumer change, Runnable add) {
        super(stage.getContext());
        setClipChildren(false);
        setClipToPadding(false);
        tabs = new Tabs(stage,change);
        addView(tabs);
        create = new ImageView(getContext());
        create.setImageResource(R.drawable.ic_add);
        create.setImageTintList(ColorStateList.valueOf(tabs.color(com.google.android.material.R.attr.colorOnPrimary)));
        create.setPadding(dp(14),dp(14),dp(14),dp(14));
        var shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(tabs.primary);
        create.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40ffffff),shape,null));
        create.setElevation(dp(5));
        create.setFocusable(true);
        create.setOnClickListener(v -> add.run());
        addView(create);
    }
    private int dp(int value) { return tabs.dp(value); }
    int railWidth() { return dp(MenuMotion.THICKNESS_DP); }

    private static ValueAnimator motion(float start, float end, long time, java.util.function.Consumer<Float> update) {
        var animation = ValueAnimator.ofFloat(start, end);
        animation.setInterpolator(EASE);
        animation.setDuration(time);
        animation.addUpdateListener(a -> update.accept((Float)a.getAnimatedValue()));
        animation.start();
        return animation;
    }

    void attach(ScrollView page, int id, boolean auto, boolean solid, boolean busy, boolean rail) {
        if (vertical != rail) {
            vertical = rail;
            tabs.vertical(rail);
            compact = false;
            active = -1;
            var params = (FrameLayout.LayoutParams) getLayoutParams();
            params.gravity = rail ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            params.width = rail ? railWidth() : -1;
            params.setMarginStart(rail ? dp(12) : 0);
            params.bottomMargin = rail ? 0 : dp(10);
            setLayoutParams(params);
        }
        boolean animate = active >= 0 && isShown() && ValueAnimator.areAnimatorsEnabled();
        adaptive = auto && !vertical;
        watched = page;
        tabs.opaque(solid);
        boolean changed = id != active;
        active = id;
        int at = 0;
        while (at < IDS.length-1 && IDS[at] != id) at++;
        for (int i = 0; i < IDS.length; i++) {
            tabs.getChildAt(i).setEnabled(!busy);
            tabs.getChildAt(i).setSelected(i == at);
        }
        if (changed || !animate) {
            if (moving != null) moving.cancel();
            if (animate) moving = motion(tabs.cursor, at, 245, tabs::move);
            else tabs.move(at);
        }
        allowCreate = !vertical && (id == 1 || id == 2);
        create.setContentDescription(id == 1 ? "새 단축어" : "새 자동화");
        create.setTooltipText(create.getContentDescription());
        create.setEnabled(!busy);
        resize(!changed && adaptive && compact, animate && changed);
        if (page instanceof MenuScrollView gestures) gestures.initial(compact);
        observe(page, adaptive, small -> {
            if (page == watched && small != compact) resize(small, true);
        });
    }
    void detachPage() {
        watched = null;
        compact = false;
        if (resizing != null) resizing.cancel();
        if (moving != null) moving.cancel();
    }

    static void observe(ScrollView pane, boolean enabled, java.util.function.Consumer<Boolean> resize) {
        if (!enabled || pane == null) return;
        if (pane instanceof MenuScrollView gestures) gestures.observe(resize);
    }
    private void resize(boolean minimize, boolean animate) {
        compact = minimize;
        float from = shrink, to = compact ? 1f : 0f;
        float start = action, end = allowCreate && !compact ? 1f : 0f;
        if (resizing != null) resizing.cancel();
        if (animate && (from != to || start != end) && ValueAnimator.areAnimatorsEnabled()) {
            resizing = motion(0,1,240,f -> update(from+(to-from)*f,start+(end-start)*f));
        } else update(to,end);
    }
    private void update(float value, float add) {
        shrink = value;
        action = add;
        boolean shown = action > .025f;
        create.setVisibility(shown ? VISIBLE : INVISIBLE);
        create.setClickable(shown && !compact && allowCreate);
        create.setAlpha(action);
        create.setScaleX(.75f + action*.25f);
        create.setScaleY(.75f + action*.25f);
        requestLayout();
    }
    private int menuWidth, diameter, separation;
    @Override protected void onMeasure(int w, int h) {
        if (vertical) {
            int width = MeasureSpec.getSize(w);
            int height = Math.min(dp(MenuMotion.LENGTH_DP), MeasureSpec.getSize(h));
            tabs.collapse(0);
            tabs.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            setMeasuredDimension(width, height);
            return;
        }
        int available = MeasureSpec.getSize(w);
        diameter = dp(56);
        boolean stacked = available < dp(316);
        separation = stacked ? 0 : Math.round(action*(diameter+dp(10)));
        menuWidth = MenuMotion.width(getResources().getDisplayMetrics().density, available, separation, shrink);
        boolean iconOnly = available - (allowCreate ? dp(66) : 0) < dp(276) || getResources().getConfiguration().fontScale > 1.25f;
        float part = iconOnly ? 1 : shrink;
        tabs.collapse(part);
        tabs.measure(MeasureSpec.makeMeasureSpec(Math.max(0,menuWidth),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(MenuMotion.THICKNESS_DP)-Math.round(dp(10)*part),MeasureSpec.EXACTLY));
        int exact = MeasureSpec.makeMeasureSpec(diameter,MeasureSpec.EXACTLY);
        create.measure(exact,exact);
        setMeasuredDimension(available,dp(72)+(stacked ? Math.round(dp(62)*action) : 0));
    }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (vertical) { tabs.layout(0, 0, getWidth(), getHeight()); return; }
        int x = (getWidth()-menuWidth-separation)/2;
        int y = getHeight()-tabs.getMeasuredHeight()-dp(2);
        tabs.layout(x,y,x+menuWidth,y+tabs.getMeasuredHeight());
        int left = x + menuWidth + dp(10);
        int top = y+(tabs.getMeasuredHeight()-diameter)/2;
        if (getWidth()<dp(316)) { left=getWidth()-diameter-dp(8); top=y-diameter-dp(6); }
        create.layout(left,top,left+diameter,top+diameter);
    }
    private static final class Tabs extends GlassStage.Surface {
        private final ImageView[] icon = new ImageView[IDS.length];
        private final TextView[] label = new TextView[IDS.length];
        float cursor;
        Tabs(GlassStage stage,IntConsumer select) {
            super(stage);
            int edge = dp(MenuMotion.INSET_DP);
            setPadding(edge,edge,edge,edge);
            for (int i=0;i<IDS.length;i++) {
                int position = i;
                FrameLayout cell = new FrameLayout(getContext()) {
                    @Override public void setPressed(boolean pressed) {
                        super.setPressed(pressed);
                        if (ValueAnimator.areAnimatorsEnabled()) {
                            float scale = pressed ? .96f : 1f;
                            animate().scaleX(scale).scaleY(scale).setDuration(95).start();
                        }
                    }
                };
                cell.setContentDescription(NAMES[i]);
                cell.setTooltipText(NAMES[i]);
                cell.setFocusable(true);
                // One indicator is painted by the parent. A second cell ripple would cover it.
                cell.setOnClickListener(v -> select.accept(IDS[position]));
                var image = icon[i] = new ImageView(getContext());
                image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.addView(image,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
                var caption = label[i] = new TextView(getContext());
                caption.setText(NAMES[i]);
                caption.setTextSize(11);
                caption.setSingleLine();
                caption.setGravity(Gravity.CENTER);
                caption.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                cell.addView(caption,new FrameLayout.LayoutParams(-1,dp(20),Gravity.CENTER));
                addView(cell,new LinearLayout.LayoutParams(0,-1,1));
            }
        }
        void vertical(boolean vertical) {
            setOrientation(vertical ? VERTICAL : HORIZONTAL);
            for (int i=0; i<getChildCount(); i++) getChildAt(i).setLayoutParams(vertical
                    ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(0, -1, 1));
        }
        // Fill only the destination glyph when the indicator reaches it, even on a rapid retap.
        void move(float index) {
            cursor = index;
            for (int i=0;i<IDS.length;i++) {
                float amount = MenuMotion.emphasis(i, cursor, getChildAt(i).isSelected());
                boolean filled = amount > 0;
                if (icon[i].getDrawable() == null || icon[i].isActivated() != filled) {
                    icon[i].setActivated(filled);
                    icon[i].setImageResource(filled ? FILLED[i] : OUTLINE[i]);
                }
                int color = ColorUtils.blendARGB(muted,primary,amount);
                icon[i].setImageTintList(ColorStateList.valueOf(color));
                label[i].setTextColor(color);
            }
            invalidate();
        }
        void collapse(float fraction) {
            for (int i=0;i<IDS.length;i++) {
                label[i].setAlpha(1-fraction);
                label[i].setTranslationY(dp(13)+dp(5)*fraction);
                icon[i].setTranslationY(-dp(9)*(1-fraction));
            }
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            boolean rail = getOrientation() == VERTICAL;
            int pad = getPaddingLeft();
            float cell = ((rail ? getHeight() : getWidth()) - 2f*pad) / getChildCount();
            float center = pad + cell*(cursor+.5f);
            float half = cell*.5f;
            float radius = Math.min(cell, (rail ? getWidth() : getHeight())-2f*pad)*.5f;
            paint.setColor(ColorUtils.blendARGB(base,primary,dark ? .21f : .13f));
            if (rail) canvas.drawRoundRect(pad,center-half,getWidth()-pad,center+half,radius,radius,paint);
            else canvas.drawRoundRect(center-half,pad,center+half,getHeight()-pad,radius,radius,paint);
        }
    }
}
