package kr.bbm.foldflow;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.core.graphics.ColorUtils;
import com.google.android.material.color.MaterialColors;

/** Only the page behind a floating control is sampled. Never capture a window or another app.
 * Record the page once, draw it normally, then replay a small crop under the control. */
final class GlassStage extends FrameLayout {
    private final RenderNode page = new RenderNode("AutoFlow content");

    GlassStage(Context context) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
    }
    @Override protected boolean drawChild(Canvas canvas, View child, long time) {
        if (Build.VERSION.SDK_INT < 31 || !canvas.isHardwareAccelerated() || child != getChildAt(0)
                || getChildCount() < 2 || getChildAt(1).getVisibility() != VISIBLE)
            return super.drawChild(canvas, child, time);
        page.setPosition(0, 0, getWidth(), getHeight());
        var content = page.beginRecording(getWidth(), getHeight());
        boolean again;
        try { again = super.drawChild(content, child, time); }
        finally { page.endRecording(); }
        canvas.drawRenderNode(page);
        return again;
    }
    @Override protected void onDetachedFromWindow() {
        page.discardDisplayList();
        super.onDetachedFromWindow();
    }

    static class Surface extends LinearLayout {
        final GlassStage stage;
        final int primary, ink, muted, container, base;
        final boolean dark;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final RenderNode crop = new RenderNode("AutoFlow backdrop");
        private final int[] origin = new int[2], point = new int[2];
        private Shader sheen, edge;
        private final int bleed;
        private boolean solid;

        Surface(GlassStage stage) {
            super(stage.getContext());
            this.stage = stage;
            setWillNotDraw(false);
            setClipToOutline(true);
            setGravity(android.view.Gravity.CENTER);
            setOrientation(HORIZONTAL);
            setElevation(dp(6));
            ink = color(com.google.android.material.R.attr.colorOnSurface);
            muted = color(com.google.android.material.R.attr.colorOnSurfaceVariant);
            primary = color(androidx.appcompat.R.attr.colorPrimary);
            container = color(com.google.android.material.R.attr.colorPrimaryContainer);
            base = color(com.google.android.material.R.attr.colorSurfaceContainerLow);
            dark = ColorUtils.calculateLuminance(base) < .45;
            setOutlineAmbientShadowColor(ColorUtils.setAlphaComponent(Color.BLACK, 90));
            setOutlineSpotShadowColor(ColorUtils.setAlphaComponent(Color.BLACK, 100));
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius(v.getWidth(), v.getHeight()));
                }
            });
            bleed = dp(24);
            if (Build.VERSION.SDK_INT >= 31)
                crop.setRenderEffect(RenderEffect.createBlurEffect(dp(16), dp(16), Shader.TileMode.CLAMP));
        }
        final float radius(int width, int height) { return MenuMotion.capsuleRadius(width, height); }
        void opaque(boolean value) { solid = value; invalidate(); }
        final int color(int attr) { return MaterialColors.getColor(this, attr); }
        final int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w,h,oldw,oldh);
            if (w == 0 || h == 0) return;
            bounds.set(0,0,w,h);
            invalidateOutline();
            sheen = new LinearGradient(0,0,w*.23f,h, dark ? 0x17ffffff : 0x68ffffff,
                    dark ? 0x03ffffff : 0x06ffffff, Shader.TileMode.CLAMP);
            edge = new LinearGradient(0,0,0,h,new int[]{dark ? 0x59FFFFFF : 0xFFFFFFFF,
                    dark ? 0x15FFFFFF : 0x59FFFFFF, dark ? 0x29FFFFFF : 0xA6FFFFFF},
                    new float[]{0,.65f,1},Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (bounds.isEmpty()) return;
            boolean blur = !solid && Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated()
                    && stage.page.hasDisplayList();
            if (blur) {
                stage.getLocationInWindow(origin);
                getLocationInWindow(point);
                int w = getWidth() + 2*bleed, h = getHeight() + 2*bleed;
                crop.setPosition(-bleed, -bleed, w-bleed, h-bleed);
                var c = crop.beginRecording(w, h);
                try {
                    c.drawColor(base);
                    c.translate(origin[0] - point[0] + bleed, origin[1] - point[1] + bleed);
                    c.drawRenderNode(stage.page);
                } finally { crop.endRecording(); }
                canvas.drawRenderNode(crop);
            }
            float r = radius(getWidth(), getHeight());
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(ColorUtils.setAlphaComponent(base, blur ? (dark ? 190 : 183) : 255));
            canvas.drawRoundRect(bounds,r,r,paint);
            paint.setShader(sheen);
            canvas.drawRoundRect(bounds,r,r,paint);
            paint.setShader(edge);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density * .8f));
            float inset = paint.getStrokeWidth()*.5f;
            canvas.drawRoundRect(inset,inset,getWidth()-inset,getHeight()-inset,r,r,paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
        }
        @Override protected void onDetachedFromWindow() {
            crop.discardDisplayList();
            super.onDetachedFromWindow();
        }
    }
}
