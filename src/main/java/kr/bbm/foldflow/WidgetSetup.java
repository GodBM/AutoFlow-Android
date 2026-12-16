package kr.bbm.foldflow;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID;

/** The picker and the in-app size preview use the real RemoteViews but have no launch handlers. */
public final class WidgetSetup extends AppCompatActivity {
    static final String PREVIEW = "kr.bbm.foldflow.WIDGET_PREVIEW";
    private final Set<String> picked = new HashSet<>();
    private List<ShortcutStore.Shortcut> library;
    private boolean preview, single, follow;
    private int id, size = 1, ink, muted, accent, surface, fill;
    private FrameLayout canvas;
    private LinearLayout form;
    private MaterialButton save;
    private TextView note;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var prefs = getSharedPreferences("fold_flow",0);
        if (prefs.getBoolean("system_palette",true)) DynamicColors.applyToActivityIfAvailable(this);
        preview = PREVIEW.equals(getIntent().getAction());
        id = preview ? 0 : getIntent().getIntExtra(EXTRA_APPWIDGET_ID,0);
        setResult(RESULT_CANCELED);
        if (!preview && (id <= 0 || ShortcutWidget.owner(this,id) == null)) { finish(); return; }
        single = !preview && ShortcutWidget.owner(this,id) == ShortcutWidget.Single.class;
        var choice = ShortcutWidget.choice(this,id,single);
        follow = choice.follow();
        picked.addAll(choice.selected());
        try { library = new ShortcutStore(this).library(); }
        catch (Exception e) { finish(); return; }
        if (state != null) {
            if (preview) single = state.getBoolean("single");
            follow = !single && state.getBoolean("follow");
            size = state.getInt("size",1);
            picked.clear();
            picked.addAll(state.getStringArrayList("picked"));
        }
        picked.removeIf(key -> library.stream().noneMatch(s -> s.id().equals(key)));
        ink = MaterialColors.getColor(this,com.google.android.material.R.attr.colorOnSurface,0);
        muted = MaterialColors.getColor(this,com.google.android.material.R.attr.colorOnSurfaceVariant,ink);
        accent = MaterialColors.getColor(this,androidx.appcompat.R.attr.colorPrimary,ink);
        surface = MaterialColors.getColor(this,com.google.android.material.R.attr.colorSurfaceContainer,0);
        fill = MaterialColors.getColor(this,com.google.android.material.R.attr.colorSecondaryContainer,0);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getDecorView().setBackgroundColor(MaterialColors.getColor(this,
                com.google.android.material.R.attr.colorSurface,getColor(R.color.autoflow_surface)));
        var root = column();
        root.setOnApplyWindowInsetsListener((view,insets) -> {
            var p = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(p.left,p.top,p.right,p.bottom);
            return insets;
        });
        var bar = new MaterialToolbar(this);
        bar.setNavigationIcon(R.drawable.ic_arrow_back);
        bar.setNavigationIconTint(ink);
        bar.setNavigationContentDescription("뒤로");
        bar.setNavigationOnClickListener(v -> finish());
        bar.setTitle(preview ? "홈 화면 위젯" : getString(single ? R.string.widget_single : R.string.widget_collection));
        root.addView(bar,new LinearLayout.LayoutParams(-1,dp(62)));
        var scroll = new ScrollView(this);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        form = column();
        int padding = getResources().getDimensionPixelSize(R.dimen.page_inset);
        form.setPadding(padding,dp(4),padding,dp(18));
        var wrap = new FrameLayout(this);
        wrap.addView(form,new FrameLayout.LayoutParams(Math.min(dp(560),getResources().getDisplayMetrics().widthPixels),-2,Gravity.CENTER_HORIZONTAL));
        scroll.addView(wrap);
        if (!preview) {
            save = button("저장",true);
            save.setOnClickListener(v -> commit());
            var params = new LinearLayout.LayoutParams(-1,-2);
            params.setMargins(dp(20),dp(8),dp(20),dp(12));
            root.addView(save,params);
        }
        setContentView(root);
        rebuild();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("single",single);
        out.putBoolean("follow",follow);
        out.putInt("size",size);
        out.putStringArrayList("picked",new ArrayList<>(picked));
    }

    private void rebuild() {
        form.removeAllViews();
        if (preview) {
            var types = new LinearLayout(this);
            for (boolean one : new boolean[]{false,true}) {
                var b = button(getString(one ? R.string.widget_single : R.string.widget_collection),single == one);
                b.setSelected(single == one);
                b.setOnClickListener(v -> {
                    if (single == one) return;
                    single = one;
                    follow = !one;
                    size = one ? 0 : 1;
                    picked.clear();
                    if (one && !library.isEmpty()) picked.add(library.get(0).id());
                    rebuild();
                });
                types.addView(b,slot());
            }
            form.addView(types);
        }
        canvas = new FrameLayout(this);
        canvas.setBackground(shape(surface,28));
        canvas.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        var panel = new LinearLayout.LayoutParams(-1,dp(164));
        panel.setMargins(0,dp(12),0,dp(8));
        form.addView(canvas,panel);
        var dims = new LinearLayout(this);
        String[] labels = single ? new String[]{"1 × 1","2 × 1","2 × 2"} : new String[]{"2 × 1","4 × 2","4 × 3"};
        for (int i=0;i<labels.length;i++) {
            int index = i;
            var item = button(labels[i],size == i);
            item.setSelected(size == i);
            item.setOnClickListener(v -> { size = index; rebuild(); });
            dims.addView(item,slot());
        }
        form.addView(dims);
        note = text("",14,muted);
        note.setPadding(dp(6),dp(10),dp(6),dp(16));
        form.addView(note);
        if (!single) {
            var modes = new LinearLayout(this);
            for (boolean stars : new boolean[]{true,false}) {
                var item = button(stars ? "즐겨찾기" : "직접 선택",follow == stars);
                item.setSelected(follow == stars);
                item.setOnClickListener(v -> { follow = stars; rebuild(); });
                modes.addView(item,slot());
            }
            form.addView(modes);
        }
        if (follow) {
            copy("별표를 추가하거나 해제하면 위젯에도 반영됩니다.");
        } else {
            copy(single ? "실행할 단축어를 하나 선택하세요." : "위젯에 표시할 단축어를 선택하세요.");
            int gap = getResources().getDimensionPixelSize(R.dimen.list_item_gap);
            boolean first = true;
            for (var s : library) {
                boolean selected = picked.contains(s.id());
                var row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(58));
                row.setPadding(dp(16),dp(6),dp(16),dp(6));
                row.setBackground(shape(selected ? fill : surface,16));
                row.setSelected(selected);
                var icon = new ImageView(this);
                icon.setImageResource(ShortcutIcon.drawable(getSharedPreferences("fold_flow",0),s));
                icon.setImageTintList(ColorStateList.valueOf(accent));
                row.addView(icon,dp(24),dp(24));
                var label = text(s.title(),16,ink);
                label.setPadding(dp(14),0,dp(8),0);
                row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                var check = new ImageView(this);
                check.setImageResource(R.drawable.ic_check_circle);
                check.setImageTintList(ColorStateList.valueOf(accent));
                check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
                row.addView(check,dp(24),dp(24));
                row.setOnClickListener(v -> {
                    if (single) picked.clear();
                    if (!picked.add(s.id())) picked.remove(s.id());
                    rebuild();
                });
                var p = new LinearLayout.LayoutParams(-1,-2);
                if (!first) p.topMargin = gap;
                first = false;
                form.addView(row,p);
            }
        }
        if (library.isEmpty()) copy("단축어 탭에서 먼저 단축어를 저장하세요.");
        if (preview) copy("홈 화면의 빈 곳을 길게 누르고 위젯 → AutoFlow에서 추가하세요. 미리보기에서는 실행되거나 저장되지 않습니다.");
        if (save != null) save.setEnabled(follow || !picked.isEmpty());
        canvas.post(this::drawPreview);
    }
    private void drawPreview() {
        if (canvas.getWidth() == 0) return;
        int w = Math.min(canvas.getWidth()-dp(20),dp(single ? (size == 0 ? 68 : 148) : size == 0 ? 148 : 306));
        int h = dp(single ? (size == 2 ? 148 : 68) : size == 0 ? 60 : size == 1 ? 138 : 208);
        var params = canvas.getLayoutParams();
        params.height = h+dp(28);
        canvas.setLayoutParams(params);
        canvas.removeAllViews();
        try {
            var display = new ShortcutWidget.Display(this,0,single,choice(),0);
            float density = getResources().getDisplayMetrics().density;
            // Use the framework inflater just like a launcher. AppCompat substitutes image
            // classes on an Activity, which loses the platform's @RemotableViewMethod tags.
            var view = display.render(Math.round(w/density),Math.round(h/density)).apply(getApplicationContext(),canvas);
            canvas.addView(view,new FrameLayout.LayoutParams(w,h,Gravity.CENTER));
            note.setText("크기 미리보기 · 홈 화면 격자에 맞춰 가로와 세로를 조절할 수 있어요.");
        } catch (Exception e) {
            note.setText("위젯을 표시하지 못했어요.");
            android.util.Log.w("AutoFlow","위젯 미리보기",e);
        }
    }
    private ShortcutWidget.Choice choice() {
        return new ShortcutWidget.Choice(follow,follow ? Set.of() : picked);
    }
    private void commit() {
        var type = ShortcutWidget.owner(this,id);
        if (preview || type == null || (type == ShortcutWidget.Single.class) != single) { finish(); return; }
        if (!follow && (picked.isEmpty() || single && picked.size()!=1)) return;
        if (!ShortcutWidget.save(this,id,choice())) { note.setText("저장하지 못했어요. 다시 시도하세요."); return; }
        ShortcutWidget.update(this,id);
        setResult(RESULT_OK,new Intent().putExtra(EXTRA_APPWIDGET_ID,id));
        finish();
    }
    private MaterialButton button(String title, boolean active) {
        var b = (MaterialButton)getLayoutInflater().inflate(active ? R.layout.button_filled : R.layout.button_tonal,null);
        b.setText(title);
        b.setPadding(dp(4),0,dp(4),0);
        return b;
    }
    private LinearLayout.LayoutParams slot() {
        var p = new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(3),0,dp(3),0);
        return p;
    }
    private LinearLayout column() {
        var view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private void copy(String s) {
        var t = text(s,14,muted);
        t.setPadding(dp(6),dp(14),dp(6),dp(14));
        form.addView(t);
    }
    private TextView text(String s, int sp, int color) {
        var t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }
    private GradientDrawable shape(int color, int radius) {
        var shape = new GradientDrawable();
        shape.setCornerRadius(dp(radius));
        shape.setColor(color);
        return shape;
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
