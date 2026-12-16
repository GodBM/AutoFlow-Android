package kr.bbm.foldflow;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupMenu;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import static com.google.android.material.R.style.*;
import static kr.bbm.foldflow.ShortcutOptions.Access;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import rikka.shizuku.Shizuku;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.slidingpanelayout.widget.SlidingPaneLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class MainActivity extends AppCompatActivity {
    private int INK, MUTED, BACKGROUND, SURFACE, SECONDARY_BOX, PRIMARY, PRIMARY_BOX, ON_SECONDARY_BOX, TERTIARY_BOX, ON_TERTIARY_BOX, ERROR, ON_PRIMARY, ON_CONTAINER;
    private static final String SYSTEM_PALETTE = "system_palette";
    private static final String APPEARANCE = "appearance";
    private Automations automation;
    private AppWatch watcher;
    private ShortcutStore shortcuts;
    private TrashStore trash;
    private List<ShortcutStore.Shortcut> library = new ArrayList<>();
    private List<Workflow.Step> steps = new ArrayList<>();
    public static class Session extends androidx.lifecycle.ViewModel {
        final EditHistory history = new EditHistory();
    }
    private EditHistory history;
    private ShortcutStore.Shortcut pendingNew;
    private int pendingIcon = -1;
    private String selectedId;
    private int pendingTone;
    private String editorResult = "";
    private boolean busy;
    private ScrollView scroll;
    private android.content.SharedPreferences.OnSharedPreferenceChangeListener listener;
    private final Shizuku.OnBinderReceivedListener onBinder = () -> refresh(false);
    private final Shizuku.OnBinderDeadListener onBinderDead = () -> refresh(false);
    private final Shizuku.OnRequestPermissionResultListener onPermission = (code, result) -> refresh(false);

    @Override protected void attachBaseContext(android.content.Context base) {
        int mode = base.getSharedPreferences("fold_flow", MODE_PRIVATE).getInt(APPEARANCE,
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        AppCompatDelegate.setDefaultNightMode(mode);
        super.attachBaseContext(base);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (getSharedPreferences("fold_flow", MODE_PRIVATE).getBoolean(SYSTEM_PALETTE, true))
            DynamicColors.applyToActivityIfAvailable(this);
        history = new androidx.lifecycle.ViewModelProvider(this).get(Session.class).history;
        getWindow().setDecorFitsSystemWindows(false);
        boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        var bars = getWindow().getDecorView().getWindowInsetsController();
        if (bars != null) {
            int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            bars.setSystemBarsAppearance(night ? 0 : light, light);
        }
        INK = color(com.google.android.material.R.attr.colorOnSurface);
        MUTED = color(com.google.android.material.R.attr.colorOnSurfaceVariant);
        BACKGROUND = color(com.google.android.material.R.attr.colorSurface);
        SURFACE = color(com.google.android.material.R.attr.colorSurfaceContainerLow);
        SECONDARY_BOX = color(com.google.android.material.R.attr.colorSecondaryContainer);
        PRIMARY = color(androidx.appcompat.R.attr.colorPrimary);
        PRIMARY_BOX = color(com.google.android.material.R.attr.colorPrimaryContainer);
        ON_PRIMARY = color(com.google.android.material.R.attr.colorOnPrimary);
        ON_CONTAINER = color(com.google.android.material.R.attr.colorOnPrimaryContainer);
        ON_SECONDARY_BOX = color(com.google.android.material.R.attr.colorOnSecondaryContainer);
        TERTIARY_BOX = color(com.google.android.material.R.attr.colorTertiaryContainer);
        ON_TERTIARY_BOX = color(com.google.android.material.R.attr.colorOnTertiaryContainer);
        destinations = new Destinations(this);
        if (state != null) { tab = state.getInt("tab", STARS); returnTab = state.getInt("return_tab"); }
        ERROR = color(androidx.appcompat.R.attr.colorError);
        getOnBackPressedDispatcher().addCallback(this, back);
        automation = new Automations(this);
        watcher = new AppWatch(this);
        shortcuts = new ShortcutStore(this);
        trash = new TrashStore(this);
        collections = new CollectionsStore(this);
        if (state != null) groupFilter = state.getString("group_filter");
        try {
            library = shortcuts.library();
            if (state != null && state.getString("shortcut") != null) {
                if (state.containsKey("newTitle")) {
                    pendingNew = new ShortcutStore.Shortcut(state.getString("shortcut"), state.getString("newTitle"), List.of());
                    pendingIcon = state.getInt("newIcon", -1);
                    pendingTone = state.getInt("newTone", 0);
                }
                ShortcutStore.Shortcut restored = pendingNew == null ? shortcuts.find(state.getString("shortcut")) : pendingNew;
                selectedId = restored.id();
                if (!selectedId.equals(history.id)) {
                    history.reset(selectedId, restored.steps());
                    String pending = state.getString("draft");
                    if (pending != null) history.change(ShortcutStore.decode(new org.json.JSONArray(pending)));
                }
                steps = history.current;
                editorResult = state.getString("editor_result", "");
            }
        } catch (Exception error) { editorResult = Automations.message(error); }

        listener = (prefs, key) -> {
            if (key == null || key.equals(ShortcutStore.LIBRARY) || key.equals("favorites") || key.startsWith("icon/")
                    || key.equals(ShortcutAccess.KEY) || key.equals(RuleStore.KEY)) ShortcutWidget.changed(this);
            if (busy) return;
            if (SettingHold.KEY.equals(key) || AppWatch.IDS.equals(key) || AppWatch.STATUS.equals(key) || Automations.ACTIVE.equals(key) || (key != null && (key.startsWith("sim_status_") || key.startsWith("tile/")))) refresh(false);
        };
        automation.preferences.registerOnSharedPreferenceChangeListener(listener);
        Shizuku.addBinderReceivedListenerSticky(onBinder);
        Shizuku.addBinderDeadListener(onBinderDead);
        Shizuku.addRequestPermissionResultListener(onPermission);
        refresh(true);
        UpdateJob.prefs(this).registerOnSharedPreferenceChangeListener(updateListener);
        checkReviewIntent(getIntent());
    }

    private volatile boolean windowActive;
    @Override protected void onPause() {
        if (UpdateJob.foreground.get()==this) UpdateJob.foreground.clear();
        windowActive = false;
        super.onPause();
    }

    @Override protected void onResume() {
        UpdateJob.foreground = new java.lang.ref.WeakReference<>(this);
        windowActive = true;
        super.onResume();
        if (updateStatus!=null) updateStatus.run();
        if (automation != null) {
            RestoreService.resume(this);
            var bin = trash;
            Automations.IO.execute(() -> { bin.purgeExpired(); bin.schedule(); });
            refresh(false);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("group_filter", groupFilter);
        state.putInt("tab", tab);
        state.putInt("return_tab", returnTab);
        state.putString("shortcut", selectedId);
        if (pendingNew != null) {
            state.putString("newTitle", pendingNew.title());
            state.putInt("newIcon", pendingIcon);
            state.putInt("newTone",pendingTone);
        }
        if (dirty()) try {
            String draft = ShortcutStore.encode(steps).toString();
            if (draft.length() <= 130000) state.putString("draft", draft);
        } catch (Exception ignored) {}
        state.putString("editor_result", editorResult);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        UpdateJob.prefs(this).unregisterOnSharedPreferenceChangeListener(updateListener);
        Shizuku.removeBinderReceivedListener(onBinder);
        Shizuku.removeBinderDeadListener(onBinderDead);
        Shizuku.removeRequestPermissionResultListener(onPermission);
        if (automation != null) automation.preferences.unregisterOnSharedPreferenceChangeListener(listener);
        super.onDestroy();
    }

    private void refresh(boolean top) {
        runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) render(top); });
    }

    private FrameLayout host;
    private SettingsPages settings;
    private final PageMotion gesture = new PageMotion();
    private View editorPreview;
    private int originScroll;
    private boolean closingDetail;
    private boolean detailOnly() { return wide && (returnTab == 0 || returnTab == tab); }

    private BackMotion.Target backTarget() {
        return BackMotion.target(settings.top() != null, selecting(), selectedId != null);
    }

    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackStarted(androidx.activity.BackEventCompat event) {
            if (busy) return;
            switch (backTarget()) {
                case PAGE -> gesture.start(settings.top(), null, event);
                case EDITOR -> gesture.start(PageMotion.current(detailOnly() ? detailHost : host), editorPreview, event);
                case SELECTION, SYSTEM -> { }
            }
        }

        @Override public void handleOnBackProgressed(androidx.activity.BackEventCompat event) {
            gesture.progress(event);
        }

        @Override public void handleOnBackCancelled() { gesture.cancel(true); }

        @Override public void handleOnBackPressed() {
            if (busy) { gesture.cancel(true); return; }
            switch (backTarget()) {
                case PAGE -> {
                    gesture.commit();
                    settings.pop();
                }
                case SELECTION -> endSelection();
                case EDITOR -> {
                    closingDetail = gesture.active() && detailOnly() && !dirty();
                    if (dirty()) gesture.cancel(true); else gesture.commit();
                    showAll();
                    closingDetail = false;
                }
                case SYSTEM -> gesture.cancel(false);
            }
        }
    };

    private void updateBack() {
        var target = backTarget();
        back.setEnabled(target != BackMotion.Target.SYSTEM);
        boolean covered = target == BackMotion.Target.PAGE;
        int access = covered ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO;
        host.setImportantForAccessibility(access);
        dock.setImportantForAccessibility(access);
        int focus = covered ? android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS : android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS;
        host.setDescendantFocusability(focus);
        dock.setDescendantFocusability(focus);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration next) {
        super.onConfigurationChanged(next);
        gesture.cancel(false);
        editorPreview = null;
        if (host != null) refresh(false);
    }

    private void settingsPage(String title, LinearLayout form, String label, Runnable save) {
        View submit = save == null ? null : action(label, R.drawable.ic_check, true, save);
        settings.push(title, form, submit);
    }

    private void settingsPage(String title, LinearLayout form) {
        settingsPage(title, form, null, null);
    }

    private PageMotion.Mode motion = PageMotion.Mode.NONE;
    private int returnTab;
    private int tab = LibraryActions.FAVORITES;
    private int tabOrder(int value) { return LibraryActions.position(value); }
    private boolean wide, railMode;
    private FrameLayout detailHost;
    private int detailWidth;
    private final ItemMotion<String> thumbnailMotion = new ItemMotion<>(), ruleMotion = new ItemMotion<>();
    private final ItemMotion<StepKey> stepMotion = new ItemMotion<>();
    private record StepKey(Workflow.Step step) {
        @Override public boolean equals(Object o) { return o instanceof StepKey k && k.step == step; }
        @Override public int hashCode() { return System.identityHashCode(step); }
    }
    private String renderedEditor, renderedList, inserted;
    private int renderedTab;
    private SwipeRow revealed;
    private final java.util.Map<StepKey, View> stepCells = new java.util.HashMap<>();
    private final java.util.Map<String, View> ruleCells = new java.util.HashMap<>();
    private final java.util.Map<String, View> libraryCells = new java.util.HashMap<>();

    private void switchDetail() {
        if (detailHost == null) { refresh(true); return; }
        for (var entry : libraryCells.entrySet()) entry.getValue().setSelected(entry.getKey().equals(selectedId));
        stepCells.clear();
        revealed = null;
        renderedEditor = selectedId;
        PageMotion.show(detailHost, page(false, detailWidth), closingDetail ? PageMotion.Mode.BACK : PageMotion.Mode.DETAIL);
        updateBack();
        motion = PageMotion.Mode.NONE;
    }

    private void libraryCell(View cell, String id, int fill) {
        paint(cell, fill, 24, 24);
        var ripple = (android.graphics.drawable.RippleDrawable) cell.getBackground();
        var shape = (com.google.android.material.shape.MaterialShapeDrawable) ripple.getDrawable(0);
        shape.setFillColor(new ColorStateList(new int[][]{{android.R.attr.state_selected}, {}},
                new int[]{PRIMARY_BOX, fill}));
        boolean checked = picked.contains(id);
        cell.setSelected(selecting() ? checked : id.equals(selectedId));
        if (selecting()) {
            cell.setStateDescription(checked ? "선택됨" : "선택 안 됨");
            if (checked) {
                shape.setStrokeWidth(dp(2));
                shape.setStrokeColor(ColorStateList.valueOf(PRIMARY));
            }
        }
        cell.setOnLongClickListener(v -> { selectCard(id); return true; });
        libraryCells.put(id, cell);
    }
    private GlassStage stage;
    private FloatingMenu dock;

    private boolean navigate(int nextTab) {
        if (busy) return false;
        if (settings.top() != null || selecting()) return false;
        if (nextTab == tab && selectedId == null) {
            (libraryScroll != null ? libraryScroll : scroll).smoothScrollTo(0, 0);
            return true;
        }
        if (dirty()) {
            leave(() -> { tab = nextTab; returnTab = 0; motion = PageMotion.Mode.BACK; showAll(); });
            return false;
        }
        libraryScroll = null;
        libraryY = 0;
        returnTab = 0;
        motion = nextTab == tab ? PageMotion.Mode.BACK :
                tabOrder(nextTab) < tabOrder(tab) ? PageMotion.Mode.TAB_LEFT : PageMotion.Mode.TAB_RIGHT;
        tab = nextTab;
        showAll();
        return true;
    }

    private boolean autoControls() {
        return automation.preferences.getBoolean(FloatingMenu.COLLAPSE, true)
                && android.animation.ValueAnimator.areAnimatorsEnabled()
                && !getSystemService(android.view.accessibility.AccessibilityManager.class).isTouchExplorationEnabled();
    }

    private boolean solidControls() { return automation.preferences.getBoolean(FloatingMenu.SOLID, false); }

    private Destinations destinations;
    private int libraryY;
    private ScrollView libraryScroll;

    private void render(boolean top) {
        if (gesture.active() && settings.top() == null) gesture.cancel(false);
        int position = scroll == null || top ? 0 : scroll.getScrollY();
        if (motion == PageMotion.Mode.BACK && tab == 2) position = originScroll;
        if (libraryScroll != null) libraryY = libraryScroll.getScrollY();
        libraryScroll = null;
        int width = getResources().getConfiguration().screenWidthDp;
        boolean rail = MenuMotion.rail(width, getResources().getConfiguration().screenHeightDp);
        wide = rail && width >= 720 && listTab();
        railMode = rail;
        if (host == null) {
            stage = new GlassStage(this);
            host = new FrameLayout(this);
            stage.addView(host, new FrameLayout.LayoutParams(-1, -1));
            dock = new FloatingMenu(stage, this::navigate, () -> {
                if (busy || selectedId != null) return;
                if (tab == 1) createShortcut();
                else if (tab == 2) chooseAutomation();
            });
            var dockPos = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            dockPos.bottomMargin = dp(10);
            stage.addView(dock, dockPos);
            settings = new SettingsPages(this);
            settings.onChanged(() -> {
                if (settings.depth()==0) updateStatus=null;
                updateBack();
            });
            stage.addView(settings, new FrameLayout.LayoutParams(-1, -1));
            setContentView(stage);
        }
        stage.setBackgroundColor(BACKGROUND);
        int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
        Insets stable = getWindowManager().getCurrentWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(types);
        stage.setPadding(stable.left, stable.top, stable.right, stable.bottom);
        stage.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets safe = Insets.max(stable, insets.getInsets(types | WindowInsets.Type.ime()));
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return WindowInsets.CONSUMED;
        });
        LinearLayout root = row();
        root.setBackgroundColor(BACKGROUND);
        LinearLayout screen = column(0);
        int railSpace = rail ? dock.railWidth() + dp(16) : 0;
        if (rail) root.addView(new View(this), railSpace, 1);
        detailHost = null;
        var oldLibrary = new java.util.HashMap<>(libraryCells);
        var oldRules = new java.util.HashMap<>(ruleCells);
        var oldSteps = new java.util.HashMap<>(stepCells);
        ruleCells.clear();
        stepCells.clear();
        revealed = null;
        libraryCells.clear();
        root.addView(screen, new LinearLayout.LayoutParams(0, -1, 1));
        if (wide) {
            SlidingPaneLayout panes = new SlidingPaneLayout(this);
            int window = getWindowManager().getCurrentWindowMetrics().getBounds().width();
            float density = getResources().getDisplayMetrics().density;
            int listPx = MenuMotion.libraryWidth(window, stable.left, railSpace, dp(8));
            panes.addView(page(true, Math.round(listPx / density)), new SlidingPaneLayout.LayoutParams(listPx, -1));
            var size = new SlidingPaneLayout.LayoutParams(0, -1);
            size.weight = 1;
            LinearLayout detail = row();
            detailWidth = Math.round((window - window / 2 - stable.right - dp(16)) / density);
            detailHost = new FrameLayout(this);
            paint(detailHost, color(com.google.android.material.R.attr.colorSurfaceContainer), 28, 28);
            detailHost.setClipToOutline(true);
            detailHost.addView(page(false, detailWidth));
            var gap = new LinearLayout.LayoutParams(0, -1, 1);
            gap.setMargins(dp(8), dp(8), dp(16), dp(8));
            detail.addView(detailHost, gap);
            panes.addView(detail, size);
            screen.addView(panes, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            screen.addView(page(listTab() && selectedId == null, width - Math.round(railSpace / getResources().getDisplayMetrics().density)),
                    new LinearLayout.LayoutParams(-1, 0, 1));
        }
        if (!selecting() && (rail || selectedId == null)) {
            dock.attach(scroll, tab, autoControls(), solidControls(), busy, rail);
            dock.setVisibility(View.VISIBLE);
        } else {
            dock.detachPage();
            dock.setVisibility(View.GONE);
        }
        // Keep page content out of the translucent rail while its single indicator travels.
        boolean changingTab = motion == PageMotion.Mode.TAB_LEFT || motion == PageMotion.Mode.TAB_RIGHT;
        String scope = listTab() && (wide || selectedId == null) ? tab + "/" + groupFilter + "/" + grid() : "";
        thumbnailMotion.update(stage, oldLibrary, libraryCells, !scope.isEmpty() && scope.equals(renderedList),
                libraryCells.containsKey(inserted) ? inserted : null);
        if (libraryCells.containsKey(inserted)) inserted = null;
        ruleMotion.update(stage, oldRules, ruleCells, renderedTab == 2 && tab == 2, null);
        stepMotion.update(stage, oldSteps, stepCells, selectedId != null && selectedId.equals(renderedEditor)
                && oldSteps.size() != stepCells.size(), null);
        renderedEditor = selectedId;
        renderedList = scope;
        renderedTab = tab;
        PageMotion.show(host, root, rail && changingTab ? PageMotion.Mode.DETAIL : motion);
        motion = PageMotion.Mode.NONE;
        if (selectedId == null) editorPreview = null;
        updateBack();
        refreshRulePage();
        stage.requestApplyInsets();
        restorePosition(scroll, position);
        restorePosition(libraryScroll, libraryY);
    }

    private void restorePosition(ScrollView view, int y) {
        if (view != null && y > 0) view.post(() -> view.scrollTo(0, y));
    }

    private View page(boolean list, int width) {
        LinearLayout page = column(0);
        boolean editor = !list && selectedId != null;
        var bar = new MaterialToolbar(this);
        bar.setBackgroundColor(wide && !list ? android.graphics.Color.TRANSPARENT : BACKGROUND);
        bar.setTitleTextColor(INK);
        bar.setNavigationIconTint(INK);
        if (list && selecting()) {
            bar.setTitle(picked.size() + "개 선택");
            bar.setNavigationIcon(R.drawable.ic_close);
            bar.setNavigationContentDescription("선택 종료");
            bar.setNavigationOnClickListener(v -> endSelection());
            var all = visibleShortcuts();
            var selectAll = action("전체 선택", R.drawable.ic_check, false, () -> {
                for (var s : all) picked.add(s.id());
                refresh(false);
            });
            selectAll.setEnabled(!busy && picked.size() < all.size());
            var params = new androidx.appcompat.widget.Toolbar.LayoutParams(-2,-2,Gravity.END | Gravity.CENTER_VERTICAL);
            params.setMarginEnd(dp(12));
            bar.addView(selectAll, params);
        } else if (editor) {
            var shortcut = selected();
            int icon = shortcut == pendingNew && pendingIcon >= 0 ? pendingIcon
                    : ShortcutIcon.index(automation.preferences, shortcut);
            bar.setLogo(symbol(ShortcutIcon.IMAGES[icon], PRIMARY, 24).getDrawable());
            bar.setLogoDescription("단축어 아이콘 · " + ShortcutIcon.LABELS[icon]);
            bar.setContentInsetStartWithNavigation(0);
            bar.setTitleMarginStart(dp(8));
            bar.setTitleMarginEnd(dp(2));
            bar.setTitleTextAppearance(this, TextAppearance_Material3_TitleMedium_Emphasized);
            bar.setTitle(shortcut.title());
            bar.setNavigationIcon(wide ? R.drawable.ic_close : R.drawable.ic_arrow_back);
            bar.setNavigationContentDescription("편집기 닫기");
            bar.setNavigationOnClickListener(v -> showAll());
            var tools = new LinearLayout(this);
            tools.addView(iconButton(R.drawable.ic_edit, "이름 및 아이콘 편집", v -> nameDialog(selected())),
                    new LinearLayout.LayoutParams(dp(48),dp(48)));
            if (shortcut != pendingNew || !ShortcutOptions.access(steps,false,LocalSim.available(this)).isEmpty())
                tools.addView(iconButton(R.drawable.ic_more_vert, "단축어 옵션", v -> shortcutMenu(v, selected())),
                        new LinearLayout.LayoutParams(dp(48),dp(48)));
            bar.addView(tools, new androidx.appcompat.widget.Toolbar.LayoutParams(-2,dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
        } else if (list || !listTab()) {
            bar.setTitle(tab == STARS ? "즐겨찾기" : list ? "단축어" : tab == 2 ? "자동화" : tab == LibraryActions.KITS ? "추천" : "설정");
            bar.setTitleTextAppearance(this, TextAppearance_Material3_HeadlineMedium_Emphasized);
            if (list && tab == 1 && collections.all().isEmpty())
                bar.addView(iconButton(R.drawable.ic_create_new_folder, "그룹 관리", v -> groupManager()),
                        new androidx.appcompat.widget.Toolbar.LayoutParams(dp(48),dp(48),Gravity.END | Gravity.CENTER_VERTICAL));
            if (list && width >= 344 && getResources().getConfiguration().fontScale <= 1.3f) {
                boolean grid = grid();
                bar.addView(iconButton(grid ? R.drawable.ic_format_list_bulleted : R.drawable.ic_grid_view,
                        grid ? "목록으로 보기" : "격자로 보기", v -> {
                            automation.preferences.edit().putBoolean("grid", !grid).apply();
                            refresh(true);
                        }), new androidx.appcompat.widget.Toolbar.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));
            }
        }
        if (editor || list || !listTab()) page.addView(bar, new LinearLayout.LayoutParams(-1, dp(editor ? 64 : 76)));
        GlassStage frame = new GlassStage(this);
        ScrollView pane = new MenuScrollView(this);
        pane.setFillViewport(true);
        pane.setClipToPadding(false);
        if (list) libraryScroll = pane;
        if (!list || !wide) scroll = pane;
        LinearLayout content = column(12);
        int pad = getResources().getDimensionPixelSize(R.dimen.page_inset);
        boolean floating = selecting() || editor || !railMode || (list && tab == 1) || tab == 2;
        content.setPadding(pad, dp(6), pad, dp(floating ? (width < 316 ? 170 : 108) : 24));
        if (list) {
            showLibrary(content, width >= 344 && getResources().getConfiguration().fontScale <= 1.3f && grid());
        } else if (editor) {
            showEditor(content);
        } else if (tab == 2) {
            showSchedules(content);
        } else if (tab == LibraryActions.KITS) {
            showKits(content,width);
        } else if (tab == 3) {
            showSettings(content);
        } else {
            content.setGravity(Gravity.CENTER);
            content.addView(symbol(R.drawable.ic_widgets, PRIMARY, 48));
            var emptyTitle = text("단축어를 선택하세요", TextAppearance_Material3_TitleLarge, INK);
            emptyTitle.setGravity(Gravity.CENTER);
            content.addView(emptyTitle);
            var emptyHint = text("여기에서 동작을 편집하고 미리 볼 수 있어요.", BODY, MUTED);
            emptyHint.setGravity(Gravity.CENTER);
            content.addView(emptyHint);
        }
        pane.addView(content, new ScrollView.LayoutParams(width > 680 && tab!=LibraryActions.KITS ? dp(660) : -1, -2, Gravity.CENTER_HORIZONTAL));
        frame.addView(pane, new FrameLayout.LayoutParams(-1, -1));
        page.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        if (list && selecting()) {
            selectionActions(frame, width);
        } else if (railMode && ((list && tab == 1) || (!editor && tab == 2))) {
            var fab = (com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton)
                    getLayoutInflater().inflate(R.layout.fab, frame, false);
            if (tab == 2) fab.setText("새 자동화");
            fab.setOnClickListener(v -> { if (tab == 2) chooseAutomation(); else createShortcut(); });
            fab.setEnabled(!busy);
            var params = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.BOTTOM);
            params.setMargins(0, 0, dp(16), dp(16));
            fab.setContentDescription(fab.getText());
            frame.addView(fab, params);
            FloatingMenu.observe(pane, autoControls(), small -> { if (small) fab.shrink(); else fab.extend(); });
        } else if (editor) {
            LinearLayout editTools = row();
            editTools.setPadding(dp(8), dp(2), dp(12), dp(2));
            editTools.setGravity(Gravity.CENTER_VERTICAL);
            var undo = iconButton(R.drawable.ic_undo, "실행 취소", v -> { history.undo(); updateDraft(); });
            var redo = iconButton(R.drawable.ic_redo, "다시 실행", v -> { history.redo(); updateDraft(); });
            boolean allowEdits = !automation.active(selectedId) && !automation.sim.pending(selectedId);
            boolean editable = !busy && allowEdits;
            undo.setEnabled(editable && history.canUndo());
            redo.setEnabled(editable && history.canRedo());
            editTools.addView(undo);
            editTools.addView(redo);
            var badge = text(dirty() ? "편집 중" : "저장됨", SMALL, dirty() ? PRIMARY : MUTED);
            badge.setPadding(dp(6),0,0,0);
            editTools.addView(badge, weight());
            var save = action("저장", R.drawable.ic_check, true, this::saveDraft);
            save.setEnabled(dirty() && editable);
            editTools.addView(save);
            if (dirty() || history.canUndo() || history.canRedo())
                page.addView(editTools, 1, new LinearLayout.LayoutParams(-1, dp(54)));
            editorActions(frame, width, allowEdits);
        }
        return page;
    }

    private void editorActions(GlassStage frame, int width, boolean editable) {
        var tools = new GlassStage.Surface(frame);
        tools.opaque(solidControls());
        tools.setPadding(dp(6), dp(6), dp(6), dp(6));
        boolean empty = steps.isEmpty();
        boolean runnable = !empty && !dirty() && automation.shortcutEnabled(selectedId);
        boolean narrow = width < 352 || getResources().getConfiguration().fontScale > 1.2f;
        if (editable) {
            if (narrow && !empty)
                tools.addView(iconButton(R.drawable.ic_add, "동작 추가", v -> addMenu(steps.size())));
            else tools.addView(action("동작 추가", R.drawable.ic_add, empty, () -> addMenu(steps.size())));
        }
        if (!empty) {
            if (editable) tools.addView(new View(this), dp(4), 1);
            if (runnable) {
                tools.addView(iconButton(R.drawable.ic_visibility, "미리보기", v -> evaluate(false)));
                tools.addView(new View(this), dp(4), 1);
                tools.addView(action("실행", R.drawable.ic_play_arrow, true, this::execute));
            } else tools.addView(action("미리보기", R.drawable.ic_visibility, true, () -> evaluate(false)));
        }
        if (tools.getChildCount() == 0) return;
        // Match the button's visible surface to the 48dp touch target inside the 6dp shell.
        for (int i = 0; i < tools.getChildCount(); i++) {
            if (tools.getChildAt(i) instanceof MaterialButton button) {
                button.setInsetTop(0);
                button.setInsetBottom(0);
                button.setMinimumHeight(dp(48));
            }
        }
        var pos = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        pos.setMargins(dp(8), 0, dp(8), dp(12));
        frame.addView(tools, pos);
    }

    private boolean grid() { return automation.preferences.getBoolean("grid", true); }

    private static final int STARS = LibraryActions.FAVORITES;
    private CollectionsStore collections;
    private String groupFilter;
    private boolean listTab() { return tab == 1 || tab == STARS; }

    private void filterGroup(String id) {
        if (dirty()) { leave(() -> filterGroup(id)); return; }
        groupFilter = id;
        libraryScroll = null;
        libraryY = 0;
        showAll();
    }

    private void groupBar(LinearLayout body) {
        var line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        var scroller = new android.widget.HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        var chips = row();
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.addView(filterChip("전체", null));
        for (var group : collections.all()) chips.addView(filterChip(group.name(), group.id()));
        scroller.addView(chips);
        line.addView(scroller, weight());
        line.addView(iconButton(R.drawable.ic_create_new_folder, "그룹 관리", v -> groupManager()));
        body.addView(line);
        scroller.post(() -> {
            for (int i = 0; i < chips.getChildCount(); i++) {
                var child = (com.google.android.material.chip.Chip) chips.getChildAt(i);
                if (child.isChecked()) scroller.scrollTo(Math.max(0, child.getRight() - scroller.getWidth()), 0);
            }
        });
    }

    private View filterChip(String title, String id) {
        var chip = new com.google.android.material.chip.Chip(this);
        chip.setText(title);
        chip.setCheckable(true);
        chip.setChecked(java.util.Objects.equals(groupFilter, id));
        chip.setEnsureMinTouchTargetSize(true);
        chip.setMaxWidth(dp(200));
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setOnClickListener(v -> filterGroup(id));
        var size = new LinearLayout.LayoutParams(-2, -2);
        size.setMarginEnd(dp(8));
        chip.setLayoutParams(size);
        return chip;
    }

    private void groupManager() {
        var dialog = new BottomSheetDialog(this);
        var page = listColumn();
        page.setPadding(dp(16), dp(20), dp(16), dp(32));
        page.addView(text("그룹 관리", TextAppearance_Material3_TitleLarge, INK));
        page.addView(item(R.drawable.ic_create_new_folder, "새 그룹", "단축어 여러 개를 선택해 묶기", () -> {
            dialog.dismiss(); editGroup(null, null);
        }, arrow()));
        for (var group : collections.all()) {
            var edit = iconButton(R.drawable.ic_edit, group.name() + " 편집", v -> {
                dialog.dismiss(); editGroup(group, null);
            });
            page.addView(item(R.drawable.ic_folder, group.name(), "단축어 " + group.members().size() + "개", () -> {
                dialog.dismiss(); filterGroup(group.id());
            }, edit));
        }
        var frame = new ScrollView(this);
        frame.addView(page);
        dialog.setContentView(frame);
        dialog.show();
    }

    private String displayName(ShortcutStore.Shortcut shortcut) {
        long count = library.stream().filter(s -> s.title().equals(shortcut.title())).count();
        if (count < 2 || shortcut == pendingNew) return shortcut.title();
        return shortcut.title() + " · " + (library.indexOf(shortcut) + 1);
    }

    private void editGroup(CollectionsStore.Group group, String include) {
        var form = column(8);
        form.setPadding(dp(20), dp(12), dp(20), dp(16));
        var name = field(form, "그룹 이름", group == null ? "" : group.name(), List.of());
        section(form, "단축어 선택");
        var members = new java.util.HashSet<String>();
        if (group != null) members.addAll(group.members());
        if (include != null) members.add(include);
        for (var shortcut : library) {
            var check = new com.google.android.material.checkbox.MaterialCheckBox(this);
            check.setMinimumHeight(dp(48));
            check.setText(displayName(shortcut));
            check.setChecked(members.contains(shortcut.id()));
            check.setOnCheckedChangeListener((button, checked) -> {
                if (checked) members.add(shortcut.id()); else members.remove(shortcut.id());
            });
            form.addView(check);
        }
        var scroll = new ScrollView(this);
        scroll.addView(form);
        var builder = new MaterialAlertDialogBuilder(this).setTitle(group == null ? "새 그룹" : "그룹 편집")
                .setView(scroll).setNegativeButton("취소", null).setPositiveButton("저장", null);
        if (group != null) builder.setNeutralButton("그룹 삭제", (d, which) -> {
            new MaterialAlertDialogBuilder(this).setTitle("그룹을 휴지통으로 옮길까요?")
                    .setMessage("그룹 안의 단축어와 자동화는 그대로 남습니다.\n" + retentionHint())
                    .setNegativeButton("취소", null).setPositiveButton("휴지통으로 이동", (confirm, button) ->
                        mutate(() -> trash.removeGroup(group), keys -> {
                            collections = new CollectionsStore(this);
                            if (group.id().equals(groupFilter)) groupFilter = null;
                            movedToTrash("그룹",keys);
                        },this::toast)).show();
        });
        var dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                var saved = collections.save(group, name.getText().toString().trim(), members);
                dialog.dismiss();
                if (tab == 1 && selectedId == null) filterGroup(saved.id()); else refresh(false);
            } catch (IllegalArgumentException error) { name.setError(error.getMessage()); }
        }));
        dialog.show();
    }

    private void manageMembership(ShortcutStore.Shortcut shortcut) {
        var groups = collections.all();
        if (groups.isEmpty()) { editGroup(null, shortcut.id()); return; }
        boolean[] chosen = new boolean[groups.size()];
        for (int i = 0; i < chosen.length; i++) chosen[i] = groups.get(i).members().contains(shortcut.id());
        new MaterialAlertDialogBuilder(this).setTitle("그룹에 추가")
                .setMultiChoiceItems(groups.stream().map(CollectionsStore.Group::name).toArray(String[]::new),
                        chosen, (dialog, i, value) -> chosen[i] = value)
                .setNeutralButton("새 그룹", (dialog, i) -> editGroup(null, shortcut.id()))
                .setNegativeButton("취소", null).setPositiveButton("저장", (dialog, i) -> {
                    var ids = new java.util.HashSet<String>();
                    for (int pos = 0; pos < chosen.length; pos++) if (chosen[pos]) ids.add(groups.get(pos).id());
                    collections.membership(shortcut.id(), ids);
                    refresh(false);
                }).show();
    }

    private void favorite(ShortcutStore.Shortcut shortcut) {
        String id = shortcut.id();
        collections.star(id, !collections.starred(id));
        if (tab == STARS && id.equals(selectedId) && !collections.starred(id)) showAll();
        else refresh(false);
    }

    private MaterialButton star(ShortcutStore.Shortcut shortcut, int ink) {
        boolean on = collections.starred(shortcut.id());
        var button = iconButton(on ? R.drawable.ic_star_active : R.drawable.ic_star,
                displayName(shortcut) + (on ? " 즐겨찾기 해제" : " 즐겨찾기 추가"), v -> favorite(shortcut));
        button.setIconTint(ColorStateList.valueOf(ink));
        return button;
    }

    private MaterialSwitch shortcutSwitch(ShortcutStore.Shortcut shortcut, boolean enabled) {
        var control = new MaterialSwitch(this);
        control.setMinimumHeight(dp(48));
        control.setContentDescription(displayName(shortcut) + " 단축어 사용");
        control.setChecked(enabled);
        control.setEnabled(!busy);
        control.setOnCheckedChangeListener((button, proposed) -> {
            if (busy || proposed == enabled) return;
            String id = shortcut.id();
            boolean automated = automation.active(id) || watcher.enabled(id);
            run(() -> {
                automation.setShortcutEnabled(id, proposed);
                return null;
            }, ignored -> {
                if (automated) toast(proposed ? "저장된 자동화를 다시 사용해요." : "단축어와 연결된 자동화를 일시 중지했어요.");
            }, this::toast);
        });
        return control;
    }

    private MaterialSwitch scheduleSwitch(ShortcutStore.Shortcut shortcut, AutomationRule r) {
        boolean enabled = isOn(r);
        var control = new MaterialSwitch(this);
        control.setChecked(enabled);
        control.setMinimumHeight(dp(48));
        control.setEnabled(!busy && (enabled || automation.shortcutEnabled(shortcut.id())));
        control.setContentDescription(displayName(shortcut) + " 자동 실행");
        control.setOnCheckedChangeListener((button, proposed) -> {
            if (proposed == enabled || busy) return;
            control.setChecked(enabled);
            if (dirty() && shortcut.id().equals(selectedId)) {
                info("저장이 필요해요","편집한 동작을 저장한 후 자동 실행을 설정하세요.");
                return;
            }
            if (r.app()) { toggleWatch(shortcut, r); return; }
            if (enabled) {
                run(() -> { automation.disable(r.id()); return null; }, ok -> {}, this::toast);
            } else if (shortcut.steps().isEmpty()) {
                toast("동작을 추가한 후 자동 실행을 켤 수 있어요.");
                open(shortcut);
            } else confirmEnable(shortcut, r);
        });
        return control;
    }

    private final LinkedHashSet<String> picked = new LinkedHashSet<>();

    private boolean selecting() { return !picked.isEmpty(); }

    private List<ShortcutStore.Shortcut> visibleShortcuts() {
        var group = collections.find(groupFilter);
        var visible = new ArrayList<ShortcutStore.Shortcut>();
        for (var shortcut : library) {
            if (tab == STARS ? collections.starred(shortcut.id()) : group == null || group.members().contains(shortcut.id()))
                visible.add(shortcut);
        }
        return visible;
    }

    private List<ShortcutStore.Shortcut> selectedCards() {
        var cards = new ArrayList<ShortcutStore.Shortcut>();
        for (var s : library) if (picked.contains(s.id())) cards.add(s);
        return cards;
    }

    private void selectCard(String id) {
        if (busy || settings.top() != null) return;
        if (dirty()) { toast("편집 중인 단축어를 먼저 저장하거나 닫아 주세요."); return; }
        if (selectedId != null) {
            selectedId = null;
            steps = List.of();
            returnTab = 0;

            editorResult = "";
        }
        if (!picked.add(id)) picked.remove(id);
        refresh(false);
    }

    private void endSelection() {
        picked.clear();
        refresh(false);
    }

    private void selectionActions(GlassStage frame, int width) {
        var tools = new GlassStage.Surface(frame);
        tools.opaque(solidControls());
        tools.setPadding(dp(6),dp(6),dp(6),dp(6));
        String[] labels = {"이동", "복제", "삭제"};
        int[] icons = {R.drawable.ic_folder, R.drawable.ic_content_copy, R.drawable.ic_delete};
        Runnable[] commands = {this::moveCards, this::duplicateCards, () -> confirmDeleteCards(selectedCards())};
        boolean iconsOnly = width < 315 || getResources().getConfiguration().fontScale > 1.35f;
        for (int i=0; i<labels.length; i++) {
            if (i>0) tools.addView(new View(this),dp(6),1);
            var button = action(iconsOnly ? "" : labels[i],icons[i],false,commands[i]);
            button.setContentDescription(labels[i]);
            button.setInsetTop(0);
            button.setInsetBottom(0);
            button.setMinimumHeight(dp(48));
            button.setIconPadding(iconsOnly ? 0 : dp(6));
            button.setIconSize(dp(20));
            button.setPaddingRelative(dp(8),dp(6),dp(8),dp(6));
            if (i == 2) {
                button.setBackgroundTintList(ColorStateList.valueOf(color(com.google.android.material.R.attr.colorErrorContainer)));
                int tint = color(com.google.android.material.R.attr.colorOnErrorContainer);
                button.setTextColor(tint);
                button.setIconTint(ColorStateList.valueOf(tint));
            }
            tools.addView(button, weight());
        }
        var params = new FrameLayout.LayoutParams(dp(Math.min(350,width-24)),-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = dp(12);
        frame.addView(tools,params);
    }

    private void moveCards() {
        var form = listColumn();
        var list = visibleShortcuts();
        var selected = java.util.Set.copyOf(selectedCards());
        if (selected.isEmpty()) return;
        if (list.size() > selected.size()) {
            section(form, "순서 변경");
            var positions = new ArrayList<String>();
            positions.add("맨 앞");
            for (var s : list) if (!selected.contains(s)) positions.add(displayName(s) + " 다음");
            var position = choices(form, "이동할 위치",positions,0);
            form.addView(action("여기로 이동", R.drawable.ic_swap_horiz, false, () -> {
                var before = List.copyOf(library);
                var order = LibraryActions.move(before, list, selected, (int)position.getTag());
                if (!persist(order)) return;
                settings.pop();
                endSelection();
                undoBar("단축어 순서를 변경했어요", () -> {
                    if (library.equals(order)) persist(before);
                    else toast("목록이 변경되어 되돌릴 수 없어요.");
                });
            }));
        }
        section(form, "그룹으로 이동");
        form.addView(text("선택한 단축어를 기존 그룹에서 빼고 새 그룹으로 옮겨요. 즐겨찾기는 유지돼요.",BODY,MUTED));
        for (var g : collections.all())
            form.addView(item(R.drawable.ic_folder,g.name(),"", () -> moveGroup(g.id()),null));
        form.addView(item(R.drawable.ic_create_new_folder,"새 그룹으로 이동","", () -> {
            var fields = formColumn();
            var name = field(fields, "그룹 이름","",List.of());
            settingsPage("새 그룹",fields,"이동", () -> {
                try { moveGroup(collections.save(null,name.getText().toString().trim(),java.util.Set.of()).id()); }
                catch (IllegalArgumentException issue) { name.setError(issue.getMessage()); }
            });
        },arrow()));
        if (!collections.all().isEmpty())
            form.addView(item(R.drawable.ic_folder_open,"그룹에서 빼기","", () -> moveGroup(null), null));
        settingsPage(picked.size() + "개 이동",form);
    }

    private void moveGroup(String destination) {
        var previous = new java.util.HashMap<String,java.util.Set<String>>();
        for (String id : picked) {
            previous.put(id,collections.groupsOf(id));
            collections.membership(id,destination == null ? java.util.Set.of() : java.util.Set.of(destination));
        }
        settings.popTo(0);
        endSelection();
        undoBar("단축어 " + previous.size() + "개를 이동했어요", () -> {
            for (var s : library) if (previous.containsKey(s.id())) collections.membership(s.id(), previous.get(s.id()));
            refresh(false);
        });
    }

    private void duplicateCards() {
        if (busy || !selecting()) return;
        var names = new java.util.HashSet<String>();
        for (var s : library) names.add(s.title());
        var changed = new ArrayList<ShortcutStore.Shortcut>();
        var copies = new java.util.LinkedHashMap<String,String>();
        var edit = automation.preferences.edit();
        var access = Automations.access(automation.preferences);
        for (var s : library) {
            changed.add(s);
            if (!picked.contains(s.id())) continue;
            String title = LibraryActions.copyTitle(s.title(),names);
            names.add(title);
            String id = java.util.UUID.randomUUID().toString();
            copies.put(id,s.id());
            changed.add(new ShortcutStore.Shortcut(id,title,s.steps()));
            edit.putInt("icon/" + id,ShortcutIcon.index(automation.preferences,s));
            edit.putInt("tone/" + id,ShortcutIcon.tone(automation.preferences,s));
            edit.putInt("panels/" + id,automation.preferences.getInt("panels/" + s.id(),5));
            access = access.withEnabled(id,access.allows(s.id()));
        }
        if (!persist(changed)) return;
        edit.putStringSet(ShortcutAccess.KEY,access.paused()).apply();
        copies.forEach((id,original) -> {
            collections.star(id,collections.starred(original));
            collections.membership(id,collections.groupsOf(original));
        });
        endSelection();
        toast("단축어 " + copies.size() + "개를 복제했어요. 자동화와 타일은 복제하지 않아요.");
    }

    private void showLibrary(LinearLayout body, boolean grid) {
        if (!selecting()) {
            if (tab == 1 && selectedId == null) holdRow(body);
            if (tab == 1 && !collections.all().isEmpty()) groupBar(body);
        }
        var group = collections.find(groupFilter);
        var shown = visibleShortcuts();
        if (shown.isEmpty()) {
            if (tab == STARS) {
                body.addView(empty("즐겨찾기가 비어 있어요", "단축어에서 별표를 눌러 여기에 모아 보세요."));
                body.addView(action("모든 단축어 보기", R.drawable.ic_widgets, true, () -> navigate(1)));
            }
            else if (group != null) body.addView(item(R.drawable.ic_folder_open, group.name(),
                    "이 그룹에 단축어 추가", () -> editGroup(group, null), arrow()));
            else body.addView(empty("저장한 단축어가 없어요", "새 단축어에서 첫 동작을 추가해 보세요."));
        }
        if (selectedId == null && !editorResult.isBlank()) body.addView(text(editorResult, BODY, ERROR));
        LinearLayout line = null;
        int index = 0;
        for (var shortcut : shown) {
            boolean enabled = automation.shortcutEnabled(shortcut.id());
            int tone = ShortcutIcon.tone(automation.preferences,shortcut);
            int icon = ShortcutIcon.drawable(automation.preferences, shortcut);
            int plate = tone == 1 ? PRIMARY_BOX : tone == 2 ? TERTIARY_BOX : SECONDARY_BOX;
            int glyph = tone == 1 ? ON_CONTAINER : tone == 2 ? ON_TERTIARY_BOX : ON_SECONDARY_BOX;
            int fill = androidx.core.graphics.ColorUtils.blendARGB(SURFACE, plate, enabled ? .17f : .04f);
            int ink = enabled ? INK : MUTED;
            int hint = MUTED;
            String sub = "동작 " + shortcut.steps().size() + "개";
            var linked = automation.rules.linked(shortcut.id());
            boolean on = linked.stream().anyMatch(this::isOn);
            String status = LibraryActions.automationLabel(!linked.isEmpty(), on, enabled);
            String usage = enabled ? "사용 중" : "꺼짐";
            boolean choosing = selecting();
            boolean checked = picked.contains(shortcut.id());
            boolean canRun = !busy && enabled && !shortcut.steps().isEmpty() && !dirty();
            var play = iconButton(R.drawable.ic_shortcut_run, displayName(shortcut) + " 실행", v -> runCard(shortcut));
            play.setIconSize(dp(22));
            play.setEnabled(canRun);
            play.setIconTint(ColorStateList.valueOf(canRun ? PRIMARY : androidx.core.graphics.ColorUtils.setAlphaComponent(MUTED,95)));
            Runnable tap = choosing ? () -> selectCard(shortcut.id()) : () -> open(shortcut);
            var selection = symbol(checked ? R.drawable.ic_check_circle : R.drawable.ic_add, checked ? PRIMARY : MUTED, 26);
            if (!grid) {
                var controls = row();
                controls.setGravity(Gravity.CENTER_VERTICAL);
                if (choosing) {
                    controls.setPadding(dp(10),0,dp(12),0);
                    controls.addView(selection);
                } else {
                    controls.addView(shortcutSwitch(shortcut, enabled));
                    controls.addView(play);
                }
                var item = item(0, shortcut.title(), sub + " · " + usage + (status.isEmpty() ? "" : "\n" + status), tap, controls);
                item.setPadding(dp(4), dp(10), dp(2), dp(10));
                var labels = (LinearLayout) item.getChildAt(0);
                ((TextView) labels.getChildAt(0)).setTextColor(ink);
                ((TextView) labels.getChildAt(1)).setTextColor(hint);
                labels.setPadding(dp(8),0,dp(4),0);
                var leading = column(0);
                leading.setGravity(Gravity.CENTER);
                leading.addView(iconPlate(icon, glyph, plate));
                if (!choosing) {
                    var favorite = star(shortcut, ink);
                    favorite.setIconSize(dp(22));
                    leading.addView(favorite);
                }
                item.addView(leading, 0);
                libraryCell(item, shortcut.id(), fill);
                body.addView(item);
            } else {
                if (index % 2 == 0) {
                    line = row();
                    body.addView(line, new LinearLayout.LayoutParams(-1, -2));
                } else line.addView(new View(this), dp(12), 1);
                LinearLayout tile = column(2);
                tile.setPadding(dp(12), dp(8), 0, dp(10));
                LinearLayout head = row();
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.addView(iconPlate(icon, glyph, plate));
                head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
                if (choosing) {
                    head.setPadding(0,0,dp(14),0);
                    head.addView(selection);
                } else {
                    head.addView(cardAction(star(shortcut, ink), 1));
                    head.addView(cardAction(play, 8));
                }
                tile.addView(head, new LinearLayout.LayoutParams(-1, dp(48)));
                TextView title = text(shortcut.title(), TITLE, ink);
                title.setPadding(dp(2), dp(6), dp(12), 0);
                if (android.os.Build.VERSION.SDK_INT >= 33)
                    title.setLineBreakWordStyle(android.graphics.text.LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE);
                title.setMaxLines(2);
                title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                title.setGravity(Gravity.BOTTOM);
                tile.addView(title);
                var summary = text(sub, TextAppearance_Material3_BodySmall, hint);
                summary.setPadding(dp(2), 0, dp(4), 0);
                tile.addView(summary);
                var footer = row();
                footer.setGravity(Gravity.CENTER_VERTICAL);
                footer.setPadding(dp(2), 0, dp(10), 0);
                footer.setMinimumHeight(dp(48));
                var labels = column(1);
                labels.addView(text(usage, TextAppearance_Material3_LabelMedium_Emphasized, hint));
                if (!status.isEmpty()) labels.addView(text(status, TextAppearance_Material3_LabelMedium_Emphasized, on && enabled ? PRIMARY : MUTED));
                footer.addView(labels, weight());
                if (!choosing) footer.addView(shortcutSwitch(shortcut, enabled));
                tile.addView(footer);
                tile.setOnClickListener(v -> tap.run());
                libraryCell(tile, shortcut.id(), fill);
                // A weighted child cannot fill the unmeasured height of a row inside ScrollView.
                line.addView(tile, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                if (index % 2 == 0 && index == shown.size() - 1) {
                    line.addView(new View(this), dp(12), 1);
                    line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
                }
            }
            index++;
        }
    }

    // Keep the full 48dp targets distinct while grouping the glyphs at the trailing edge.
    private MaterialButton cardAction(MaterialButton button, int inset) {
        button.setIconSize(dp(22));
        button.setIconPadding(0);
        button.setIconGravity(MaterialButton.ICON_GRAVITY_END);
        button.setPaddingRelative(0, 0, dp(inset), 0);
        return button;
    }

    private void shortcutMenu(View anchor, ShortcutStore.Shortcut shortcut) {
        PopupMenu menu = new PopupMenu(this, anchor);
        var current = shortcut.id().equals(selectedId) ? draft() : shortcut;
        var linked = automation.rules.linked(shortcut.id());
        var access = ShortcutOptions.access(current.steps(), linked.stream().anyMatch(r -> r.app() || r.smart()), LocalSim.available(this));
        if (!access.isEmpty()) option(menu, "필요한 권한", R.drawable.ic_security, () -> shortcutAccess(access));
        if (shortcut == pendingNew) { menu.show(); return; }
        if (linked.isEmpty()) option(menu, "자동화 추가", R.drawable.ic_schedule, () -> configure(shortcut, null));
        else option(menu, "자동화 제거", R.drawable.ic_delete, () -> removeAutomation(linked));
        option(menu, "알림 설정", R.drawable.ic_notifications, () -> notificationOptions(shortcut));
        var panels = ShortcutOptions.panels(current.steps(), !linked.isEmpty(), Tiles.eligible(current));
        if (!panels.isEmpty()) option(menu, "상단 메뉴 편집", R.drawable.ic_tune, () -> panelOptions(shortcut, panels));
        boolean favorite = collections.starred(shortcut.id());
        option(menu, favorite ? "즐겨찾기 해제" : "즐겨찾기 추가",
                favorite ? R.drawable.ic_star_active : R.drawable.ic_star, () -> favorite(shortcut));
        option(menu, "그룹에 추가", R.drawable.ic_folder, () -> manageMembership(shortcut));
        if (HomePolicy.eligible(shortcut.steps()))
            option(menu, "홈 화면에 추가", R.drawable.ic_home, () -> pinDialog(shortcut));
        option(menu, "삭제", R.drawable.ic_delete, () -> confirmDelete(shortcut));
        menu.show();
    }

    private void panelOptions(ShortcutStore.Shortcut s, List<ShortcutOptions.Panel> panels) {
        int flags = automation.preferences.getInt("panels/" + s.id(), 5);
        var form = listColumn();
        var controls = new ArrayList<MaterialSwitch>();
        for (var panel : panels) {
            var toggle = new MaterialSwitch(this);
            toggle.setChecked((flags & panel.bit) != 0);
            toggle.setContentDescription(panel.title);
            toggle.setMinimumHeight(dp(48));
            controls.add(toggle);
            form.addView(item(0, panel.title, "", toggle::toggle, toggle));
        }
        settingsPage("상단 메뉴 편집", form, "저장", () -> {
            int mask = flags;
            for (int n = 0; n < panels.size(); n++) {
                int bit = panels.get(n).bit;
                mask = controls.get(n).isChecked() ? mask | bit : mask & ~bit;
            }
            automation.preferences.edit().putInt("panels/" + s.id(),mask).apply();
            settings.pop();
            refresh(false);
        });
    }

    private void shortcutAccess(java.util.Set<Access> access) {
        var body = listColumn();
        for (var type : access) {
            switch (type) {
                case NOTIFICATIONS -> body.addView(item(R.drawable.ic_notifications, "알림",
                        "백그라운드 작업 안내", this::notificationSettings, arrow()));
                case APP_USAGE -> body.addView(item(R.drawable.ic_touch_app, "사용정보 접근",
                        SmartMonitor.allowed(this) ? "허용됨" : "앱 실행 또는 모바일 데이터 감지에 필요",
                        this::usageSettings, arrow()));
                case SYSTEM_WRITE -> body.addView(item(R.drawable.ic_security, "시스템 설정 쓰기",
                        DeviceControls.granted(this) ? "허용됨" : "WRITE_SECURE_SETTINGS 권한 필요", null, null));
                case STATISTICS -> body.addView(item(R.drawable.ic_info, "시스템 통계 읽기",
                        LocalSim.granted(this) ? "허용됨" : "DUMP 권한 필요", null, null));
                case CALL_LOG, SENT_SMS -> {
                    boolean calls = type==Access.CALL_LOG;
                    boolean granted = UsageTotals.granted(this,calls);
                    String title = calls ? "통화 기록 및 전화" : "SMS 읽기";
                    body.addView(item(R.drawable.ic_security,title, granted ? "허용됨" : "기기 발신 합계 계산 · 설치 방식에 따라 제한",
                            () -> new MaterialAlertDialogBuilder(this).setTitle(title)
                                    .setMessage("선택한 기간의 SIM별 발신량만 기기에서 합산해요. 전화번호, 문자 내용은 읽지 않아요. 권한이 제한되면 이 기능은 보류돼요.")
                                    .setNegativeButton("닫기",null).setNeutralButton("앱 정보",(dialog,which) -> appDetails())
                                    .setPositiveButton("권한 요청",(dialog,which) -> requestPermissions(UsageTotals.permissions(calls),84)).show(),arrow()));
                }
                case SHIZUKU -> {
                    boolean connected = ShizukuClient.authorized();
                    body.addView(item(R.drawable.ic_security, "Shizuku", connected ? "연결됨" : "연결하기",
                            connected ? null : this::connectShizuku,
                            connected ? symbol(R.drawable.ic_check_circle,PRIMARY,24) : arrow()));
                }
                case NEXT -> body.addView(item(R.drawable.ic_security, "Shizuku-Next 연동",
                        NextLink.configured(this) ? "인증 토큰 변경 또는 해제" : "인증 토큰 등록",
                        this::nextToken, arrow()));
            }
        }
        settingsPage("필요한 권한", body);
    }

    private void appDetails() {
        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", getPackageName(), null)));
    }

    private void notificationSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
        } catch (android.content.ActivityNotFoundException ignored) { appDetails(); }
    }

    private View appearanceToggle(int icon, String title, String key, boolean initial) {
        var toggle = new MaterialSwitch(this);
        toggle.setMinimumHeight(dp(48));
        toggle.setContentDescription(title);
        toggle.setEnabled(!busy);
        toggle.setChecked(automation.preferences.getBoolean(key, initial));
        toggle.setOnCheckedChangeListener((v, enabled) -> {
            automation.preferences.edit().putBoolean(key, enabled).apply();
            if (SYSTEM_PALETTE.equals(key)) recreate(); else refresh(false);
        });
        return item(icon, title, "", toggle::toggle, toggle);
    }

    private void channelSettings(String id) {
        AutomationNotifications.register(this);
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, id));
        } catch (android.content.ActivityNotFoundException unsupported) { notificationSettings(); }
    }

    private View notificationToggle(String key, String title, String note, String id) {
        boolean global = id == null;
        boolean runs = AutomationNotifications.SHOW.equals(key);
        String pref = global ? key : key + "/" + id;
        var toggle = new MaterialSwitch(this);
        toggle.setMinimumHeight(dp(48));
        toggle.setContentDescription(title);
        toggle.setChecked(automation.preferences.getBoolean(pref, !global || !runs));
        if (!global && !automation.preferences.getBoolean(key, !runs))
            note = "전체 설정에서 꺼짐 · 다시 켜면 이 선택을 적용해요.";
        toggle.setOnClickListener(v -> {
            if (global && runs && toggle.isChecked()) {
                if (!requireNotification()) { toggle.setChecked(false); return; }
                AutomationNotifications.register(this);
                if (!AutomationNotifications.allowed(this, AutomationNotifications.RUNS)) {
                    toggle.setChecked(false);
                    toast("Android에서 자동화 실행 알림을 허용한 뒤 다시 켜세요.");
                    channelSettings(AutomationNotifications.RUNS);
                    return;
                }
            }
            automation.preferences.edit().putBoolean(pref, toggle.isChecked()).apply();
        });
        return item(runs ? R.drawable.ic_notifications : R.drawable.ic_bolt, title, note, toggle::performClick, toggle);
    }

    private void notificationOptions(ShortcutStore.Shortcut shortcut) {
        var form = formColumn();
        String id = shortcut == null ? null : shortcut.id();
        section(form, id == null ? "모든 단축어" : displayName(shortcut));
        form.addView(group(
                notificationToggle(AutomationNotifications.SHOW, "자동화 실행 알림",
                        "자동화가 실행되면 단축어 이름을 알려요. 수동 실행과 조건 대기는 제외해요.", id),
                notificationToggle(AutomationNotifications.PIN, "상시 알림 고정",
                        "앱 실행과 스마트 감지가 함께 사용하는 알림이에요. 하나라도 고정하면 유지돼요.", id)));
        if (id == null) {
            form.addView(text("전체 설정을 끄면 단축어별 선택은 유지하면서 일괄 해제해요.", BODY, MUTED));
            section(form, "Android 알림 설정");
            form.addView(group(
                    item(R.drawable.ic_notifications, "자동화 감지 상태", "상시 알림을 숨기려면 이 항목을 끄세요. 설정 복원 안내는 별도로 유지돼요.",
                            () -> channelSettings(AutomationNotifications.WATCH), symbol(R.drawable.ic_open_in_new, MUTED, 22)),
                    item(R.drawable.ic_notifications, "실행 알림 소리 및 팝업", "", () -> channelSettings(AutomationNotifications.RUNS),
                            symbol(R.drawable.ic_open_in_new, MUTED, 22)),
                    item(R.drawable.ic_settings, "앱 알림 관리", "", this::notificationSettings,
                            symbol(R.drawable.ic_open_in_new, MUTED, 22))));
        } else {
            form.addView(text("이 단축어에 연결된 자동화에만 적용돼요. 전체 허용은 설정 → 알림에서 변경하세요.", BODY, MUTED));
        }
        settingsPage("알림 설정", form);
    }

    private static final List<String> UPDATE_MODES = List.of("직접 확인","새 버전 알림","자동 설치");
    private Runnable updateStatus;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener updateListener =
            (p,key) -> { if (updateStatus!=null) updateStatus.run(); };

    boolean confirmUpdate(Intent confirmation) {
        if (!windowActive || isFinishing() || isDestroyed()) return false;
        try { startActivity(confirmation); return true; }
        catch (RuntimeException unsupported) { return false; }
    }
    private void installPermission() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.fromParts("package", getPackageName(), null)));
        } catch (android.content.ActivityNotFoundException e) { appDetails(); }
    }

    private void updates() {
        var form = formColumn();
        var status = text("",BODY,MUTED);
        var version = UpdateJob.installed(this);
        form.addView(item(R.drawable.ic_rocket_launch,"AutoFlow "+version,"GitHub Releases · "+UpdatePolicy.REPO,null,null));
        form.addView(status);
        var check = action("지금 확인",R.drawable.ic_check,true,() -> {});
        form.addView(check);
        var waiting = action("대기 중인 설치 취소",R.drawable.ic_close,false,() -> {
            try { UpdateJob.cancel(this); } catch (RuntimeException e) { toast("Android에서 설치 상태를 확인하세요."); }
        });
        form.addView(waiting);
        section(form,"업데이트 설정");
        var mode = choices(form,"확인 및 설치 방식",UPDATE_MODES,UpdateJob.mode(this));
        var beta = kitOption(form,"베타 버전 포함",UpdateJob.beta(this));
        form.addView(text("자동 확인은 배터리가 부족하지 않고 데이터 요금이 부과되지 않는 네트워크에서 약 12시간마다 실행돼요. 자동 설치를 켜면 앱을 사용하지 않을 때 설치를 시도해요. Android에서 승인이 필요하면 알림으로 알려드려요.",BODY,MUTED));
        var permissions = listColumn();
        form.addView(permissions);
        form.addView(text("설정은 저장 후 반영돼요. 확인할 때는 GitHub에 접속하며 단축어, 앱 목록, 회선 정보는 보내지 않아요. 설치 전에 패키지와 서명, 버전, SHA-256을 확인해요.",BODY,MUTED));
        boolean[] working = {false};
        updateStatus = () -> {
            if (working[0]) return;
            boolean pending = UpdateJob.pending(this);
            status.setText(UpdateJob.status(this));
            check.setText(pending ? "설치 승인 계속하기" : "지금 확인");
            waiting.setVisibility(pending ? View.VISIBLE : View.GONE);
            permissions.removeAllViews();
            permissions.addView(item(R.drawable.ic_security,"이 출처의 앱 설치",UpdateJob.trustedInstaller(this) ?
                    "허용됨" : "앱 안에서 업데이트할 때 필요",this::installPermission,arrow()));
            permissions.addView(item(R.drawable.ic_notifications,"업데이트 알림",AutomationNotifications.allowed(this,UpdateJob.CHANNEL) ?
                    "허용됨" : "백그라운드 확인 시 필요",() -> {
                UpdateJob.channel(this);
                if (android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        !=android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},85);
                else channelSettings(UpdateJob.CHANNEL);
            },arrow()));
        };
        updateStatus.run();
        Runnable sync = updateStatus;
        Runnable ready = () -> {
            working[0]=false;
            check.setEnabled(true);
            sync.run();
        };
        Consumer<UpdatePolicy.Release> install = release -> {
            if (!UpdateJob.trustedInstaller(this)) {
                new MaterialAlertDialogBuilder(this).setTitle("앱 설치 허용이 필요해요")
                        .setMessage("AutoFlow에 이 출처의 앱 설치를 허용한 뒤 ‘지금 확인’을 다시 누르세요.")
                        .setNegativeButton("취소",null).setPositiveButton("설정 열기",(d,w) -> installPermission()).show();
                return;
            }
            working[0]=true;
            check.setEnabled(false);
            status.setText("업데이트를 받아 서명을 확인하고 있어요…");
            UpdateJob.IO.execute(() -> {
                try { UpdateJob.install(getApplicationContext(),release,false); }
                catch (Exception e) {
                    UpdateJob.status(this,e instanceof IllegalStateException && e.getMessage()!=null ?
                            e.getMessage() : "네트워크 또는 설치 파일을 확인하지 못해 중단했어요.");
                }
                runOnUiThread(() -> { if (!isDestroyed()) ready.run(); });
            });
        };
        check.setOnClickListener(v -> {
            if (UpdateJob.pending(this)) {
                if (UpdateJob.confirmation==null || !confirmUpdate(UpdateJob.confirmation))
                    toast("설치 알림을 확인하거나 대기 중인 설치를 취소하고 다시 시도하세요.");
                return;
            }
            if ((int)mode.getTag()!=UpdateJob.mode(this) || beta.isChecked()!=UpdateJob.beta(this)) {
                toast("변경한 업데이트 설정을 먼저 저장하세요."); return;
            }
            working[0]=true;
            check.setEnabled(false);
            status.setText("새 버전을 확인하고 있어요…");
            int depth=settings.depth();
            var current=settings.top();
            UpdateJob.IO.execute(() -> {
                try {
                    var release=UpdateJob.check(getApplicationContext());
                    runOnUiThread(() -> {
                        if (isDestroyed() || isFinishing()) return;
                        ready.run();
                        if (release==null || !windowActive || settings.depth()!=depth || settings.top()!=current) return;
                        new MaterialAlertDialogBuilder(this).setTitle("AutoFlow "+release.label())
                                .setMessage("현재 "+version+" · "+String.format(Locale.ROOT,"%.1f MB",release.bytes()/1000000.0)+
                                        "\n설치하면 앱이 다시 시작돼요. 기존 단축어와 설정은 유지돼요.")
                                .setNegativeButton("나중에",null).setPositiveButton("업데이트",(d,w) -> install.accept(release)).show();
                    });
                } catch (Exception e) {
                    UpdateJob.status(this,"GitHub 릴리스를 확인하지 못했어요. 잠시 후 다시 시도하세요.");
                    runOnUiThread(() -> { if (!isDestroyed()) ready.run(); });
                }
            });
        });
        settingsPage("앱 업데이트",form,"저장",() -> {
            if (working[0]) { toast("확인이 끝나면 저장해 주세요."); return; }
            int choice=(int)mode.getTag();
            if (choice!=0) {
                UpdateJob.channel(this);
                if (!AutomationNotifications.allowed(this,UpdateJob.CHANNEL)) { toast("업데이트 알림을 먼저 허용하세요."); return; }
            }
            if (choice==2 && !UpdateJob.trustedInstaller(this)) { toast("이 출처의 앱 설치를 먼저 허용하세요."); return; }
            Runnable save = () -> {
                try {
                    UpdateJob.configure(this,choice,beta.isChecked());
                    settings.pop();
                    updateStatus=null;
                    refresh(false);
                    toast("업데이트 설정을 저장했어요.");
                } catch (RuntimeException error) { toast("자동 확인을 예약하지 못했어요."); }
            };
            if (choice==2 && (UpdateJob.mode(this)!=2 || beta.isChecked()!=UpdateJob.beta(this)))
                new MaterialAlertDialogBuilder(this).setTitle("자동 설치를 켤까요?")
                        .setMessage((beta.isChecked() ? "베타 버전까지" : "정식 버전만")+" 확인해요. Android가 허용하면 별도 확인 없이 이 앱을 업데이트해요. 설치할 때 자동화가 잠시 중단될 수 있어요.")
                        .setNegativeButton("취소",null).setPositiveButton("허용",(d,w) -> save.run()).show();
            else save.run();
        });
    }

    private void showSettings(LinearLayout body) {
        section(body, "화면");
        int mode = automation.preferences.getInt(APPEARANCE, -1);
        String theme = mode == 1 ? "라이트" : mode == 2 ? "다크" : "시스템 설정";
        body.addView(group(item(mode == 1 ? R.drawable.ic_light_mode : mode == 2 ? R.drawable.ic_dark_mode :
                R.drawable.ic_contrast, "화면 모드", theme, this::chooseAppearance, arrow()),
                DynamicColors.isDynamicColorAvailable()
                        ? appearanceToggle(R.drawable.ic_palette, "시스템 색상 사용", SYSTEM_PALETTE, true)
                        : item(R.drawable.ic_light_mode, "AutoFlow 색상", "이 기기에서는 시스템 색상을 지원하지 않아요.", null, null),
                appearanceToggle(R.drawable.ic_dashboard, "스크롤할 때 메뉴 축소", FloatingMenu.COLLAPSE, true),
                appearanceToggle(R.drawable.ic_visibility, "투명 효과 줄이기", FloatingMenu.SOLID, false)));
        section(body, "앱 관리");
        body.addView(group(
                item(R.drawable.ic_widgets, "홈 화면 위젯", "단축어 모음 및 단일 위젯 미리보기",
                        () -> startActivity(new Intent(this, WidgetSetup.class).setAction(WidgetSetup.PREVIEW)), arrow()),
                item(R.drawable.ic_notifications, "알림", "자동화 실행 알림 및 상시 알림 고정",
                        () -> notificationOptions(null), arrow()),
                item(R.drawable.ic_delete, "휴지통", retentionLabel(), this::trashPage, arrow()),
                item(R.drawable.ic_security, "앱 정보 및 권한", "", this::appDetails,
                        symbol(R.drawable.ic_open_in_new, MUTED, 22))));
        section(body, getString(R.string.app_name) + " 정보");
        String version;
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception ignored) { version = ""; }
        String build = "버전 " + version;
        body.addView(group(item(R.drawable.ic_rocket_launch, "앱 업데이트",build + " · " + UPDATE_MODES.get(UpdateJob.mode(this)),this::updates,arrow()),
                item(R.drawable.ic_info, getString(R.string.app_name), build, () -> {
            var about = formColumn();
            about.addView(group(item(R.drawable.ic_info, getString(R.string.app_name), build, null, null)));
            about.addView(text("설정값과 앱 동작을 연결하는 단축어 앱입니다. 단축어와 변수는 이 기기에 저장됩니다.", BODY, MUTED));
            section(about, "오픈소스 라이선스");
            about.addView(group(item(0, "Material Symbols", "Google · Apache 2.0", null, null),
                    item(0, "Shizuku API", "RikkaApps · MIT", null, null)));
            settingsPage("AutoFlow 정보", about);
        }, arrow())));
    }

    private String scheduleStatus(boolean available, boolean active) {
        if (!available) return active ? "단축어 꺼짐 · 자동화 일시 중지" : "단축어 탭에서 먼저 켜세요.";
        return active ? "자동 실행 중" : "자동 실행 꺼짐";
    }

    private boolean isOn(AutomationRule r) { return r.app() ? watcher.on(r.id()) : automation.on(r.id()); }

    private View switchEnd(ShortcutStore.Shortcut shortcut, AutomationRule rule) {
        var end = row();
        end.setGravity(Gravity.CENTER_VERTICAL);
        var line = new View(this);
        line.setBackgroundColor(color(com.google.android.material.R.attr.colorOutlineVariant));
        var size = new LinearLayout.LayoutParams(dp(1), dp(32));
        size.setMargins(dp(10), 0, dp(14), 0);
        end.addView(line, size);
        end.addView(scheduleSwitch(shortcut, rule));
        return end;
    }

    private LinearLayout ruleInfo;
    private String ruleInfoId;

    private String appSummary(List<String> apps) {
        if (apps.isEmpty()) return "앱 선택";
        return destinations.label(apps.get(0)) + (apps.size() > 1 ? " 외 " + (apps.size()-1) + "개" : "");
    }

    private String triggerSummary(AutomationRule rule) {
        return rule.app() ? appSummary(rule.packages()) + " 앱을 열 때" : rule.trigger().label();
    }

    private void showSchedules(LinearLayout body) {
        if (busy) {
            var progress = new com.google.android.material.progressindicator.LinearProgressIndicator(this);
            progress.setIndeterminate(true);
            body.addView(progress);
        }
        for (var rule : automation.rules.all()) {
            var shortcut = library.stream().filter(s -> s.id().equals(rule.shortcutId())).findFirst().orElse(null);
            if (shortcut == null) continue;
            boolean on = isOn(rule);
            boolean enabled = automation.shortcutEnabled(shortcut.id());
            boolean live = on && enabled;
            String status = automation.status(rule.id());
            boolean pending = automation.sim.pending(shortcut.id());
            boolean problem = live && (status.contains("보류") || status.contains("실패") ||
                    (rule.app() ? !AppWatch.allowed(this) || !RestoreService.running() : !automation.scheduled()));
            boolean queued = live && automation.queued(rule.id(),shortcut) != null;
            String label = pending || problem ? "확인 필요" : queued ? "열기 대기" :
                    !on ? "꺼짐" : enabled ? "켜짐" : "일시 중지";
            var end = row();
            end.setGravity(Gravity.CENTER_VERTICAL);
            var state = text(label, TextAppearance_Material3_LabelMedium_Emphasized,
                    pending || problem ? ERROR : live ? PRIMARY : MUTED);
            state.setPaddingRelative(dp(4),0,dp(6),0);
            end.addView(state);
            end.addView(arrow());
            int icon = ShortcutIcon.drawable(automation.preferences, shortcut);
            var card = item(icon, displayName(shortcut), triggerSummary(rule), () -> rulePage(rule), end);
            card.removeViewAt(0);
            card.addView(live ? iconPlate(icon, ON_CONTAINER, PRIMARY_BOX)
                    : iconPlate(icon, MUTED, color(com.google.android.material.R.attr.colorSurfaceContainerHigh)), 0);
            paint(card, SURFACE, 24, 24);
            body.addView(card);
            ruleCells.put(rule.id(), card);
        }
        for (var s : library) {
            if (automation.sim.pending(s.id()) && automation.rules.linked(s.id()).isEmpty())
                body.addView(item(R.drawable.ic_sim_card,displayName(s),"이전 회선 전환 결과 확인",() ->
                        run(() -> { automation.sim.verify(s.id()); return null; }, ignored -> {}, this::toast), arrow()));
        }
        if (automation.rules.all().isEmpty()) body.addView(empty("등록된 자동화가 없어요", "단축어와 실행 조건을 선택하세요."));
    }

    private void rulePage(AutomationRule rule) {
        ruleInfo = formColumn();
        ruleInfoId = rule.id();
        settingsPage("자동화 설정", ruleInfo);
        refreshRulePage();
    }

    private void refreshRulePage() {
        if (ruleInfo == null) return;
        if (!ruleInfo.isAttachedToWindow()) { ruleInfo = null; return; }
        var rule = automation.rules.all().stream().filter(r -> r.id().equals(ruleInfoId)).findFirst().orElse(null);
        if (rule == null) return;
        var s = library.stream().filter(item -> item.id().equals(rule.shortcutId())).findFirst().orElse(null);
        if (s == null) return;
        var form = ruleInfo;
        form.removeAllViews();
        boolean active = isOn(rule);
        boolean enabled = automation.shortcutEnabled(s.id());
        String date = automation.checked(rule.id());
        String info = (date.isBlank() ? "" : date + " · ") + automation.status(rule.id());
        if (rule.app() && active && enabled) {
            String watch = !AppWatch.allowed(this) ? "사용정보 접근 허용 필요"
                    : !RestoreService.running() ? "감지 시작 대기" : watcher.status();
            info = date.isBlank() ? watch : watch + "\n" + info;
        }
        form.addView(group(item(ShortcutIcon.drawable(automation.preferences,s), displayName(s),
                scheduleStatus(enabled, active), null, scheduleSwitch(s,rule))));
        form.addView(group(
                item(R.drawable.ic_schedule,"실행 조건",triggerSummary(rule),() -> configure(s,rule),arrow()),
                item(R.drawable.ic_notifications,"알림 설정","이 단축어의 모든 자동화",() -> notificationOptions(s),arrow()),
                item(R.drawable.ic_info,"최근 상태",info,null,null)));
        var view = scheduleButton("단축어 보기", R.drawable.ic_open_in_new, false, () -> {
            settings.pop();
            open(s);
        });
        if (rule.app()) form.addView(view);
        else {
            form.addView(scheduleActions(scheduleButton("실행 전 점검", R.drawable.ic_visibility,true,
                    () -> inspectSchedule(s,rule)), view));
            String note = "약 15분마다 실행 조건을 확인합니다. 절전 중에는 늦어질 수 있어요.";
            if (rule.smart()) {
                var billing = Billing.of(s.steps());
                boolean resting = SmartMonitor.resting(automation.preferences, rule, billing.cycle(java.time.Instant.now()));
                note = "전체 모바일 데이터 증가를 감지하면 회선별 사용량과 조건을 다시 확인해요. 절전 중에는 늦어질 수 있어요.";
                if (!rule.trigger().key().isBlank()) note += "\n‘" + rule.trigger().key() + "’ 기록 후 다음 주기까지 대기해요.";
                if (active && enabled && resting) note += "\n이번 주기 점검을 마쳤어요.";
                else if (active && enabled && (!RestoreService.running() || !SmartMonitor.allowed(this)))
                    note += "\n실시간 감지 제한 · 보조 점검으로 확인해요.";
            }
            form.addView(text(note,BODY,MUTED));
        }
        var target = active ? automation.queued(rule.id(),s) : null;
        if (target != null) form.addView(scheduleButton(target.first()+" 열기", R.drawable.ic_open_in_new,false,() -> {
            try {
                startActivity(destinations.resolve(target));
                automation.opened(rule.id());
                refresh(false);
            } catch (RuntimeException error) { toast(Automations.message(error)); }
        }));
        if (automation.sim.pending(s.id())) form.addView(scheduleButton("이전 전환 결과 확인",R.drawable.ic_check_circle,false,
                () -> run(() -> { automation.sim.verify(s.id()); return null; }, ignored -> {},this::toast)));
        var remove = scheduleButton("자동화 제거", R.drawable.ic_delete, false, () -> deleteRule(rule));
        remove.setBackgroundTintList(ColorStateList.valueOf(color(com.google.android.material.R.attr.colorErrorContainer)));
        int tint = color(com.google.android.material.R.attr.colorOnErrorContainer);
        remove.setIconTint(ColorStateList.valueOf(tint));
        remove.setTextColor(tint);
        form.addView(remove);
    }

    private MaterialButton scheduleButton(String title, int icon, boolean primary, Runnable callback) {
        var button = action(title, icon, primary, callback);
        // Use one shape for every state. Material's ripple still provides press feedback.
        button.setShapeAppearanceModel(com.google.android.material.shape.ShapeAppearanceModel.builder()
                .setAllCornerSizes(new com.google.android.material.shape.RelativeCornerSize(.5f)).build());
        if (!primary && button.isEnabled()) {
            button.setBackgroundTintList(ColorStateList.valueOf(PRIMARY_BOX));
            button.setIconTint(ColorStateList.valueOf(ON_CONTAINER));
            button.setTextColor(ON_CONTAINER);
        }
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setMinimumHeight(dp(48));
        button.setIconSize(dp(20));
        button.setIconPadding(dp(8));
        button.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        button.setGravity(Gravity.CENTER);
        return button;
    }

    private View scheduleActions(MaterialButton check, MaterialButton open) {
        // Use the actual label widths and pane width, including in split screen and at large font scales.
        check.measure(0, 0);
        open.measure(0, 0);
        int gap = dp(8);
        int required = 2 * Math.max(check.getMeasuredWidth(), open.getMeasuredWidth()) + gap;
        var buttons = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                boolean stack = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
                        && MeasureSpec.getSize(widthSpec) < required;
                int direction = stack ? VERTICAL : HORIZONTAL;
                if (direction != getOrientation()) {
                    setOrientation(direction);
                    for (int i = 0; i < getChildCount(); i++) {
                        var lp = (LayoutParams) getChildAt(i).getLayoutParams();
                        lp.width = stack ? LayoutParams.MATCH_PARENT : 0;
                        lp.weight = stack ? 0 : 1;
                    }
                    var spacer = (LayoutParams) open.getLayoutParams();
                    spacer.setMarginStart(stack ? 0 : gap);
                    spacer.topMargin = stack ? gap : 0;
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        buttons.setBaselineAligned(false);
        buttons.addView(check, weight());
        var second = weight();
        second.setMarginStart(gap);
        buttons.addView(open, second);
        return buttons;
    }

    private void inspectSchedule(ShortcutStore.Shortcut shortcut, AutomationRule r) {
        run(() -> {
            var sample = automation.inspectForEnable(r, java.time.Instant.now(), false);
            String msg = "실행 조건과 동작 확인 완료";
            if (r.smart()) {
                if (!SmartMonitor.allowed(this)) msg += "\n스마트 감지에 사용정보 접근이 필요해요.";
                if (SmartMonitor.resting(automation.preferences, r, sample.cycle())) msg += "\n다음 주기까지 대기 중";
                else {
                    long bytes = SmartPolicy.threshold(shortcut.steps(),sample.result().variables());
                    msg += "\n모바일 데이터 약 " + android.text.format.Formatter.formatFileSize(this,bytes) + " 증가 시 재확인";
                }
            }
            var results = sample.result();
            if (!results.messages().isEmpty()) msg += "\n" + String.join("\n", results.messages());
            else for (var e : results.variables().entrySet())
                if (e.getValue().type() != Workflow.Type.ACTION) msg += "\n" + e.getKey() + " · " + e.getValue().display();
            if (!sample.result().targets().isEmpty()) msg += "\n조건에 맞는 회선 · " + sample.result().targetSummary();
            if (!sample.result().settings().isEmpty()) msg += "\n" + Automations.options(this, sample.result().settings(), false);
            if (!automation.shortcutEnabled(shortcut.id())) msg += "\n단축어 꺼짐";
            else msg += automation.on(r.id()) ? automation.scheduled() ? "\n예약 등록됨" : "\n예약 누락 · 스위치를 껐다 켜세요." : "\n자동 실행 꺼짐";
            return msg + "\n설정을 변경하지 않았어요.";
        }, value -> info("실행 전 점검", value), error -> info("점검이 필요해요", error));
    }

    private void chooseAutomation() {
        var list = listColumn();
        list.addView(item(R.drawable.ic_add, "새 단축어 만들기", "", () -> {
            settings.pop();
            groupFilter = null;
            createShortcut();
        }, arrow()));
        shortcutChoices(list, shortcut -> { settings.pop(); configure(shortcut, null); });
        settingsPage("자동화할 단축어", list);
    }

    private void shortcutChoices(LinearLayout list, Consumer<ShortcutStore.Shortcut> choose) {
        for (var s : library)
            list.addView(item(ShortcutIcon.drawable(automation.preferences, s), displayName(s), "",
                    () -> choose.accept(s), arrow()));
    }

    private void configure(ShortcutStore.Shortcut shortcut, AutomationRule original) {
        if (busy) return;
        if (dirty() && shortcut.id().equals(selectedId)) {
            info("저장이 필요해요", "편집한 동작을 저장한 후 실행 조건을 설정하세요."); return;
        }
        boolean same = original != null && original.shortcutId().equals(shortcut.id());
        Trigger initial = same && !original.app() ? original.trigger() : Trigger.interval(15);
        boolean restore = RestorePolicy.configured(shortcut.steps());
        if (restore && AppOpenPolicy.target(shortcut.steps()).isEmpty()) {
            info("자동화 조건 확인","직접 복원은 수동 실행에만 사용할 수 있어요. 자동화하려면 앱 종료 시 복원을 선택하고 같은 앱을 열도록 구성하세요.");
            return;
        }
        String required = restore ? AppOpenPolicy.target(shortcut.steps()) : "";
        var selectedApps = new ArrayList<String>();
        if (same && original.app()) selectedApps.addAll(original.packages());
        else if (!required.isEmpty()) selectedApps.add(required);
        var names = new ArrayList<String>();
        for (var step : shortcut.steps()) {
            if ((step.kind() == Workflow.Kind.READ || step.kind() == Workflow.Kind.CONSTANT)
                    && !names.contains(step.first())) names.add(step.first());
        }
        var form = formColumn();
        form.addView(item(R.drawable.ic_dashboard, "실행할 단축어", displayName(shortcut), () -> {
            var list = listColumn();
            shortcutChoices(list, chosen -> {
                if (shortcut.equals(chosen)) { settings.pop(); return; }
                settings.popTo(settings.depth() - 2);
                configure(chosen, original);
            });
            settingsPage("실행할 단축어", list);
        }, arrow()));
        var modes = new ArrayList<>(List.of("일정 간격", "매일 지정 시각", "변수 값이 바뀔 때", "변수가 조건을 충족할 때", "앱을 열 때"));
        if (SmartPolicy.supported(shortcut.steps()) || initial.mode() == Trigger.Mode.SMART)
            modes.add("스마트 감지 · 모바일 데이터");
        var mode = choices(form, "실행 조건", modes, (same && original.app()) || (!same && restore) ? 4
                : initial.mode() == Trigger.Mode.SMART ? 5 : initial.mode().ordinal());
        if (restore) mode.setEnabled(false);
        var appBox = formColumn();
        var appChoice = action(appSummary(selectedApps), R.drawable.ic_apps, false, () -> {});
        appChoice.setOnClickListener(v -> appsPicker(selectedApps, required, selected -> {
            selectedApps.clear();
            selectedApps.addAll(selected);
            appChoice.setText(appSummary(selectedApps));
        }));
        appBox.addView(appChoice);
        form.addView(appBox);
        var smartBox = formColumn();
        var periods = new ArrayList<String>();
        for (int n : SmartPolicy.BACKUPS) periods.add(Trigger.interval(n).label());
        var backup = choices(smartBox,"보조 점검",periods,SmartPolicy.BACKUPS.indexOf(
                initial.mode() == Trigger.Mode.SMART ? initial.minutes() : 120));
        var marks = new ArrayList<String>();
        marks.add("");
        marks.addAll(SmartPolicy.marks(shortcut.steps()));
        var titles = new ArrayList<>(marks);
        titles.set(0,"계속 감지");
        var pause = choices(smartBox,"다음 주기까지 대기할 기록",titles,
                initial.mode() == Trigger.Mode.SMART ? Math.max(0,marks.indexOf(initial.key())) : 0);
        if (marks.size() == 1) smartBox.getChildAt(1).setVisibility(View.GONE);
        form.addView(smartBox);
        var intervalBox = formColumn();
        var intervals = new ArrayList<String>();
        for (int n : Trigger.INTERVALS) intervals.add(Trigger.interval(n).label());
        intervals.add("직접 입력");
        int preset = initial.mode() == Trigger.Mode.INTERVAL ? Trigger.INTERVALS.indexOf(initial.minutes()) : 0;
        var interval = choices(intervalBox,"실행 간격",intervals,preset < 0 ? Trigger.INTERVALS.size() : preset);
        var custom = field(intervalBox, "실행 간격 (분) · 최소 15",preset < 0 ? Integer.toString(initial.minutes()) : "",List.of());
        custom.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        var container = intervalBox.getChildAt(1);
        container.setVisibility(preset < 0 ? View.VISIBLE : View.GONE);
        interval.setOnItemClickListener((a,b,i,id) -> {
            interval.setTag(i);
            container.setVisibility(i == Trigger.INTERVALS.size() ? View.VISIBLE : View.GONE);
        });
        form.addView(intervalBox);
        int[] time = { initial.mode() == Trigger.Mode.DAILY ? initial.minutes() : 540 };
        Runnable[] pick = new Runnable[1];
        var clock = action("", R.drawable.ic_schedule, false, () -> pick[0].run());
        Runnable clockText = () -> clock.setText(String.format(Locale.ROOT, "매일 %02d:%02d", time[0] / 60, time[0] % 60));
        clockText.run();
        pick[0] = () -> {
            var picker = new com.google.android.material.timepicker.MaterialTimePicker.Builder()
                    .setTimeFormat(com.google.android.material.timepicker.TimeFormat.CLOCK_24H)
                    .setHour(time[0] / 60).setMinute(time[0] % 60).setTitleText("실행 시각").build();
            picker.addOnPositiveButtonClickListener(v -> {
                time[0] = picker.getHour() * 60 + picker.getMinute();
                clockText.run();
            });
            picker.show(getSupportFragmentManager(), "time");
        };
        form.addView(clock);
        var daily = column(0);
        var zones = new ArrayList<>(java.time.ZoneId.getAvailableZoneIds());
        java.util.Collections.sort(zones);
        if (!zones.contains(initial.zone().getId())) zones.add(0,initial.zone().getId());
        var zone = choices(daily,"실행 시간대",zones,zones.indexOf(initial.zone().getId()));
        form.addView(daily);
        var variableBox = formColumn();
        var variable = names.isEmpty() ? null : choices(variableBox, "기준 변수", names, Math.max(0, names.indexOf(initial.key())));
        if (variable == null) variableBox.addView(text("동작 추가에서 설정값을 가져오거나 변수를 먼저 추가하세요.", BODY, MUTED));
        form.addView(variableBox);
        var compareBox = formColumn();
        int op = initial.mode() == Trigger.Mode.MATCH ? Workflow.Compare.valueOf(initial.comparison()).ordinal() : 0;
        var comparison = choices(compareBox, "비교", List.of("같음  =", "다름  ≠", "이상  ≥", "초과  >", "이하  ≤", "미만  <"), op);
        var right = field(compareBox, "값 또는 변수 이름", initial.right(), names);
        var reference = new com.google.android.material.checkbox.MaterialCheckBox(this);
        reference.setText("다른 변수와 비교");
        reference.setChecked(initial.reference());
        compareBox.addView(reference);
        form.addView(compareBox);
        var hint = text("", BODY, MUTED);
        form.addView(hint);
        Runnable update = () -> {
            int i = (int) mode.getTag();
            intervalBox.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            clock.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
            daily.setVisibility(clock.getVisibility());
            variableBox.setVisibility(i == 2 || i == 3 ? View.VISIBLE : View.GONE);
            appBox.setVisibility(i == 4 ? View.VISIBLE : View.GONE);
            smartBox.setVisibility(i == 5 ? View.VISIBLE : View.GONE);
            compareBox.setVisibility(i == 3 && variable != null ? View.VISIBLE : View.GONE);
            hint.setText(switch (i) {
                case 5 -> "단축어의 사용량 비교식에서 다음 기준까지 남은 양을 계산해요. 전체 모바일 데이터가 그만큼 늘면 회선별 사용량을 다시 확인해요. 감지가 늦어지면 보조 점검으로 확인해요. 사용정보 접근과 감지 알림이 필요해요.";
                case 4 -> !AppWatch.supported() ? "앱 실행 감지는 Android 15 이상에서 지원해요."
                        : restore ? "기본 실행 앱과 함께 감지할 앱을 선택하세요. 열었던 앱이 모두 종료되면 원래 설정으로 복원해요."
                        : "선택한 앱 중 하나를 열거나 복귀하면 실행해요. 다른 앱 열기는 자동화 탭에서 직접 확인해요.";
                case 0 -> "설정한 간격으로 실행합니다. 절전 중에는 늦어질 수 있어요.";
                case 1 -> "지정 시각 이후 첫 점검에 하루 한 번 실행합니다.";
                case 2 -> "켜는 순간의 값과 비교해 달라질 때마다 실행합니다. 약 15분마다 확인합니다.";
                default -> "조건이 참이 되면 한 번 실행합니다. 다시 거짓이 되어야 다음 실행이 가능합니다. 약 15분마다 확인합니다.";
            });
        };
        update.run();
        mode.setOnItemClickListener((a, b, i, id) -> { mode.setTag(i); update.run(); });
        if (original != null && isOn(original))
            form.addView(text("조건을 변경하면 자동 실행이 꺼져요. 확인 후 다시 켜세요.", BODY, MUTED));
        settingsPage(original == null ? "새 자동화" : "자동화 편집", form, "저장", () -> {
            int selected = (int) mode.getTag();
            String id = original == null ? java.util.UUID.randomUUID().toString() : original.id();
            if (selected == 4) {
                if (!AppWatch.supported()) { toast("Android 15 이상에서 지원해요."); return; }
                if (selectedApps.isEmpty()) { toast("감지할 앱을 확인하세요."); return; }
                saveRule(original, new AutomationRule(id, shortcut.id(), null, selectedApps), shortcut);
                return;
            }
            if (selected == 5) {
                var smart = new Trigger(Trigger.Mode.SMART, SmartPolicy.BACKUPS.get((int) backup.getTag()),
                        marks.get((int) pause.getTag()), "", "", false);
                saveRule(original, new AutomationRule(id, shortcut.id(), smart, ""), shortcut);
                return;
            }
            Trigger.Mode type = Trigger.Mode.values()[selected];
            boolean usesVar = type == Trigger.Mode.CHANGE || type == Trigger.Mode.MATCH;
            if (usesVar && variable == null) {
                settings.popTo(0);
                open(shortcut);
                return;
            }
            String rhs = right.getText().toString().trim();
            if (type == Trigger.Mode.MATCH && (rhs.isEmpty() || reference.isChecked() && !names.contains(rhs))) {
                right.setError("비교할 값이나 변수 이름을 확인하세요."); return;
            }
            int minutes = 15;
            if (type == Trigger.Mode.INTERVAL) {
                int choice = (int) interval.getTag();
                try {
                    minutes = choice == Trigger.INTERVALS.size() ? Integer.parseInt(custom.getText().toString().trim()) : Trigger.INTERVALS.get(choice);
                    if (minutes < 15) throw new NumberFormatException();
                } catch (NumberFormatException e) { custom.setError("15 이상의 분 단위 숫자를 입력하세요."); return; }
            }
            Trigger rule = new Trigger(type, type == Trigger.Mode.INTERVAL ? minutes
                    : type == Trigger.Mode.DAILY ? time[0] : 0, usesVar ? names.get((int) variable.getTag()) : "",
                    type == Trigger.Mode.MATCH ? Workflow.Compare.values()[(int) comparison.getTag()].name() : "",
                    type == Trigger.Mode.MATCH ? rhs : "", type == Trigger.Mode.MATCH && reference.isChecked(), java.time.ZoneId.of(zones.get((int) zone.getTag())));
            saveRule(original, new AutomationRule(id, shortcut.id(), rule, ""), shortcut);
        });
    }

    private void saveRule(AutomationRule original, AutomationRule rule, ShortcutStore.Shortcut shortcut) {
        try {
            rule.validate(shortcut.steps());
            if (rule.equals(original)) { settings.pop(); return; }
            AutomationRule.replace(automation.rules.all(), original, rule, 0);
        } catch (IllegalArgumentException e) { info("조건을 확인하세요", e.getMessage()); return; }
        mutate(() -> { automation.change(original, rule, 0); return true; }, done -> {
            settings.pop();
            toast("자동화를 저장했어요. 스위치로 켤 수 있어요.");
        }, this::toast);
    }

    private void removeAutomation(List<AutomationRule> linked) {
        if (linked.size() == 1) { deleteRule(linked.get(0)); return; }
        var form = listColumn();
        for (var rule : linked) {
            String label = triggerSummary(rule);
            form.addView(item(R.drawable.ic_delete, label, isOn(rule) ? "켜짐" : "꺼짐", () -> deleteRule(rule), null));
        }
        settingsPage("제거할 자동화 선택", form);
    }

    private void deleteRule(AutomationRule r) {
        String title = library.stream().filter(s -> s.id().equals(r.shortcutId())).map(this::displayName)
                .findFirst().orElse("자동화") + " · " + triggerSummary(r);
        new MaterialAlertDialogBuilder(this).setTitle("자동화를 제거할까요?")
                .setMessage(title + "\n이 실행 조건만 휴지통으로 옮겨요. 단축어와 저장한 변수는 남아요. 복원 후에는 직접 켜야 해요.\n" + retentionHint())
                .setNegativeButton("취소", null).setPositiveButton("휴지통으로 이동", (d,i) ->
                    mutate(() -> trash.removeRule(r,title), keys -> {
                        if (settings.top() != null) settings.pop();
                        movedToTrash("자동화",keys);
                    }, this::toast)).show();
    }

    private void confirmEnable(ShortcutStore.Shortcut shortcut, AutomationRule r) {
        String message = displayName(shortcut) + "\n" + r.trigger().label();
        if (r.smart()) {
            if (!SmartMonitor.allowed(this)) {
                new MaterialAlertDialogBuilder(this).setTitle("사용정보 접근 허용")
                        .setMessage("전체 모바일 데이터 증가를 감지할 때 필요해요. 설정에서 AutoFlow를 허용하고 다시 켜세요.")
                        .setPositiveButton("설정 열기", (d,i) -> usageSettings()).setNegativeButton("취소",null).show();
                return;
            }
            if (!requireNotification()) return;
            message += "\n감지 중에는 알림을 표시해요. 이미 회선 전환 조건을 충족했다면 켠 직후 실행될 수 있어요.";
        }
        if (shortcut.writesSim()) message += "\n\n" + SimAction.confirm(shortcut.steps());
        var targets = Program.targets(shortcut.steps());
        int mask = DeviceOption.mask(targets);
        if (mask != 0) message += "\n\n설정 변경 · " + DeviceOption.labels(mask);
        if (DeviceOption.debug(targets)) message += "\n잠금 중에는 디버깅 변경을 보류해요. 디버깅을 끄면 ADB 연결이 끊어지고 Shizuku를 다시 시작해야 할 수 있어요.";
        if (mask != 0 && targets.stream().anyMatch(t -> DeviceOption.of(t) != null && t.third().isEmpty()))
            message += "\n켜기/끄기는 조건이 실행될 때마다 상태를 전환해요.";
        if (targets.stream().anyMatch(t -> DeviceOption.of(t) == null)) message += "\n\n다른 앱 화면은 자동화 탭에서 열기를 누르면 열립니다.";
        new MaterialAlertDialogBuilder(this).setTitle("자동 실행을 켤까요?").setMessage(message)
                .setNegativeButton("취소", null).setPositiveButton("켜기", (dialog, which) -> {
                    run(() -> { automation.enable(r.id()); return null; },
                            ok -> toast("자동 실행을 켰어요."), error -> {
                                automation.reportFailure(r.id(), error);
                                info("자동 실행을 켤 수 없어요",error);
                            });
                }).show();
    }

    private void info(String title, String message) {
        new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message).setPositiveButton("확인", null).show();
    }

    private void chooseAppearance() {
        int[] modes = {AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.MODE_NIGHT_YES};
        int current = automation.preferences.getInt(APPEARANCE, modes[0]);
        int index = current == modes[1] ? 1 : current == modes[2] ? 2 : 0;
        var form = formColumn();
        var labels = List.of("시스템 설정", "라이트", "다크");
        int[] icons = {R.drawable.ic_contrast, R.drawable.ic_light_mode, R.drawable.ic_dark_mode};
        var rows = new View[labels.size()];
        for (int i = 0; i < rows.length; i++) {
            int choice = i;
            var radio = new com.google.android.material.radiobutton.MaterialRadioButton(this);
            radio.setChecked(index == i);
            radio.setClickable(false);
            radio.setFocusable(false);
            radio.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            rows[i] = item(icons[i], labels.get(i), "", () -> {
                settings.pop();
                if (choice == index) return;
                automation.preferences.edit().putInt(APPEARANCE, modes[choice]).apply();
                AppCompatDelegate.setDefaultNightMode(modes[choice]);
                refresh(false);
            }, radio);
            rows[i].setSelected(i == index);
        }
        form.addView(group(rows));
        settingsPage("화면 모드", form);
    }

    private void open(ShortcutStore.Shortcut shortcut) {
        if (busy || shortcut.id().equals(selectedId)) return;
        if (dirty()) { leave(() -> open(shortcut)); return; }
        if (selectedId == null) {
            returnTab = tab;
            originScroll = scroll == null ? 0 : scroll.getScrollY();
            editorPreview = PageMotion.current(wide ? detailHost : host);
        }
        motion = wide ? PageMotion.Mode.DETAIL : PageMotion.Mode.NEXT;
        if (!listTab()) { tab = 1; groupFilter = null; }
        selectedId = shortcut.id();
        history.reset(selectedId, shortcut.steps());
        steps = history.current;

        editorResult = "";
        if (wide) switchDetail(); else refresh(true);
    }

    private void showAll() {
        if (busy) return;
        if (dirty()) { leave(this::showAll); return; }
        if (selectedId != null && motion == PageMotion.Mode.NONE) {
            motion = wide && (returnTab == 0 || returnTab == tab) ? PageMotion.Mode.DETAIL : PageMotion.Mode.BACK;
            if (returnTab != 0) tab = returnTab;
        }
        returnTab = 0;
        selectedId = null;
        steps = List.of();

        editorResult = "";
        if (motion == PageMotion.Mode.DETAIL) switchDetail(); else refresh(true);
        editorPreview = null;
    }

    private ShortcutStore.Shortcut selected() {
        if (pendingNew != null && pendingNew.id().equals(selectedId)) return pendingNew;
        return library.stream().filter(item -> item.id().equals(selectedId)).findFirst().orElseThrow();
    }

    private void createShortcut() {
        if (dirty()) { leave(this::createShortcut); return; }
        if (busy) return;
        pendingNew = ShortcutStore.Shortcut.create();
        pendingIcon = -1;
        pendingTone = 0;
        libraryScroll = null;
        libraryY = 0;
        open(pendingNew);
    }

    private void nameDialog(ShortcutStore.Shortcut shortcut) {
        LinearLayout form = column(8);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        EditText name = field(form, "단축어 이름", shortcut.title(), List.of());
        var tone = choices(form, "카드 색상", List.of("기본","강조","보조 강조"),
                pendingNew == shortcut ? pendingTone : ShortcutIcon.tone(automation.preferences,shortcut));
        section(form, "단축어 아이콘");
        int[] choice = {pendingNew == shortcut && pendingIcon >= 0 ? pendingIcon : ShortcutIcon.index(automation.preferences, shortcut)};
        var buttons = new ArrayList<MaterialButton>();
        Runnable update = () -> {
            for (int i = 0; i < buttons.size(); i++) {
                var button = buttons.get(i);
                boolean current = choice[0] == i;
                button.setSelected(current);
                button.setIconTint(ColorStateList.valueOf(current ? ON_PRIMARY : INK));
                button.setBackgroundTintList(ColorStateList.valueOf(current ? PRIMARY : SURFACE));
            }
        };
        int cols = getResources().getConfiguration().screenWidthDp < 340 ? 4 : 5;
        for (int i = 0; i < ShortcutIcon.IMAGES.length; i += cols) {
            var line = row();
            for (int j = i; j < i + cols; j++) {
                int n = j;
                var button = iconButton(ShortcutIcon.IMAGES[n], ShortcutIcon.LABELS[n] + " 아이콘",
                        v -> { choice[0] = n; update.run(); });
                buttons.add(button);
                var cell = new LinearLayout.LayoutParams(0, dp(48), 1);
                cell.setMargins(dp(2), 0, dp(2), 0);
                line.addView(button, cell);
            }
            form.addView(line);
        }
        update.run();
        var frame = new ScrollView(this);
        frame.addView(form);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this).setTitle("단축어 편집")
                .setView(frame).setNegativeButton("취소", null).setPositiveButton(pendingNew == shortcut ? "적용" : "저장", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().trim();
            if (title.isBlank() || title.length() > 50) { name.setError("이름을 1~50자로 입력하세요."); return; }
            List<ShortcutStore.Shortcut> changed = new ArrayList<>(library);
            var saved = new ShortcutStore.Shortcut(shortcut.id(), title, shortcut.steps(), shortcut.trigger());
            if (pendingNew == shortcut) {
                pendingNew = saved;
                pendingIcon = choice[0];
                pendingTone = (int) tone.getTag();
                dialog.dismiss();
                refresh(false);
                return;
            }
            changed.set(changed.indexOf(shortcut), saved);
            if (persist(changed)) {
                automation.preferences.edit().putInt("icon/" + saved.id(), choice[0]).putInt("tone/"+saved.id(),(int)tone.getTag()).apply();
                Tiles.refresh(this, saved.id());
                new HomePins(this).rename(saved);
                dialog.dismiss();
                refresh(false);
            }
        }));
        dialog.show();
    }

    private void confirmDelete(ShortcutStore.Shortcut shortcut) {
        if (dirty() && shortcut.id().equals(selectedId)) {
            leave(() -> { if (selectedId != null) confirmDelete(selected()); });
            return;
        }
        confirmDeleteCards(List.of(shortcut));
    }

    private void confirmDeleteCards(List<ShortcutStore.Shortcut> cards) {
        if (busy || cards.isEmpty()) return;
        var ids = new LinkedHashSet<String>();
        for (var card : cards) ids.add(card.id());
        int count = (int) automation.rules.all().stream().filter(r -> ids.contains(r.shortcutId())).count();
        String msg = cards.stream().limit(4).map(this::displayName).collect(java.util.stream.Collectors.joining(", "));
        if (cards.size()>4) msg += " 외 " + (cards.size()-4) + "개";
        if (count > 0) msg += "\n연결된 자동화 " + count + "개도 함께 옮겨요. 복원 후에는 직접 켜야 해요.";
        if (cards.stream().anyMatch(s -> Tiles.index(this, s.id()) >= 0 || HomePolicy.eligible(s.steps())))
            msg += "\n홈 바로가기와 빠른 설정 연결은 다시 추가해야 해요.";
        new MaterialAlertDialogBuilder(this).setTitle(cards.size()==1 ? "단축어를 휴지통으로 옮길까요?" : "단축어 " + cards.size() + "개를 휴지통으로 옮길까요?")
                .setMessage(msg + "\n" + retentionHint()).setNegativeButton("취소", null)
                .setPositiveButton("휴지통으로 이동", (d,i) -> deleteCards(ids)).show();
    }

    private void deleteCards(java.util.Set<String> ids) {
        mutate(() -> trash.removeCards(ids), keys -> {
            var remaining = new ArrayList<>(library);
            remaining.removeIf(s -> ids.contains(s.id()));
            library = remaining;
            collections = new CollectionsStore(this);
            picked.clear();
            if (ids.contains(selectedId)) {
                selectedId = null; steps = List.of(); editorResult = ""; returnTab = 0;
            }
            movedToTrash(ids.size() == 1 ? "단축어" : "단축어 " + ids.size() + "개",keys);
        },this::toast);
    }

    private String retentionLabel() { return trash.policy().automatic() ? "30일 후 자동 삭제" : "직접 비울 때까지 보관"; }
    private String retentionHint() {
        return trash.policy().automatic() ? "30일 후 영구 삭제됩니다." : "직접 비울 때까지 보관합니다.";
    }
    private void movedToTrash(String what, List<String> keys) {
        undoBar(what + " · 휴지통으로 이동했어요", () -> restoreTrash(keys,null));
    }

    private void restoreTrash(List<String> keys, LinearLayout form) {
        mutate(() -> trash.restore(keys), rules -> {
            try {
                library = shortcuts.library();
                collections = new CollectionsStore(this);
                if (form != null) fillTrash(form);
                else if (trashForm != null && trashForm.isAttachedToWindow()) fillTrash(trashForm);
                toast(rules ? "복원했어요. 자동화는 꺼진 상태예요." : "복원했어요.");
            } catch (Exception e) { toast(Automations.message(e)); }
        },this::toast);
    }

    private LinearLayout trashForm;
    private void trashPage() {
        var form = listColumn();
        trashForm = form;
        fillTrash(form);
        settingsPage("휴지통",form);
    }
    private void fillTrash(LinearLayout form) {
        form.removeAllViews();
        var policy = trash.policy();
        form.addView(group(item(R.drawable.ic_schedule,"보관 기간",retentionLabel(), () -> {
            boolean[] automatic = {trash.policy().automatic()};
            new MaterialAlertDialogBuilder(this).setTitle("휴지통 보관 기간")
                    .setSingleChoiceItems(new String[]{"30일 후 자동 삭제","직접 비울 때까지 보관"},automatic[0] ? 0 : 1,
                            (dialog,i) -> automatic[0] = i == 0)
                    .setNegativeButton("취소",null).setPositiveButton("저장",(dialog,i) ->
                            mutate(() -> { trash.automatic(automatic[0]); return true; },
                                    ok -> fillTrash(form), this::toast)).show();
        },arrow())));
        form.addView(text(policy.automatic() ? "휴지통으로 옮긴 날부터 30일간 복원할 수 있어요." :
                "자동 삭제로 바꾸면 지금 보관 중인 항목도 변경한 날부터 30일간 유지돼요.",BODY,MUTED));
        var entries = trash.visible();
        if (entries.isEmpty()) {
            form.addView(empty(R.drawable.ic_delete,"휴지통이 비어 있어요","삭제한 단축어와 자동화, 그룹이 여기에 표시됩니다."));
            return;
        }
        section(form,"보관 중 · " + entries.size() + "개");
        var date = java.time.format.DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm",Locale.KOREA)
                .withZone(java.time.ZoneId.systemDefault());
        var items = new ArrayList<View>();
        var all = new ArrayList<String>();
        for (var entry : entries) {
            var key = List.of(entry.key());
            all.add(entry.key());
            String when = policy.automatic() ? date.format(java.time.Instant.ofEpochMilli(policy.deadline(entry.time()))) + " 삭제 예정"
                    : date.format(java.time.Instant.ofEpochMilli(entry.time())) + " 이동";
            items.add(item(entry.icon(),entry.name(),entry.type() + " · " + when, () ->
                    new MaterialAlertDialogBuilder(this).setTitle(entry.name())
                            .setMessage(entry.type() + " · " + when + (entry.type().equals("그룹") ? "" : "\n자동화는 꺼진 상태로 복원됩니다."))
                            .setPositiveButton("복원",(d,i) -> restoreTrash(key,form)).setNegativeButton("취소",null)
                            .setNeutralButton("영구 삭제",(d,i) -> eraseTrash(key,form,false)).show(),arrow()));
        }
        form.addView(group(items.toArray(new View[0])));
        form.addView(scheduleButton("휴지통 비우기",R.drawable.ic_delete,false,() -> eraseTrash(all,form,true)));
    }
    private void eraseTrash(List<String> keys, LinearLayout form, boolean all) {
        new MaterialAlertDialogBuilder(this).setTitle(all ? "휴지통을 비울까요?" : "영구 삭제할까요?")
                .setMessage(keys.size() + "개 항목을 영구 삭제합니다. 이 작업은 되돌릴 수 없어요.")
                .setNegativeButton("취소",null).setPositiveButton("영구 삭제",(d,i) ->
                        mutate(() -> { trash.erase(keys); return true; }, ok -> {
                            fillTrash(form);
                            toast("영구 삭제했어요.");
                        }, this::toast)).show();
    }

    private boolean persist(List<ShortcutStore.Shortcut> changed) {
        try {
            shortcuts.saveLibrary(changed);
            library = changed;
            if (pendingNew == null && selectedId != null && changed.stream().noneMatch(item -> item.id().equals(selectedId))) {
                selectedId = null;
                steps = List.of();

                editorResult = "";
            }
            refresh(false);
            return true;
        } catch (Exception error) {
            toast(Automations.message(error));
            return false;
        }
    }

    private void connectShizuku() {
        try {
            if (Shizuku.pingBinder() && Shizuku.getUid() == 2000) {
                Shizuku.requestPermission(31);
                return;
            }
        } catch (RuntimeException error) { toast(Automations.message(error)); }
        Intent intent = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (intent != null) startActivity(intent);
        else toast("Shizuku 앱을 열어 서비스를 시작하세요.");
    }

    private void editPeriod() {
        var prev = Billing.of(steps);
        var form = formColumn();
        if (automation.active(selectedId) || automation.sim.pending(selectedId)) {
            form.addView(group(item(R.drawable.ic_schedule, "현재 기준", prev.periodLabel(), null, null)));
            form.addView(text("연결된 예약을 끄고 대기 중인 동작을 확인한 후 수정할 수 있어요.", BODY, MUTED));
            settingsPage("월간 기준", form);
            return;
        }
        var days = new ArrayList<String>();
        for (int i = 1; i <= 31; i++) days.add("매월 " + i + "일");
        var day = choices(form,"시작일",days,prev.day()-1);
        int[] minute = {prev.minute()};
        Runnable[] choose = new Runnable[1];
        var time = action("", R.drawable.ic_schedule,false, () -> choose[0].run());
        Runnable update = () -> time.setText(String.format(Locale.ROOT,"시작 시각 %02d:%02d",minute[0]/60,minute[0]%60));
        update.run();
        choose[0] = () -> {
            var picker = new com.google.android.material.timepicker.MaterialTimePicker.Builder()
                    .setTimeFormat(com.google.android.material.timepicker.TimeFormat.CLOCK_24H)
                    .setHour(minute[0]/60).setMinute(minute[0]%60).setTitleText("시작 시각").build();
            picker.addOnPositiveButtonClickListener(v -> { minute[0] = picker.getHour()*60 + picker.getMinute(); update.run(); });
            picker.show(getSupportFragmentManager(),"billing_time");
        };
        form.addView(time);
        var zones = new ArrayList<>(java.time.ZoneId.getAvailableZoneIds());
        java.util.Collections.sort(zones);
        if (!zones.contains(prev.zone().getId())) zones.add(0,prev.zone().getId());
        var zone = choices(form,"시간대",zones,zones.indexOf(prev.zone().getId()));
        form.addView(text("사용량과 ‘단축어의 월간 기준’을 선택한 기록에 적용해요. 해당 날짜가 없는 달에는 말일에 시작해요.",BODY,MUTED));
        settingsPage("월간 기준", form, "적용", () -> {
            var bill = new Billing(prev.main(),(int) day.getTag()+1,minute[0],
                    java.time.ZoneId.of(zones.get((int) zone.getTag())));
            saveProfile(bill,steps);
        });
    }

    private void saveProfile(Billing bill, List<Workflow.Step> source) {
        var changed = new ArrayList<>(source);
        if (!changed.isEmpty() && changed.get(0).kind() == Workflow.Kind.BILLING) changed.set(0,bill.step());
        else changed.add(0,bill.step());
        if (changed.size()>64) { toast("동작은 64개까지 추가할 수 있어요."); return; }
        if (commitSteps(changed)) settings.popTo(0);
    }

    private void simVariable() {
        showStepPage(-1,new Workflow.Step(Workflow.Kind.CONSTANT, "", "SIM", "", false));
    }

    private void simRoles() {
        var prev = Billing.of(steps);
        var form = formColumn();
        var main = choices(form,"메인 SIM", List.of("SIM 1","SIM 2"),prev.main()-1);
        form.addView(text("나머지 회선은 쉐어 SIM으로 사용해요. 직접 만든 SIM 변수와 지정한 SIM 번호는 그대로 두어요.",BODY,MUTED));
        var map = new com.google.android.material.checkbox.MaterialCheckBox(this);
        if (!prev.byRole(steps).equals(steps)) {
            map.setText(R.string.map_sim_roles);
            form.addView(map);
            form.addView(text("현재 SIM " + prev.main() + "은 메인, SIM " + prev.share() + "은 쉐어로 연결돼요.",BODY,MUTED));
        }
        settingsPage("SIM 역할 설정",form,"적용",() -> saveProfile(
                new Billing((int)main.getTag()+1,prev.day(),prev.minute(),prev.zone()),
                map.isChecked() ? prev.byRole(steps) : steps));
    }

    private void showEditor(LinearLayout body) {
        holdRow(body);
        if (busy) {
            var progress = new com.google.android.material.progressindicator.LinearProgressIndicator(this);
            progress.setIndeterminate(true);
            body.addView(progress);
        }
        if (!editorResult.isBlank()) {
            LinearLayout result = column(8);
            result.setPadding(dp(16), dp(16), dp(16), dp(16));
            paint(result, PRIMARY_BOX, 24, 24);
            result.addView(text(editorResult, BODY, ON_CONTAINER));
            body.addView(result);
        }
        var shortcut = selected();
        if (!automation.shortcutEnabled(selectedId))
            body.addView(group(item(R.drawable.ic_info, "단축어 꺼짐",
                    "미리보기만 가능해요. 단축어 탭에서 켜면 다시 실행할 수 있어요.", null, null)));
        int panels = automation.preferences.getInt("panels/" + selectedId,5);
        var linked = automation.rules.linked(selectedId);
        if ((panels & 1) != 0 && !linked.isEmpty()) {
            var list = listColumn();
            for (var r : linked) {
                var label = triggerSummary(r);
                list.addView(item(R.drawable.ic_schedule, label, scheduleStatus(automation.shortcutEnabled(selectedId),isOn(r)),
                        () -> rulePage(r), switchEnd(shortcut,r)));
            }
            body.addView(list);
        }
        if (automation.active(selectedId)) body.addView(text("동작을 편집하려면 예약 실행을 꺼 주세요.",BODY,MUTED));
        if ((panels & 4) != 0 && Tiles.eligible(draft())) {
            if (!dirty()) tileOption(body, shortcut);
            else body.addView(group(item(R.drawable.ic_dashboard, "빠른 설정창 항목 추가",
                    "변경 내용을 저장한 후 설정하세요.", null, null)));
        }
        try { automation.validate(shortcut.id(), steps); }
        catch (IllegalArgumentException issue) {
            var warning = text(Automations.message(issue), BODY, ERROR);
            warning.setPadding(dp(12), dp(4), dp(12), dp(4));
            body.addView(warning);
        }
        if (steps.isEmpty()) {
            body.addView(empty("첫 동작을 추가하세요", "앱이나 설정에서 값을 가져와 조건에 연결하세요."));
            return;
        }
        section(body, "동작 " + steps.size() + "개");
        LinearLayout chain = column(4);
        body.addView(chain);
        int depth = 0;
        for (int i = 0; i < steps.size(); i++) {
            int index = i;
            var step = steps.get(i);
            var kind = step.kind();
            boolean marker = kind == Workflow.Kind.END || kind == Workflow.Kind.ELSE;
            if (marker) depth = Math.max(0, depth - 1);
            String title = kindName(kind);
            String sub = describe(step);
            if (kind == Workflow.Kind.READ) {
                title = step.first();
                sub = sourcePath(step);
            } else if (kind == Workflow.Kind.CONSTANT) {
                title = step.first();
                sub = "값  " + step.third();
            } else if (kind == Workflow.Kind.ACTION) {
                title = step.first();
                sub = "실행 변수 · " + destinations.describe(step);
            } else if (kind == Workflow.Kind.OPEN) {
                title = step.first();
                sub = (step.third().isEmpty() ? "설정" : destinations.label(step.third())) + " · 화면 열기";
            }
            if (step.restore()!=RestorePolicy.NONE && kind!=Workflow.Kind.RESTORE)
                sub += " · 복원 " + step.restore().label + (step.restore().pauseNext ? " · " + NextLink.TITLE : "");
            var more = iconButton(R.drawable.ic_more_vert, (i + 1) + "번째 동작 옵션", v -> blockMenu(v, index));
            LinearLayout block = item(icon(kind), title, sub, marker ? () -> more.performClick() : () -> editStep(index, step), more);
            block.setPadding(0, dp(10), dp(2), dp(10));
            var handle = iconButton(R.drawable.ic_drag_indicator, (i + 1) + "번째 동작 순서 변경", v -> positionDialog(index));
            handle.setIconTint(ColorStateList.valueOf(MUTED));
            var remove = action("삭제", R.drawable.ic_delete, true, () -> deleteStep(index));
            remove.setIcon(null);
            remove.setPadding(dp(4), 0, dp(4), 0);
            remove.setContentDescription((i + 1) + "번째 동작 삭제");
            remove.setBackgroundTintList(ColorStateList.valueOf(ERROR));
            remove.setTextColor(color(com.google.android.material.R.attr.colorOnError));
            remove.setCornerRadius(dp(16));
            var wrapper = new SwipeRow(block, remove, current -> {
                if (revealed != null && current != revealed) revealed.settle(false);
                revealed = current;
            });
            handle.setOnTouchListener(new BlockDrag(chain, wrapper, scroll, index, to -> move(index, to)));
            if (kind == Workflow.Kind.BILLING) handle.setVisibility(View.INVISIBLE);
            block.addView(handle, 0);
            paint(block, marker || kind == Workflow.Kind.IF ? SECONDARY_BOX : SURFACE, i == 0 ? 22 : 6, i == steps.size()-1 ? 22 : 6);
            var size = new LinearLayout.LayoutParams(-1, -2);
            size.setMarginStart(dp(Math.min(3, depth) * 12));
            chain.addView(wrapper, size);
            stepCells.put(new StepKey(step), wrapper);
            if (kind == Workflow.Kind.IF || kind == Workflow.Kind.ELSE) depth++;
        }
    }

    private void execute() {
        if (busy || dirty() || !automation.shortcutEnabled(selectedId)) return;
        var saved = selected();
        confirmRun(saved, () -> {
            if (saved.id().equals(selectedId) && !dirty()) evaluate(saved,true,false);
        });
    }

    private void runCard(ShortcutStore.Shortcut shortcut) {
        if (busy || selecting() || dirty() || !automation.shortcutEnabled(shortcut.id()) ||
                shortcut.steps().isEmpty()) return;
        confirmRun(shortcut, () -> evaluate(shortcut, true, true));
    }

    private void confirmRun(ShortcutStore.Shortcut shortcut, Runnable confirmed) {
        var program = shortcut.steps();
        int mask = DeviceOption.mask(Program.targets(program));
        if (!requireSessionNotification(program)) return;
        if (mask != 0) {
            new MaterialAlertDialogBuilder(this).setTitle("설정을 변경할까요?")
                    .setMessage(DeviceOption.labels(mask) + ((mask & DeviceOption.DEBUG) != 0
                            ? "\n디버깅을 끄면 ADB 연결이 끊겨요. 무선 디버깅을 켤 때 Wi-Fi 확인 창이 나타나면 20초 안에 허용 여부를 선택하세요." : "") + restoreWarning(program) + (shortcut.writesSim() ? "\n" + SimAction.confirm(shortcut.steps()) : ""))
                    .setNegativeButton("취소", null).setPositiveButton("실행", (d, i) -> confirmed.run()).show();
            return;
        }
        boolean switches = shortcut.writesSim();
        if (!switches) confirmed.run();
        else new MaterialAlertDialogBuilder(this).setTitle("단축어를 실행할까요?")
                .setMessage(SimAction.confirm(shortcut.steps()))
                .setNegativeButton("취소", null).setPositiveButton("실행", (dialog, which) -> confirmed.run()).show();
    }

    private void blockMenu(View anchor, int index) {
        var step = steps.get(index);
        PopupMenu menu = new PopupMenu(this, anchor);
        if (step.kind() != Workflow.Kind.ELSE && step.kind() != Workflow.Kind.END)
            option(menu, "편집", R.drawable.ic_edit, () -> editStep(index, step));
        if (RestorePolicy.launch(step) && step.restore()!=RestorePolicy.NONE)
            option(menu,"설정 복원",R.drawable.ic_undo,() -> legacyRestore(index));
        else if (RestorePolicy.canAttach(steps,index,RestorePolicy.EXIT))
            option(menu,"설정 복원",R.drawable.ic_undo,() -> editRestore(index));
        option(menu, "아래에 동작 추가", R.drawable.ic_add, () -> addMenu(index + 1));
        if (Program.declares(step)) option(menu, "변수 복제", R.drawable.ic_content_copy, () -> {
            var changed = Program.duplicate(steps, index);
            if (commitChecked(changed)) toast("‘" + changed.get(index + 1).first() + "’ 변수를 만들었어요.");
        });
        option(menu, "삭제", R.drawable.ic_delete, () -> deleteStep(index));
        menu.show();
    }

    private void deleteStep(int index) {
        var revision = history.current;
        new MaterialAlertDialogBuilder(this).setTitle("동작을 삭제할까요?")
                .setMessage("편집 중인 동작은 실행 취소로 되돌릴 수 있어요. 저장하면 변경 사항이 확정돼요.")
                .setOnDismissListener(d -> { if (revealed != null) revealed.settle(false); })
                .setNegativeButton("취소",null).setPositiveButton("삭제",(d,i) -> {
                    if (revision == history.current) removeDraftStep(index);
                }).show();
    }

    private void removeDraftStep(int index) {
        var changed = new ArrayList<>(steps);
        var removed = changed.remove(index);
        String id = selectedId;
        if (!commitSteps(changed)) { if (revealed != null) revealed.settle(false); return; }
        var revision = history.current;
        undoBar((Program.declares(removed) ? "변수를" : "동작을") + " 삭제했어요", () -> {
            if (!id.equals(selectedId) || revision != history.current || !history.canUndo()) {
                toast("이후 편집 내용이 있어요. 편집기의 실행 취소를 사용하세요."); return;
            }
            history.undo();
            updateDraft();
        });
    }

    private void undoBar(String message, Runnable restore) { notice(message, restore); }

    private void notice(String message, Runnable restore) {
        if (isFinishing() || isDestroyed() || stage == null) return;
        var bar = com.google.android.material.snackbar.Snackbar.make(stage, message, restore == null ? 4000 : 8000);
        if (restore != null) bar.setAction("되돌리기", v -> restore.run());
        bar.setMaxInlineActionWidth(dp(160));
        bar.setTextMaxLines(5);
        bar.setAnimationMode(com.google.android.material.snackbar.BaseTransientBottomBar.ANIMATION_MODE_FADE);
        // Match the active app palette even when the phone uses the opposite night mode.
        int surface = color(com.google.android.material.R.attr.colorSurfaceContainerHighest);
        bar.setBackgroundTint(surface);
        bar.setTextColor(INK);
        bar.setActionTextColor(androidx.core.graphics.ColorUtils.calculateContrast(PRIMARY,surface) >= 4.5
                ? PRIMARY : INK);
        var view = bar.getView();
        var background = new com.google.android.material.shape.MaterialShapeDrawable(
                com.google.android.material.shape.ShapeAppearanceModel.builder().setAllCornerSizes(dp(16)).build());
        background.setFillColor(ColorStateList.valueOf(surface));
        view.setBackground(background);
        var lp = (android.view.ViewGroup.MarginLayoutParams) view.getLayoutParams();
        lp.leftMargin = lp.rightMargin = dp(16);
        boolean clear = settings.top() != null || railMode && selectedId == null && !selecting();
        lp.bottomMargin = dp(clear ? 16 : 94);
        view.setLayoutParams(lp);
        new NoticeSwipe(bar);
        bar.show();
    }

    private void editStep(int index, Workflow.Step step) {
        insertion = index;
        switch (step.kind()) {
            case OPEN, ACTION -> browse(index);
            case RUN -> runPicker(index);
            case BILLING -> editPeriod();
            case RESTORE -> editRestore(index-1);
            case SET_SIM -> chooseSim(index);
            case READ -> readPage(index, step);
            default -> showStepPage(index, step);
        }
    }

    private void evaluate(boolean execute) {
        if (busy) return;
        evaluate(draft(), execute, false);
    }

    private void evaluate(ShortcutStore.Shortcut shortcut, boolean execute, boolean fromCard) {
        if (busy || execute && dirty()) return;
        if (!fromCard) { editorResult = ""; }
        run(() -> {
            if (fromCard && !shortcut.equals(shortcuts.find(shortcut.id()))) throw new IllegalStateException("단축어가 바뀌었어요.");
            return automation.manual(shortcut, execute, () -> windowActive);
        }, preview -> {
            var result = preview.result();
            List<String> lines = new ArrayList<>();
            lines.add(execute ? "실행 결과" : "미리보기");
            lines.addAll(result.messages());
            if (!execute) for (var r : automation.rules.linked(shortcut.id())) {
                if (r.app()) continue;
                try {
                    var decision = r.trigger().check(result.variables(),
                            automation.preferences.getString("sample/" + r.id(), null));
                    if (r.trigger().mode() == Trigger.Mode.CHANGE || r.trigger().mode() == Trigger.Mode.MATCH)
                        lines.add(r.trigger().label() + (decision.fire() ? " · 충족" : " · 대기"));
                } catch (IllegalArgumentException error) { lines.add(Automations.message(error)); }
            }
            if (result.messages().isEmpty())
                result.variables().forEach((name, value) -> {
                    if (value.type() != Workflow.Type.ACTION) lines.add(name + "  ·  " + value.display());
                    else if (result.destination() == null && result.settings().isEmpty()) lines.add("실행 변수 · " + name);
                });
            if (!result.targets().isEmpty())
                lines.add((execute ? "회선 확인  " : "조건에 맞는 회선  ") + result.targetSummary());
            if (!preview.optionStatus().isEmpty()) {
                lines.add(preview.optionStatus());
                if (!execute) lines.add("미리보기에서는 변경하지 않아요.");
            }
            if (result.destination() != null) {
                var target = result.destination();
                lines.add("화면 열기  ·  " + destinations.describe(target));
                try {
                    Intent intent = destinations.resolve(target);
                    if (execute) {
                        startActivity(intent);
                        new SettingHold(this).launched(preview.session(), true);
                    }
                } catch (RuntimeException e) {
                    new SettingHold(this).launched(preview.session(), false);
                    lines.add(Automations.message(e));
                }
            }
            if (lines.size() == 1) lines.add("조건에 맞는 동작이 없습니다.");
            if (fromCard) {
                if (result.destination() == null || lines.size() > 2)
                    info(shortcut.title(), String.join("\n", lines.subList(1,lines.size())));
                return;
            }
            editorResult = String.join("\n", lines);
            if (scroll != null) scroll.scrollTo(0, 0);
        }, error -> {
            if (fromCard) { info(shortcut.title(),error); return; }
            editorResult = error;
            if (scroll != null) scroll.scrollTo(0, 0);
        });
    }




    private void positionDialog(int from) {
        String[] positions = new String[steps.size()];
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            positions[i] = (i + 1) + "  ·  " + (Program.declares(step) ? step.first() : kindName(step.kind()));
        }
        new MaterialAlertDialogBuilder(this).setTitle("이동할 위치")
                .setSingleChoiceItems(positions, from, (d, to) -> { d.dismiss(); move(from, to); })
                .setNegativeButton("취소", null).show();
    }

    private boolean commitChecked(List<Workflow.Step> changed) {
        try { automation.validate(selectedId, changed); }
        catch (IllegalArgumentException error) {
            info("변경할 수 없어요", Automations.message(error));
            return false;
        }
        return commitSteps(changed);
    }

    private void move(int from, int to) {
        if (from == to || to < 0 || to >= steps.size()) return;
        var changed = new ArrayList<>(steps);
        changed.add(to, changed.remove(from));
        commitChecked(changed);
    }

    private int insertion;
    private int editing;

    private void addMenu(int at) {
        if (!steps.isEmpty() && steps.get(0).kind() == Workflow.Kind.BILLING) at = Math.max(1,at);
        if (steps.size() >= 64) { toast("동작은 최대 64개입니다."); return; }
        insertion = at;
        browse(-1);
    }

    private LinearLayout pickerPage(String name) {
        var form = listColumn();
        settingsPage(name, form);
        return form;
    }

    private void browse(int index) {
        editing = index;
        var page = formColumn();
        settingsPage("동작 선택", page);
        var list = listColumn();
        addActionSearch(page, list);
        list.addView(group(
                item(R.drawable.ic_settings, "설정", "연결, 디스플레이, 배터리 등", this::settingsPicker, arrow()),
                item(R.drawable.ic_apps, "앱", "앱별 화면과 지원 동작", this::appsPicker, arrow())));
        if (editing >= 0) return;
        section(list, "앱 실행");
        list.addView(group(
                item(R.drawable.ic_play_circle, "앱 실행 변수", "앱이나 앱 안의 기능 선택", this::executionPicker, arrow()),
                item(R.drawable.ic_bolt, "실행 변수 실행", "앞에서 만든 실행 변수 사용", () -> runPicker(-1), arrow())));
        section(list, "설정과 연동");
        list.addView(group(
                item(R.drawable.ic_tune,"여러 설정 변경","한 번에 켜기, 끄기 또는 전환",this::batchPicker,arrow()),
                item(R.drawable.ic_undo,"설정 복원","앱 종료 또는 직접 복원",this::restorePicker,arrow()),
                item(R.drawable.ic_apps,"외부 연동","연결된 서비스와 함께 실행",this::integrationPicker,arrow())));
        section(list, "변수 및 흐름");
        list.addView(group(item(R.drawable.ic_code, "변수", "값 지정, 저장, 불러오기", this::variablePicker, arrow()),
                item(R.drawable.ic_schedule, "날짜 및 시간", "현재 시각, 주기 변경, 월간 기준", () -> {
                    var date = pickerPage("날짜 및 시간");
                    readOptions(date, Workflow.Source.HOUR, Workflow.Source.MINUTE, Workflow.Source.DAY, Workflow.Source.NEW_MONTH);
                    date.addView(item(R.drawable.ic_schedule,"월간 기준",Billing.of(steps).periodLabel(),this::editPeriod,arrow()));
                }, arrow()),
                item(R.drawable.ic_account_tree, "조건", "만약, 아니면, 조건 끝", this::conditionPicker, arrow()),
                item(R.drawable.ic_output, "결과에 표시", "변수 값을 실행 결과에 표시", () -> newStep(Workflow.Kind.OUTPUT), arrow())));
    }

    private void settingsPicker() {
        var list = formColumn();
        settingsPage("설정", list);
        var input = field(list, "설정 검색", "", List.of());
        int[] icons = {R.drawable.ic_wifi, R.drawable.ic_light_mode, R.drawable.ic_volume_up,
                R.drawable.ic_battery_full,R.drawable.ic_apps,R.drawable.ic_privacy_tip,
                R.drawable.ic_accessibility_new,R.drawable.ic_tune,R.drawable.ic_developer_mode};
        String[] subs = {"Wi-Fi, 모바일 네트워크, VPN", "밝기, 자동 회전, 다크 모드", "음량, 진동, 방해 금지",
                "충전, 절전 모드, 저장공간", "알림, 홈 앱, 앱 권한", "위치, 보안, 계정", "색상 반전, 자막",
                "날짜, 언어, 키보드, 기기 정보", "개발 및 테스트 도구"};
        var entries = new ArrayList<View>();
        for (int i = 0; i < Destinations.CATEGORIES.size(); i++) {
            var cat = Destinations.CATEGORIES.get(i);
            entries.add(item(icons[i],cat.label(),subs[i], () -> category(cat),arrow()));
        }
        var catalog = group(entries.toArray(new View[0]));
        list.addView(catalog);
        var results = listColumn();
        results.setVisibility(View.GONE);
        list.addView(results);
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable e) {
                String key = searchKey(e.toString());
                catalog.setVisibility(key.isEmpty() ? View.VISIBLE : View.GONE);
                results.setVisibility(key.isEmpty() ? View.GONE : View.VISIBLE);
                results.removeAllViews();
                if (key.isEmpty()) return;
                if (editing < 0 && ActionSearch.matches(key,"여러 설정 변경 함께 전환 끄기"))
                    results.addView(item(R.drawable.ic_tune,"여러 설정 변경","설정 선택",MainActivity.this::batchPicker,arrow()));
                for (var opt : DeviceOption.values()) if (searchKey(opt.label).contains(key)) optionRows(results,opt);
                if (editing < 0) for (var source : Workflow.Source.values()) {
                    switch (source) {
                        case DEVICE_FLAG, WIRELESS_ADB, MARKED, SAVED, APP_VERSION, MAIN_BYTES, SHARE_BYTES -> { continue; }
                        default -> {}
                    }
                    if (searchKey(source.label).contains(key)) results.addView(item(R.drawable.ic_output,source.label,"값 가져오기",
                            () -> newRead(source, SimRole.usage(source.name()) ? "1" : "", source.label),arrow()));
                }
                pages(results,Destinations.PAGES.stream().filter(t -> searchKey(t.title()).contains(key))
                        .map(Destinations.Target::key).toArray(String[]::new));
                if (results.getChildCount() == 0) results.addView(text("일치하는 설정이 없어요.",BODY,MUTED));
            }
        });
    }

    private String searchKey(String label) { return ActionSearch.key(label); }

    private void addActionSearch(LinearLayout page, LinearLayout catalog) {
        var box = (TextInputLayout) getLayoutInflater().inflate(R.layout.text_field,page,false);
        box.setHintEnabled(false);
        box.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_FILLED);
        box.setBoxBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainerHigh));
        box.setBoxCornerRadii(dp(30),dp(30),dp(30),dp(30));
        box.setBoxStrokeWidth(0);
        box.setBoxStrokeWidthFocused(0);
        box.setStartIconDrawable(R.drawable.ic_search);
        box.setEndIconMode(TextInputLayout.END_ICON_CLEAR_TEXT);
        var input = box.getEditText();
        input.setHint("동작 검색");
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setPaddingRelative(dp(16),dp(12),dp(16),dp(12));
        input.setOnEditorActionListener((v, id, event) -> {
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            var bars = v.getWindowInsetsController();
            if (bars != null) bars.hide(WindowInsets.Type.ime());
            return true;
        });
        page.addView(box);
        page.addView(catalog);
        var results = listColumn();
        results.setVisibility(View.GONE);
        page.addView(results);
        var apps = new ArrayList<Destinations.App>();
        class Search implements android.text.TextWatcher, Runnable {
            boolean requested, loaded;
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(android.text.Editable text) {
                input.removeCallbacks(this);
                boolean empty = searchKey(text.toString()).isEmpty();
                catalog.setVisibility(empty ? View.VISIBLE : View.GONE);
                results.setVisibility(empty ? View.GONE : View.VISIBLE);
                results.removeAllViews();
                if (!empty) input.postDelayed(this,115);
            }
            public void run() {
                String query = input.getText().toString().trim();
                if (!input.isAttachedToWindow() || searchKey(query).isEmpty()) return;
                if (!requested) {
                    requested = true;
                    Automations.IO.submit(() -> {
                        List<Destinations.App> found;
                        try { found = destinations.apps(); } catch (RuntimeException e) { found = List.of(); }
                        var available = found;
                        runOnUiThread(() -> {
                            if (!input.isAttachedToWindow()) return;
                            apps.addAll(available);
                            loaded = true;
                            input.removeCallbacks(this);
                            run();
                        });
                    });
                }
                results.removeAllViews();
                actionMatches(results,query);
                int count = 0;
                for (var app : apps) {
                    String functions = app.actions().stream().map(Destinations.Target::title)
                            .collect(java.util.stream.Collectors.joining(" "));
                    if (!ActionSearch.matches(query,app.label()+" "+app.pkg()+" "+functions)) continue;
                    if (count++ == 0) section(results,"앱");
                    if (count > 30) {
                        results.addView(text("앱 이름을 더 입력하면 결과를 좁힐 수 있어요.", BODY, MUTED));
                        break;
                    }
                    results.addView(item(R.drawable.ic_apps,app.label(),functions.isEmpty() ? "앱 열기 및 정보" : functions,
                            () -> appActions(app),arrow()));
                }
                if (results.getChildCount() == 0)
                    results.addView(text(loaded ? "일치하는 동작이 없어요." : "앱 확인 중…", BODY,MUTED));
            }
        }
        input.addTextChangedListener(new Search());
    }

    private void actionMatches(LinearLayout list, String query) {
        class Result {
            void add(int icon, String title, String keywords, Runnable action) {
                if (ActionSearch.matches(query, title + " " + keywords))
                    list.addView(item(icon,title,"",action,arrow()));
            }
        }
        var hit = new Result();
        hit.add(R.drawable.ic_apps,"앱 선택","앱 열기 실행 기능 버전 링크 카메라 알람",this::appsPicker);
        hit.add(R.drawable.ic_settings,"설정 화면 열기","설정값",this::settingsPicker);
        if (editing < 0) {
            hit.add(R.drawable.ic_play_circle,"앱 실행 변수","앱 기능",this::executionPicker);
            hit.add(R.drawable.ic_bolt,"실행 변수 실행","동작 실행", () -> runPicker(-1));
            hit.add(R.drawable.ic_code,"변수에 값 넣기","상수 숫자 참 거짓 텍스트 SIM",() -> newStep(Workflow.Kind.CONSTANT));
            hit.add(R.drawable.ic_save,"변수를 기기에 저장","저장하기",() -> newStep(Workflow.Kind.SAVE));
            hit.add(R.drawable.ic_output,"저장한 변수 가져오기","불러오기",() -> newRead(Workflow.Source.SAVED,"",""));
            hit.add(R.drawable.ic_check_circle,"기록 남기기","일 주 월 연간 상태 저장 이번 달 기록",() -> newStep(Workflow.Kind.MARK));
            hit.add(R.drawable.ic_schedule,"기록 여부 확인","일 주 월 연간 이번 달 기록",() -> newRead(Workflow.Source.MARKED,"","기록 여부"));
            hit.add(R.drawable.ic_account_tree,"만약","조건 분기 if",() -> newStep(Workflow.Kind.IF));
            hit.add(R.drawable.ic_account_tree,"아니면","조건 else",() -> selectStep(new Workflow.Step(Workflow.Kind.ELSE,"","","",false)));
            hit.add(R.drawable.ic_account_tree,"조건 끝","endif",() -> selectStep(new Workflow.Step(Workflow.Kind.END,"","","",false)));
            hit.add(R.drawable.ic_output,"결과에 표시","결과 출력 변수",() -> newStep(Workflow.Kind.OUTPUT));
            for (var role : SimRole.values())
                hit.add(R.drawable.ic_swap_horiz,role==SimRole.DATA ? "모바일 데이터 회선 지정" : role.label+" 회선 지정",role.label+" SIM 전환 변경",() -> chooseSim(-1,role));
            hit.add(R.drawable.ic_tune,"여러 설정 변경","함께 전환 켜기 끄기 다중 선택",this::batchPicker);
            hit.add(R.drawable.ic_undo,"설정 복원","앱 종료 이벤트 대기",this::restorePicker);
            hit.add(R.drawable.ic_apps,"외부 연동","서비스 " + NextLink.TITLE,this::integrationPicker);
            hit.add(R.drawable.ic_schedule,"월간 기준","초기화 날짜 시간대 사용량",this::editPeriod);
            hit.add(R.drawable.ic_sim_card,"SIM 변수 추가","회선 별칭 유심 이심",this::simVariable);
            hit.add(R.drawable.ic_sim_card,"SIM 역할 설정","SIM 메인 쉐어",this::simRoles);
            for (var source : Workflow.Source.values()) {
                switch (source) {
                    case DEVICE_FLAG, WIRELESS_ADB, MARKED, SAVED, APP_VERSION, MAIN_BYTES, SHARE_BYTES -> { continue; }
                    default -> {}
                }
                if (ActionSearch.matches(query,ActionSearch.keywords(source)))
                    list.addView(item(R.drawable.ic_output,source.label,"값 가져오기",
                            () -> newRead(source, SimRole.usage(source.name()) ? "1" : "",
                                    source.label.split(" \\(")[0]),arrow()));
            }
        }

        for (var opt : DeviceOption.values()) if (ActionSearch.matches(query,opt.label + " " + opt.id)) optionRows(list,opt);
        for (var cat : Destinations.CATEGORIES)
            if (ActionSearch.matches(query,cat.label())) list.addView(item(R.drawable.ic_settings,cat.label(),"설정 목록", () -> category(cat),arrow()));
        pages(list,Destinations.PAGES.stream().filter(t -> ActionSearch.matches(query,t.title()+" "+t.key()))
                .map(Destinations.Target::key).toArray(String[]::new));
    }

    private void category(Destinations.Category cat) {
        if (cat.label().equals("연결")) { connections(); return; }
        if (cat.label().equals("개발자 옵션")) { developerOptions(); return; }
        var list = pickerPage(cat.label());
        switch (cat.label()) {
            case "디스플레이" -> readOptions(list,Workflow.Source.BRIGHTNESS, Workflow.Source.FONT_SCALE,
                    Workflow.Source.DARK, Workflow.Source.AUTO_ROTATE, Workflow.Source.TIMEOUT);
            case "소리 및 알림" -> readOptions(list, Workflow.Source.RINGER,Workflow.Source.MUSIC,Workflow.Source.RING_VOLUME,
                    Workflow.Source.ALARM_VOLUME, Workflow.Source.HEADSET);
            case "배터리 및 저장공간" -> readOptions(list, Workflow.Source.BATTERY, Workflow.Source.CHARGING, Workflow.Source.POWER_SAVE);
            case "개인정보 및 보안" -> readOptions(list,Workflow.Source.GPS);
            case "일반 관리" -> readOptions(list, Workflow.Source.AUTO_TIME, Workflow.Source.AUTO_ZONE,
                    Workflow.Source.HOUR,Workflow.Source.MINUTE,Workflow.Source.DAY,Workflow.Source.NEW_MONTH);
        }
        var keys = List.of(cat.pages());
        boolean header = false;
        for (var opt : DeviceOption.values()) if (keys.contains(opt.page)) {
            if (!header) { section(list,"설정 제어 · Shizuku"); header = true; }
            optionRows(list,opt);
        }
        pages(list,cat.pages());
        if (list.getChildCount() == 0) list.addView(text("이 기기에서 지원하는 화면이 없어요.", BODY, MUTED));
    }

    private void optionRows(LinearLayout list, DeviceOption opt) {
        int icon = opt == DeviceOption.USB ? R.drawable.ic_usb : opt == DeviceOption.WIRELESS ? R.drawable.ic_adb : R.drawable.ic_power_settings_new;
        Runnable add = () -> executionPage(new Workflow.Step(Workflow.Kind.ACTION,opt.label,opt.id,"",false));
        list.addView(item(icon,opt.label,editing < 0 ? "값 가져오기 · 켜기/끄기" : "켜기/끄기", () -> {
            if (editing >= 0) { add.run(); return; }
            var form = pickerPage(opt.label);
            form.addView(group(item(R.drawable.ic_play_circle, "실행 변수 추가", "", add, arrow()),
                    item(R.drawable.ic_visibility, "켜짐 상태 가져오기", "",
                            () -> newRead(Workflow.Source.DEVICE_FLAG,opt.id,opt.label + " 켜짐"), arrow())));
        },arrow()));
    }

    private void batchPicker() {
        var form = listColumn();
        var mode = choices(form, "동작", List.of("함께 전환","모두 켜기","모두 끄기"),0);
        var summary = text("모두 꺼져 있을 때만 켜고, 하나라도 켜져 있으면 모두 꺼요.",BODY,MUTED);
        form.addView(summary);
        mode.setOnItemClickListener((a,b,i,id) -> { mode.setTag(i); summary.setVisibility(i==0 ? View.VISIBLE : View.GONE); });
        var selection = new LinkedHashSet<DeviceOption>();
        for (var opt : DeviceOption.values()) {
            var check = new com.google.android.material.checkbox.MaterialCheckBox(this);
            check.setText(opt.label);
            check.setMinimumHeight(dp(48));
            check.setOnCheckedChangeListener((v,checked) -> { if (checked) selection.add(opt); else selection.remove(opt); });
            form.addView(check);
        }
        settingsPage("여러 설정 변경",form,"추가",() -> {
            if (selection.isEmpty()) { toast("변경할 설정을 선택하세요."); return; }
            var changed = new ArrayList<>(steps);
            int at = insertion;
            String value = List.of("","on","off").get((int)mode.getTag());
            for (var opt : selection) {
                String name = Program.unique(changed,opt.label);
                changed.add(at++,new Workflow.Step(Workflow.Kind.ACTION,name,opt.id,value,false));
                changed.add(at++,new Workflow.Step(Workflow.Kind.RUN,name,"","",false));
            }
            if (commitChecked(changed)) settings.popTo(0);
        });
    }

    // Gallery files only contain parameter presets. The picker, editor and automation
    // store continue to own app selection, execution and explicit enablement.
    private KitFile exporting;
    private final androidx.activity.result.ActivityResultLauncher<String[]> importKit = registerForActivityResult(
            new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(), uri -> {
                if (uri!=null) mutate(() -> KitFile.read(this,uri), preset -> {
                    var body = formColumn();
                    body.addView(item(R.drawable.ic_info,preset.title(),"사용자 킷 · "+preset.author()+"\n"+preset.description(),null,null));
                    body.addView(text(preset.sim() ? "SIM 자동 전환" : "앱별 디버깅 일시 중지",TITLE,INK));
                    body.addView(text(preset.summary(),BODY,INK));
                    body.addView(text("작성자 정보는 검증되지 않았어요. 내 킷에 보관해도 단축어나 자동화가 실행되지 않아요.",BODY,MUTED));
                    settingsPage("킷 가져오기",body,"보관",() -> storeKit(preset));
                }, error -> toast("지원하는 AutoFlow 킷 파일인지 확인하세요. 최대 8KB예요."));
            });
    private final androidx.activity.result.ActivityResultLauncher<String> exportKit = registerForActivityResult(
            new androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"), uri -> {
                var file = exporting;
                exporting = null;
                if (uri==null) return;
                if (file==null) { toast("킷을 다시 선택해 주세요."); return; }
                mutate(() -> { file.write(this,uri); return true; }, ok -> toast("킷 파일을 저장했어요."),error -> toast("파일에 저장하지 못했어요."));
            });

    private void storeKit(KitFile kit) {
        try {
            kit.store(this,true);
            settings.pop();
            kitQuery = ""; kitFilter = 3;
            refresh(true);
            toast("추천의 내 킷에 보관했어요.");
        } catch (IllegalArgumentException e) { toast(e.getMessage()); }
    }
    private void exportPreset(KitFile kit) {
        exporting = kit;
        exportKit.launch(kit.sim() ? "SIM.autoflow.json" : "Debug.autoflow.json");
    }
    private void sharePreset(KitFile kit) {
        var body = formColumn();
        body.addView(text("이름·작성자·설명과 아래 설정만 포함해요. 대상 앱, SIM 번호, 권한, 인증 정보는 포함하지 않아요.",BODY,MUTED));
        var title = field(body,"킷 이름",kit.title(),List.of());
        var author = field(body,"작성자","사용자",List.of());
        var description = field(body,"짧은 설명",kit.description(),List.of());
        body.addView(item(R.drawable.ic_tune,"공유할 설정",kit.summary(),null,null));
        Consumer<Boolean> submit = export -> {
            try {
                var file = kit.named(input(title),input(author),input(description));
                if (export) exportPreset(file); else storeKit(file);
            } catch (IllegalArgumentException e) { toast(e.getMessage()); }
        };
        body.addView(action("JSON 파일로 내보내기",R.drawable.ic_open_in_new,false,() -> submit.accept(true)));
        settingsPage("킷 공유",body,"보관",() -> submit.accept(false));
    }
    private static String input(EditText field) { return field.getText().toString().trim(); }
    private String kitQuery = "";
    private int kitFilter;
    private static final List<String> KIT_FILTERS = List.of("전체","연결","기기 설정","내 킷");

    private void showKits(LinearLayout body,int width) {
        boolean split = width>=680 && getResources().getConfiguration().fontScale<=1.3f;
        var head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        var badge = text("BETA",SMALL,ON_TERTIARY_BOX);
        badge.setPadding(dp(12),dp(5),dp(12),dp(5));
        paint(badge,TERTIARY_BOX,24,24);
        head.addView(badge);
        var subtitle = text("추천 킷",TITLE,INK);
        subtitle.setPadding(dp(10),0,0,0);
        head.addView(subtitle,weight());
        head.addView(action("가져오기",R.drawable.ic_folder_open,false,
                () -> importKit.launch(new String[]{"application/json","text/plain","application/octet-stream"})));
        body.addView(head);
        var search = field(body,"킷 이름, 기능, 작성자 검색",kitQuery,List.of());
        var strip = new android.widget.HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        var filters = row();
        strip.addView(filters);
        body.addView(strip);
        var cards = column(12);
        var detail = column(12);
        if (split) {
            var grid = row();
            grid.addView(cards,weight());
            grid.addView(new View(this),dp(16),1);
            grid.addView(detail,weight());
            body.addView(grid);
        } else body.addView(cards);
        var kits = new ArrayList<>(List.of(KitFile.SIM,KitFile.DEBUG));
        kits.addAll(KitFile.shelf(this));
        Runnable renderCards = () -> {
            cards.removeAllViews();
            detail.removeAllViews();
            for (int n=0;n<filters.getChildCount();n++)
                ((com.google.android.material.chip.Chip)filters.getChildAt(n)).setChecked(n==kitFilter);
            String query = kitQuery.trim();
            for (int i=0;i<kits.size();i++) {
                var kit = kits.get(i);
                boolean user = i>=2;
                if ((kitFilter==3 && !user) || (kitFilter==1 && !kit.sim()) || (kitFilter==2 && kit.sim())) continue;
                if (!query.isEmpty() && !ActionSearch.matches(query,kit.title()+" "+kit.description()+" "+kit.author()+
                        (kit.sim() ? " SIM 데이터 전화 통화 문자 SMS 연결" : " 디버깅 USB 무선 앱 설정 Shizuku"))) continue;
                Runnable start = () -> { if (kit.sim()) simKit(kit); else debugKit(kit); };
                var card = column(10);
                card.setPadding(dp(18),dp(14),dp(16),dp(18));
                paint(card,SURFACE,24,24);
                var header = row();
                header.setGravity(Gravity.CENTER_VERTICAL);
                header.addView(symbol(kit.sim() ? R.drawable.ic_swap_horiz : R.drawable.ic_adb,PRIMARY,28));
                var by = text((user ? "사용자 · " : "개발자 · ")+kit.author(),SMALL,MUTED);
                by.setPadding(dp(12),0,0,0);
                header.addView(by,weight());
                var add = iconButton(R.drawable.ic_add,kit.title()+" 만들기",v -> start.run());
                paint(add,PRIMARY_BOX,24,24);
                add.setIconTint(ColorStateList.valueOf(ON_CONTAINER));
                header.addView(add);
                card.addView(header);
                card.addView(text(kit.title(),TextAppearance_Material3_TitleLarge,INK));
                card.addView(text(kit.description(),BODY,MUTED));
                card.addView(text(kit.sim() ? "연결   ·   "+SimRole.labels(new java.util.TreeSet<>(kit.limits().keySet())) :
                        "기기 설정   ·   앱을 열 때",SMALL,PRIMARY));
                Runnable details = () -> {
                    var panel = split ? detail : formColumn();
                    panel.removeAllViews();
                    if (split) {
                        panel.setPadding(dp(20),dp(20),dp(20),dp(20));
                        paint(panel,SURFACE,24,24);
                    }
                    panel.addView(text(kit.title(),TextAppearance_Material3_TitleLarge,INK));
                    panel.addView(text(kit.description(),BODY,MUTED));
                    panel.addView(text(kit.sim() ? "SIM 자동 전환" : "앱별 디버깅 일시 중지",TITLE,INK));
                    panel.addView(text(kit.summary(),BODY,INK));
                    panel.addView(action("단축어 만들기",R.drawable.ic_add,true,start));
                    panel.addView(action("킷 내보내기",R.drawable.ic_open_in_new,false,() -> exportPreset(kit)));
                    if (user) panel.addView(action("내 킷에서 제거",R.drawable.ic_delete,false,() ->
                            new MaterialAlertDialogBuilder(this).setTitle("이 킷을 제거할까요?")
                                    .setMessage("이미 만든 단축어는 그대로 유지돼요.")
                                    .setNegativeButton("취소",null).setPositiveButton("제거",(d,w) -> {
                                        kit.store(this,false);
                                        if (!split) settings.pop();
                                        refresh(false);
                                    }).show()));
                    if (!split) settingsPage("킷 상세",panel);
                };
                card.setOnClickListener(v -> details.run());
                cards.addView(card);
                if (split && cards.getChildCount()==1) details.run();
            }
            if (cards.getChildCount()==0) cards.addView(empty("표시할 킷이 없어요","검색어를 바꾸거나 공유받은 킷 파일을 가져오세요."));
        };
        for (int i=0;i<KIT_FILTERS.size();i++) {
            int index=i;
            var chip = new com.google.android.material.chip.Chip(this);
            chip.setText(KIT_FILTERS.get(i));
            chip.setCheckable(true);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setOnClickListener(v -> { kitFilter=index; renderCards.run(); });
            var params = new LinearLayout.LayoutParams(-2,-2);
            params.setMarginEnd(dp(8));
            filters.addView(chip,params);
        }
        renderCards.run();
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(android.text.Editable e) { kitQuery=e.toString(); renderCards.run(); }
        });
        body.addView(text("베타에서는 파일로 킷을 공유해요. 새 단축어와 자동화는 미리 본 뒤 저장할 수 있어요.",BODY,MUTED));
    }

    private CheckBox kitOption(LinearLayout body,String label,boolean checked) {
        var box = new com.google.android.material.checkbox.MaterialCheckBox(this);
        box.setText(label);
        box.setChecked(checked);
        box.setMinHeight(dp(48));
        box.setTextColor(INK);
        body.addView(box);
        return box;
    }

    private void simKit(KitFile preset) {
        var body = formColumn();
        var title = field(body,"단축어 이름",preset.title(),List.of());
        var main = choices(body,"기본 → 보조 회선",List.of("SIM 1 → SIM 2","SIM 2 → SIM 1"),1);
        body.addView(text("기기에서 실제 SIM 번호를 확인하세요. 데이터 전용 회선이라면 전화와 문자를 선택하지 마세요.",BODY,MUTED));
        section(body,"전환할 항목");
        var checked = new java.util.EnumMap<SimRole,CheckBox>(SimRole.class);
        var inputs = new java.util.EnumMap<SimRole,List<EditText>>(SimRole.class);
        for (var r : SimRole.values()) {
            var panel = column(8);
            panel.setPadding(dp(14),dp(8),dp(14),dp(14));
            paint(panel,SURFACE,22,22);
            var flag = kitOption(panel,switch (r) {
                case DATA -> "모바일 데이터"; case VOICE -> "전화 · 발신 통화 시간"; case SMS -> "문자 · 발신 SMS 건수";
            },preset.limits().containsKey(r));
            checked.put(r,flag);
            var values = preset.limits().getOrDefault(r,r==SimRole.DATA ? new Kit.Limits("15","100") : new Kit.Limits("",""));
            var box = column(12);
            var a = field(box,"기본 한도 ("+r.unit+")",values.main(),List.of());
            var b = field(box,"보조 한도 ("+r.unit+")",values.other(),List.of());
            for (var input : List.of(a,b)) input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                    (r==SimRole.SMS ? 0 : android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL));
            inputs.put(r,List.of(a,b));
            if (r!=SimRole.DATA) box.addView(text("실험 기능 · Android 15 이상, 양쪽 회선 지원 및 기록 권한 필요. 기기 기록과 통신사 집계는 다를 수 있어요."+
                    (r==SimRole.SMS ? " MMS·RCS 제외" : " 발신 시간 기준"),BODY,MUTED));
            box.setVisibility(flag.isChecked() ? View.VISIBLE : View.GONE);
            panel.addView(box);
            body.addView(panel);
        }
        var linkBox = column(8);
        var link = choices(linkBox,"여러 항목의 전환 조건",List.of("각각 한도에 도달할 때","하나라도 도달하면 함께","모두 도달하면 함께"),preset.link().ordinal());
        body.addView(linkBox);
        Runnable update = () -> linkBox.setVisibility(checked.values().stream().filter(CheckBox::isChecked).count()>1 ? View.VISIBLE : View.GONE);
        checked.forEach((r,flag) -> flag.setOnCheckedChangeListener((button,on) -> {
            var parent = (LinearLayout)flag.getParent();
            parent.getChildAt(1).setVisibility(on ? View.VISIBLE : View.GONE);
            update.run();
        }));
        update.run();
        var finish = choices(body,"보조 한도 도달 후",List.of("기본 회선으로 복귀","현재 회선 유지","변경 없이 결과 표시"),preset.finish().ordinal());
        section(body,"월간 초기화");
        var day = field(body,"매월 초기화일 (1~31)",String.valueOf(preset.day()),List.of());
        day.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        var time = field(body,"시각 (24시간)",String.format(Locale.ROOT,"%02d:%02d",preset.minute()/60,preset.minute()%60),List.of());
        var zone = field(body,"시간대",preset.zone().getId(),List.of("Asia/Seoul","UTC"));
        body.addView(text("새 주기 첫 점검에서 선택한 항목을 기본 회선으로 되돌려요. 데이터만 선택하면 스마트 감지, 그 외에는 15분 간격으로 확인해요.",BODY,MUTED));
        settingsPage("SIM 자동 전환",body,"다음",() -> {
            try {
                var limits = new java.util.EnumMap<SimRole,Kit.Limits>(SimRole.class);
                for (var r : SimRole.values()) if (checked.get(r).isChecked()) {
                    var fields = inputs.get(r);
                    limits.put(r,new Kit.Limits(input(fields.get(0)),input(fields.get(1))));
                }
                if (limits.isEmpty()) { toast("전환할 항목을 선택하세요."); return; }
                if (!input(time).matches("[0-2][0-9]:[0-5][0-9]")) { toast("시각을 00:00 형식으로 입력하세요."); return; }
                var clock = java.time.LocalTime.parse(input(time));
                var billing = new Billing(1+(int)main.getTag(),Integer.parseInt(input(day)),clock.toSecondOfDay()/60,java.time.ZoneId.of(input(zone)));
                var mode = limits.size()==1 ? Kit.Link.INDEPENDENT : Kit.Link.values()[(int)link.getTag()];
                var end = Kit.Finish.values()[(int)finish.getTag()];
                var file = new KitFile(input(title),preset.author(),preset.description(),limits,mode,end,
                        billing.day(),billing.minute(),billing.zone(),false,false,false);
                reviewKit(file,Kit.sim(billing,limits,mode,end));
            } catch (java.time.DateTimeException | NumberFormatException e) { toast("날짜, 시각과 시간대를 확인하세요."); }
            catch (IllegalArgumentException e) { toast(e.getMessage()); }
        });
    }

    private void debugKit(KitFile preset) {
        var body = formColumn();
        var title = field(body,"단축어 이름",preset.title(),List.of());
        var apps = new ArrayList<String>();
        var pick = action("대상 앱 선택",R.drawable.ic_apps,false,() -> {});
        var primary = column(8);
        pick.setOnClickListener(v -> appsPicker(apps,"",selected -> {
            apps.clear(); apps.addAll(selected);
            pick.setText(appSummary(apps));
            primary.removeAllViews();
            var labels = new ArrayList<String>();
            for (var pkg : apps) labels.add(destinations.label(pkg));
            var initial = List.copyOf(apps);
            var choice = choices(primary,"수동 실행 시 열 앱",labels,0);
            choice.setOnItemClickListener((parent,view,i,id) -> {
                choice.setTag(i);
                apps.remove(initial.get(i)); apps.add(0,initial.get(i));
                pick.setText(appSummary(apps));
            });
        }));
        body.addView(pick);
        body.addView(primary);
        section(body,"앱을 연 동안 끌 설정");
        var flags = column(0);
        var usb = kitOption(flags,"USB 디버깅",preset.usb());
        var wireless = kitOption(flags,"무선 디버깅",preset.wireless());
        var next = kitOption(flags,"Shizuku-Next 일시 중지",preset.next());
        Runnable available = () -> {
            next.setEnabled(usb.isChecked() && wireless.isChecked());
            if (!next.isEnabled()) next.setChecked(false);
        };
        usb.setOnCheckedChangeListener((v,b) -> available.run());
        wireless.setOnCheckedChangeListener((v,b) -> available.run());
        available.run();
        body.addView(flags);
        body.addView(text("실행하면 선택한 디버깅 설정이 실제로 꺼져 연결이 끊길 수 있어요. 백그라운드에서는 유지하고, 마지막 앱의 종료가 확인되면 복원을 시도해요. 기기에 따라 종료 감지와 재연결이 늦을 수 있어요.",BODY,MUTED));
        boolean listed = false;
        for (var rule : automation.rules.all()) if (rule.app()) for (var existing : library)
            if (existing.id().equals(rule.shortcutId()) && RestorePolicy.configured(existing.steps()) && DeviceOption.debug(Program.targets(existing.steps()))) {
                if (!listed) section(body,"기존 자동화에서 대상 앱 변경");
                listed = true;
                body.addView(item(R.drawable.ic_apps,existing.title(),appSummary(rule.packages()),() -> configure(existing,rule),arrow()));
            }
        settingsPage("디버깅 일시 중지",body,"다음",() -> {
            try {
                var plan = Kit.debug(apps,usb.isChecked(),wireless.isChecked(),next.isChecked());
                var file = new KitFile(input(title),preset.author(),preset.description(),java.util.Map.of(),Kit.Link.INDEPENDENT,
                        Kit.Finish.RETURN,1,0,SimPolicy.ZONE,usb.isChecked(),wireless.isChecked(),next.isChecked());
                reviewKit(file,plan);
            } catch (IllegalArgumentException e) { toast(e.getMessage()); }
        });
    }

    private void reviewKit(KitFile file,Kit.Plan plan) {
        var body = formColumn();
        String details;
        if (file.sim()) {
            var billing = Billing.of(plan.steps());
            details = "기본 SIM "+billing.main()+" → 보조 SIM "+billing.share()+"\n"+file.summary()+"\n"+plan.trigger().label();
        } else {
            var names = new ArrayList<String>();
            for (var app : plan.apps()) names.add(destinations.label(app));
            details = file.summary()+"\n수동 실행 · "+names.get(0)+"\n자동 감지 · "+String.join(", ",names);
        }
        body.addView(item(file.sim() ? R.drawable.ic_swap_horiz : R.drawable.ic_adb,file.title(),details,null,null));
        body.addView(text(file.sim() ? "실행할 때만 선택한 기본 회선이 바뀔 수 있어요. 두 회선의 서비스와 요금제를 확인하세요." : "앱 감지 후 설정이 바뀌므로 첫 안내가 잠시 표시될 수 있어요. 앱에 따라 동작이 달라요.",BODY,MUTED));
        String rights = file.sim() ? "Shizuku" + (file.limits().containsKey(SimRole.DATA) ? " · 데이터 통계 접근" : "") +
                (file.limits().containsKey(SimRole.VOICE) ? " · 통화 기록 및 전화" : "") +
                (file.limits().containsKey(SimRole.SMS) ? " · SMS 읽기" : "")
                : "시스템 설정 쓰기 · 통계 읽기 · 사용정보 접근 · 알림"+(file.next() ? " · Shizuku-Next 연동" : "");
        body.addView(item(R.drawable.ic_security,"실행에 필요한 접근",rights,null,null));
        body.addView(text("편집 가능한 동작 "+plan.steps().size()+"개와 꺼진 자동화 한 개를 새로 만들어요. 기존 항목은 유지돼요.",BODY,INK));
        body.addView(action("이 설정을 킷으로 공유",R.drawable.ic_open_in_new,false,() -> sharePreset(file)));
        settingsPage("생성 미리보기",body,"저장",() -> mutate(() -> {
            var cards = new ArrayList<>(shortcuts.library());
            var rules = new ArrayList<>(automation.rules.all());
            String id = java.util.UUID.randomUUID().toString();
            String name = file.title();
            var names = new java.util.HashSet<String>();
            for (var card : cards) names.add(card.title());
            if (names.contains(name)) name = LibraryActions.copyTitle(name,names);
            var card = new ShortcutStore.Shortcut(id,name,plan.steps());
            var rule = new AutomationRule(java.util.UUID.randomUUID().toString(),id,plan.trigger(),plan.apps());
            rule.validate(card.steps());
            cards.add(0,card);
            rules.add(rule);
            automation.rules.save(rules,cards);
            automation.preferences.edit().putInt("icon/"+id,file.sim()?9:5).putInt("tone/"+id,file.sim()?1:0).apply();
            return cards;
        }, cards -> {
            library = cards;
            settings.popTo(0);
            open(cards.get(0));
            toast("단축어를 만들었어요. 자동화는 꺼져 있어요.");
        },this::toast));
    }

    private void connections() {
        var list = pickerPage("설정 › 연결");
        list.addView(group(
                item(R.drawable.ic_data_usage, "데이터 사용량", "이번 달 회선별 사용량", () -> {
                    var page = pickerPage("데이터 사용량");
                    if (editing < 0) {
                        section(page, LocalSim.available(this) ? "값 가져오기 · " + getString(R.string.app_name) : "값 가져오기 · Shizuku");
                        page.addView(item(R.drawable.ic_data_usage, "이번 달 사용량", "회선 선택 · GB", () ->
                                newRead(Workflow.Source.USAGE_GB, "1", "사용량"), arrow()));
                        page.addView(item(R.drawable.ic_schedule, "월간 기준", Billing.of(steps).periodLabel(),
                                this::editPeriod, arrow()));
                    }
                    pages(page, "usage");
                }, arrow()),
                item(R.drawable.ic_sim_card, "SIM 관리자", "사용량 및 기본 회선 설정", () -> {
                    var page = pickerPage("SIM 관리자");
                    readOptions(page, Workflow.Source.DATA_SIM, Workflow.Source.VOICE_SIM, Workflow.Source.SMS_SIM,
                            Workflow.Source.MAIN_SIM,Workflow.Source.SHARE_SIM);
                    if (editing < 0) {
                        page.addView(item(R.drawable.ic_sim_card,"SIM 변수 추가","이름과 SIM 번호 지정",this::simVariable,arrow()));
                        page.addView(item(R.drawable.ic_sim_card,"SIM 역할 설정",Billing.of(steps).label("main") + " · " + Billing.of(steps).label("share"),this::simRoles,arrow()));
                        for (var role : List.of(SimRole.VOICE,SimRole.SMS))
                            page.addView(item(R.drawable.ic_data_usage,role.source.label,"이번 주기 · 기기 기록 기준",
                                    () -> newRead(role.source,"1",role.label+" 사용량"),arrow()));
                        section(page, "동작 · Shizuku");
                        for (var role : SimRole.values()) page.addView(item(R.drawable.ic_swap_horiz,
                                role==SimRole.DATA ? "모바일 데이터 회선 지정" : role.label+" 회선 지정",
                                role==SimRole.DATA ? "통화와 문자 회선 유지" : "실험 기능 · 두 SIM 모두 지원 필요",
                                () -> chooseSim(-1,role), arrow()));
                    }
                    pages(page, "network");
                }, arrow())));
        readOptions(list, Workflow.Source.WIFI, Workflow.Source.MOBILE_ENABLED, Workflow.Source.AIRPLANE,
                Workflow.Source.ONLINE, Workflow.Source.METERED, Workflow.Source.VPN);
        pages(list, Destinations.CATEGORIES.get(0).pages());
    }

    private void readOptions(LinearLayout list, Workflow.Source... values) {
        if (editing >= 0) return;
        section(list, "값 가져오기");
        for (var value : values) list.addView(item(R.drawable.ic_output, value.label, "", () ->
                newRead(value, "", value.label.split(" \\(")[0]), arrow()));
    }

    private void pages(LinearLayout list, String... keys) {
        boolean first = true;
        for (String key : keys) for (var target : Destinations.PAGES) {
            if (!target.key().equals(key)) continue;
            var step = new Workflow.Step(Workflow.Kind.OPEN, target.title(), key, "", false);
            try { destinations.resolve(step); } catch (RuntimeException unavailable) { continue; }
            if (first) { section(list, "설정 화면 열기"); first = false; }
            list.addView(item(R.drawable.ic_open_in_new, target.title(), "", () -> executionPage(step), arrow()));
        }
    }

    private void appsPicker() { appsPicker(List.of(), "", null); }

    private void appsPicker(List<String> initial, String required, Consumer<List<String>> select) {
        var parent = formColumn();
        var checked = new LinkedHashSet<>(initial);
        var apply = select == null ? null : action("적용", R.drawable.ic_check, true, () -> {
            if (checked.isEmpty()) { toast("앱을 하나 이상 선택하세요."); return; }
            settings.pop();
            select.accept(List.copyOf(checked));
        });
        settings.push("앱 선택", parent, apply, false);
        Runnable count = () -> {
            if (apply == null) return;
            apply.setText(checked.isEmpty() ? "적용" : checked.size() + "개 적용");
            apply.setEnabled(!checked.isEmpty());
        };
        count.run();
        var apps = new ArrayList<Destinations.App>();
        var search = field(parent, "앱 검색", "", List.of());
        var loading = text("사용 가능한 동작을 확인하는 중…", BODY, MUTED);
        parent.addView(loading);
        var results = new android.widget.ListView(this);
        // ListView draws this space between rows only, including after filtering.
        results.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        results.setDividerHeight(getResources().getDimensionPixelSize(R.dimen.list_item_gap));
        results.setNestedScrollingEnabled(true);
        parent.addView(results, new LinearLayout.LayoutParams(-1, 0, 1));
        List<Destinations.App> filtered = new ArrayList<>();
        var adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return filtered.size(); }
            @Override public Destinations.App getItem(int i) { return filtered.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View recycled, android.view.ViewGroup parent) {
                var app = getItem(i);
                var box = select == null ? null : new com.google.android.material.checkbox.MaterialCheckBox(MainActivity.this);
                boolean fixed = required.equals(app.pkg());
                if (box != null) {
                    box.setChecked(checked.contains(app.pkg()));
                    box.setEnabled(!fixed);
                    box.setFocusable(false);
                    box.setClickable(false);
                }
                var result = item(R.drawable.ic_apps, app.label(),
                        select == null ? app.actions().stream().map(Destinations.Target::title).collect(java.util.stream.Collectors.joining(" · "))
                                : fixed ? "기본 실행 앱 · 항상 포함" : app.pkg(),
                        () -> {
                            if (select == null) { appActions(app); return; }
                            if (fixed) { toast("수동 실행에 지정한 기본 앱이에요."); return; }
                            if (!checked.remove(app.pkg())) checked.add(app.pkg());
                            box.setChecked(checked.contains(app.pkg()));
                            count.run();
                        }, select == null ? arrow() : box);
                ImageView image = (ImageView) result.getChildAt(0);
                try {
                    image.setImageDrawable(getPackageManager().getApplicationIcon(app.pkg()));
                    image.setImageTintList(null);
                } catch (Exception ignored) {}
                return result;
            }
        };
        results.setAdapter(adapter);
        Runnable filter = () -> {
            filtered.clear();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (var app : apps) if ((select == null || !getPackageName().equals(app.pkg())) && (app.label()+" "+app.pkg()).toLowerCase(Locale.ROOT).contains(query)) filtered.add(app);
            loading.setText("앱을 찾을 수 없습니다.");
            loading.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
            adapter.notifyDataSetChanged();
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable s) { filter.run(); }
        });
        Automations.IO.submit(() -> {
            try {
                var found = destinations.apps();
                runOnUiThread(() -> {
                    if (!isDestroyed() && parent.isAttachedToWindow()) {
                        apps.addAll(found);
                        if (select != null) {
                            for (String name : initial) if (apps.stream().noneMatch(a -> a.pkg().equals(name)))
                                apps.add(new Destinations.App(name, "앱 설치 확인", List.of()));
                            apps.sort(java.util.Comparator.comparing(a -> !initial.contains(a.pkg())));
                        }
                        filter.run();
                    }
                });
            } catch (RuntimeException error) { runOnUiThread(() -> toast(Automations.message(error))); }
        });
    }

    private void appActions(Destinations.App app) {
        var list = pickerPage(app.label());
        section(list, "앱에서 열기");
        for (var target : app.actions()) appTarget(list, app, target.title(), target.key());
        appTarget(list, app, "앱 열기", "launch");
        list.addView(item(R.drawable.ic_language, "앱 링크로 열기", "지원되는 HTTPS 링크 확인", () -> linkPage(app), arrow()));
        section(list, "설정 화면 열기");
        appTarget(list, app, "앱 정보", "details");
        appTarget(list, app, "알림 설정", "notify");
        if (editing < 0) {
            section(list, "값 가져오기");
            list.addView(item(R.drawable.ic_info, "앱 버전", "텍스트", () ->
                    newRead(Workflow.Source.APP_VERSION, app.pkg(), "앱 버전"), arrow()));
        }
    }

    private void linkPage(Destinations.App app) {
        var form = formColumn();
        String previous = editing >= 0 && steps.get(editing).second().equals("link") ? steps.get(editing).first() : "";
        var input = field(form, "HTTPS 링크", previous, List.of());
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        settingsPage(app.label(), form, "확인", () -> {
            var step = new Workflow.Step(Workflow.Kind.OPEN, input.getText().toString().trim(), "link", app.pkg(), false);
            try { destinations.resolve(step); }
            catch (RuntimeException error) { input.setError("이 앱이 열 수 있는 HTTPS 주소를 입력하세요."); return; }
            executionPage(step);
        });
    }

    private void appTarget(LinearLayout list, Destinations.App app, String label, String key) {
        var step = new Workflow.Step(Workflow.Kind.OPEN, label, key, app.pkg(), false);
        try { destinations.resolve(step); } catch (RuntimeException unavailable) { return; }
        list.addView(item(R.drawable.ic_open_in_new, label, "", () -> executionPage(step), arrow()));
    }

    private void executionPicker() {
        var list = pickerPage("앱 실행 변수");
        list.addView(group(
                item(R.drawable.ic_apps, "앱 실행 및 기능 선택", "앱 실행, 알람 목록, 카메라, 앱 링크 등", this::appsPicker, arrow()),
                item(R.drawable.ic_settings, "설정 화면 열기", "연결, 배터리, 디스플레이 등", this::settingsPicker, arrow())));
    }

    private void developerOptions() {
        var page = pickerPage("개발자 옵션");
        for (var opt : DeviceOption.values()) if (opt.page.equals("developer")) optionRows(page,opt);
        pages(page,"developer");
    }

    private void runPicker(int index) {
        var names = new ArrayList<String>();
        for (var step : steps.subList(0, insertion))
            if (step.kind() == Workflow.Kind.ACTION) names.add(step.first());
        if (names.isEmpty()) { info("실행 변수 없음", "이 동작보다 앞에 앱 실행 변수를 추가해 주세요."); return; }
        var list = pickerPage("실행할 변수");
        for (String name : names) list.addView(item(R.drawable.ic_bolt, name, "", () -> {
            var run = new Workflow.Step(Workflow.Kind.RUN, name, "", "", false);
            var changed = new ArrayList<>(steps);
            if (index < 0) changed.add(insertion, run); else changed.set(index, run);
            if (commitChecked(changed)) settings.popTo(0);
        }, null));
    }

    private void executionPage(Workflow.Step target) {
        var opt = DeviceOption.of(target);
        boolean wireless = opt != null;
        if (!wireless && editing >= 0 && steps.get(editing).kind() == Workflow.Kind.OPEN) {
            selectStep(target);
            return;
        }
        var form = formColumn();
        String label = opt == null ? destinations.describe(target) : opt.label;
        form.addView(text(label, TITLE, INK));
        if (wireless && (opt.bit() & DeviceOption.DEBUG) != 0)
            form.addView(text("디버깅을 끄면 ADB 연결이 끊어져요. 빠른 설정에서 직접 실행할 수 있어요.", BODY, MUTED));
        String suggested = target.second().equals("launch") ? destinations.label(target.third())
                : target.second().equals("link") ? "앱 링크" : target.first();
        boolean replacing = editing >= 0 && steps.get(editing).kind() == Workflow.Kind.ACTION;
        String original = replacing ? steps.get(editing).first() : Program.unique(steps, suggested);
        var name = field(form, "변수 이름", original, List.of());
        var modes = List.of("", "on", "off");
        var mode = opt == null ? null : choices(form, "동작", List.of("켜기/끄기", "켜기", "끄기"),
                replacing && DeviceOption.of(steps.get(editing)) != null ? modes.indexOf(steps.get(editing).third()) : 0);
        var include = new com.google.android.material.checkbox.MaterialCheckBox(this);
        include.setText("실행 동작도 함께 추가");
        include.setChecked(!replacing);
        if (!replacing) {
            form.addView(include);
            form.addView(text("해제하면 변수를 먼저 만들고 조건 안에서 실행할 수 있어요.", BODY, MUTED));
        }
        if (!wireless && editing < 0) form.addView(action("변수 없이", R.drawable.ic_add, false, () -> selectStep(target)));
        settingsPage("앱 실행 변수", form, editing < 0 ? "추가" : "적용", () -> {
            String key = name.getText().toString().trim();
            if (key.isBlank() || key.length() > 40) { name.setError("변수 이름은 1~40자입니다."); return; }
            var changed = new ArrayList<>(steps);
            String type = target.second().equals("link") ? "link:" + target.first() : target.second();
            var def = new Workflow.Step(Workflow.Kind.ACTION, key, type, mode == null ? target.third() : modes.get((int) mode.getTag()), false);
            if (replacing && RestorePolicy.launch(def) && steps.get(editing).third().equals(def.third()))
                def = def.restoring(steps.get(editing).restore());
            if (editing >= 0) changed.set(editing, def); else changed.add(insertion, def);
            if (replacing && !original.equals(key)) {
                for (int i = 0; i < changed.size(); i++) {
                    var s = changed.get(i);
                    if (s.first().equals(original) && (s.kind() == Workflow.Kind.RUN || s.kind() == Workflow.Kind.OUTPUT || s.kind()==Workflow.Kind.RESTORE))
                        changed.set(i, new Workflow.Step(s.kind(), key, s.second(), s.third(), s.reference(),s.restore()));
                }
            }
            if (include.isChecked()) changed.add(insertion + 1, new Workflow.Step(Workflow.Kind.RUN, key, "", "", false));
            if (commitChecked(changed)) settings.popTo(0);
        });
    }

    private void restorePicker() {
        var page = pickerPage("설정 복원");
        page.addView(text("먼저 같은 실행 경로에서 설정을 변경한 뒤 앱을 열도록 구성하세요. 선택한 앱 실행 바로 뒤에 복원 동작을 넣어요.",BODY,MUTED));
        for (int i=0; i<steps.size(); i++) {
            int at=i;
            var step = steps.get(i);
            if (RestorePolicy.launch(step) && step.restore()!=RestorePolicy.NONE) {
                page.addView(item(R.drawable.ic_undo,destinations.label(step.third()),step.restore().label,
                        () -> legacyRestore(at),arrow()));
            } else if (RestorePolicy.canAttach(steps,i,RestorePolicy.EXIT)) {
                var app = RestorePolicy.at(steps,i);
                var current = RestorePolicy.attached(steps,i,app);
                page.addView(item(R.drawable.ic_undo,destinations.label(app.third()),
                        (i+1) + "번째 동작 · " + current.restore().label,() -> editRestore(at),arrow()));
            }
        }
        if (page.getChildCount()==1) page.addView(text("연결할 수 있는 앱 실행이 없어요.",BODY,MUTED));
    }

    // Old shortcuts keep their existing launch attributes and approval fingerprints until edited.
    private void legacyRestore(int index) {
        var step = steps.get(index);
        var copy = new ArrayList<>(steps);
        copy.set(index,step.restoring(RestorePolicy.EXIT_NEXT));
        boolean supported;
        try { Program.check(copy,null); supported=true; } catch (IllegalArgumentException e) { supported=false; }
        restoreForm(step,supported, selected -> {
            var changed = new ArrayList<>(steps);
            changed.set(index,step.restoring(selected));
            if (commitChecked(changed)) settings.popTo(0);
        });
    }

    private void editRestore(int run) {
        var app = RestorePolicy.at(steps,run);
        if (app == null) { toast("앱 실행 동작 바로 뒤로 옮겨 주세요."); return; }
        var current = RestorePolicy.attached(steps,run,app);
        restoreForm(current,RestorePolicy.canAttach(steps,run,RestorePolicy.EXIT_NEXT),selected -> {
            var changed = new ArrayList<>(steps);
            if (run+1<changed.size() && changed.get(run+1).kind()==Workflow.Kind.RESTORE) changed.remove(run+1);
            if (selected!=RestorePolicy.NONE) changed.add(run+1,RestorePolicy.block(app,selected));
            if (commitChecked(changed)) settings.popTo(0);
        });
    }

    private void restoreForm(Workflow.Step app, boolean serviceAllowed, Consumer<RestorePolicy> apply) {
        var form = formColumn();
        var mode = app.restore();
        form.addView(text(destinations.label(app.third()),TITLE,INK));
        var timing = choices(form,"복원 시점", List.of("복원 안 함","앱을 완전히 종료할 때","직접 복원할 때"),
                mode == RestorePolicy.NONE || mode.automatic ? 1 : 2);
        var explanation = text("", BODY, MUTED);
        form.addView(explanation);
        var service = serviceAllowed || mode.pauseNext ? choices(form,"외부 연동",List.of("없음",NextLink.TITLE),mode.pauseNext?1:0) : null;
        var note = text("선택한 서비스도 일시 중지하고 설정 복원 시 함께 시작해요. 인증은 외부 연동에서 관리하세요.",BODY,MUTED);
        form.addView(note);
        Runnable update = () -> {
            int i = (int) timing.getTag();
            explanation.setText(switch (i) {
                case 1 -> "홈 이동이나 앱 전환 중에는 유지하고 종료가 확인되면 복원해요. 시스템 통계 읽기 권한이 필요해요.";
                case 2 -> "알림이나 단축어 탭에서 직접 복원할 때까지 유지해요. 직접 실행에만 사용할 수 있어요.";
                default -> "앱을 닫은 후에도 변경된 설정을 그대로 둬요.";
            });
            if (service!=null) service.setEnabled(i!=0);
            note.setVisibility(i!=0 && service!=null && (int)service.getTag()!=0 ? View.VISIBLE : View.GONE);
        };
        if (service!=null) service.setOnItemClickListener((a,b,i,id) -> { service.setTag(i); update.run(); });
        timing.setOnItemClickListener((a,b,i,id) -> { timing.setTag(i); update.run(); });
        update.run();
        settingsPage("설정 복원",form,"적용",() -> {
            boolean next = service!=null && (int)service.getTag()!=0;
            apply.accept(switch ((int)timing.getTag()) {
                case 1 -> next ? RestorePolicy.EXIT_NEXT : RestorePolicy.EXIT;
                case 2 -> next ? RestorePolicy.MANUAL_NEXT : RestorePolicy.MANUAL;
                default -> RestorePolicy.NONE;
            });
        });
    }

    private void integrationPicker() {
        var page = pickerPage("외부 연동");
        page.addView(item(R.drawable.ic_security,NextLink.TITLE,
                NextLink.configured(this) ? "연결 관리" : "인증 토큰 등록", this::nextToken,arrow()));
        page.addView(text("연동은 직접 선택한 복원 동작에만 적용돼요. 두 디버깅 설정을 모두 끄는 경우에 사용할 수 있어요.",BODY,MUTED));
        page.addView(item(R.drawable.ic_undo,"설정 복원","연동할 앱 실행 선택",this::restorePicker,arrow()));
    }

    private void holdRow(LinearLayout body) {
        var hold = new SettingHold(this);
        if (hold.active() && (selectedId == null || hold.belongsTo(selectedId)))
            body.addView(group(item(R.drawable.ic_undo, "유지 중인 설정", hold.status(),
                this::reviewHold, arrow())));
    }

    private void reviewHold() {
        var hold = new SettingHold(this);
        if (!hold.active()) { toast("유지 중인 설정이 없어요."); return; }
        String id = hold.currentId();
        var form = formColumn();
        form.addView(group(item(R.drawable.ic_undo, "현재 상태", hold.status(), null, null)));
        form.addView(text("직접 복원하면 앱을 닫기 전에도 원래 값으로 돌려요. 사용 중인 앱이 있다면 먼저 작업을 마치세요.", BODY, MUTED));
        form.addView(action("지금 복원", R.drawable.ic_undo, true, () -> {
            settings.pop();
            run(() -> hold.resolve(id, true), this::toast, this::toast);
        }));
        form.addView(action("기록 지우기", R.drawable.ic_delete, false, () -> new MaterialAlertDialogBuilder(this)
                .setTitle("복원하지 않고 끝낼까요?")
                .setMessage("현재 설정을 그대로 두고 종료 확인을 멈춰요. 일시 중지한 Shizuku-Next는 직접 시작해야 해요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("기록 지우기", (a, b) -> {
                    settings.pop();
                    run(() -> hold.resolve(id, false), this::toast, this::toast);
                }).show()));
        settingsPage("유지 중인 설정", form);
    }

    private void nextToken() {
        if (new SettingHold(this).active()) { toast("설정을 복원한 뒤 연동을 변경하세요."); return; }
        var form = formColumn();
        form.addView(text("Shizuku-Next의 인텐트 화면에서 인증 토큰을 복사해 이곳에 붙여 넣으세요. 인증은 켜 두세요. 이 기기에 암호화해 보관하고, 연동을 선택한 단축어에서만 중지와 시작을 요청해요.", BODY, MUTED));
        var token = field(form, "인증 토큰", "", List.of());
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setSaveEnabled(false);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        token.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        if (NextLink.configured(this)) form.addView(action("연동 해제", R.drawable.ic_delete, false, () -> {
            settings.pop();
            run(() -> { NextLink.clear(this); return "연동을 해제했어요."; }, this::toast, this::toast);
        }));
        int secure = android.view.WindowManager.LayoutParams.FLAG_SECURE;
        boolean alreadySecure = (getWindow().getAttributes().flags & secure) != 0;
        getWindow().addFlags(secure);
        token.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) {}
            public void onViewDetachedFromWindow(View view) {
                token.setText("");
                if (!alreadySecure && !isDestroyed()) getWindow().clearFlags(secure);
            }
        });
        settingsPage("Shizuku-Next 연동", form, "저장", () -> {
            String value = token.getText().toString().trim();
            if (value.isEmpty()) { token.setError("토큰을 입력하세요."); return; }
            token.setText("");
            settings.pop();
            run(() -> { NextLink.save(this, value); return "토큰을 저장했어요. 실행 시 연결을 확인해요."; },
                    this::toast, error -> toast("토큰을 저장하지 못했어요. Shizuku-Next 설치와 서명을 확인하세요."));
        });
    }

    private boolean requireSessionNotification(List<Workflow.Step> program) {
        return !RestorePolicy.configured(program) || requireNotification();
    }

    private boolean requireNotification() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 819);
            toast("백그라운드 작업을 확인할 수 있도록 알림을 허용한 뒤 다시 눌러 주세요.");
            return false;
        }
        return true;
    }

    private String restoreWarning(List<Workflow.Step> program) {
        if (!RestorePolicy.configured(program)) return "";
        String summary = "\n\n홈이나 다른 앱으로 이동해도 설정을 유지해요. 종료가 확인되지 않으면 알림에서 직접 복원하세요.";
        if (program.stream().anyMatch(s -> s.restore().pauseNext))
            summary += "\nShizuku-Next가 일시 중지되어 연결이 필요한 동작은 보류될 수 있어요.";
        return summary;
    }

    private void checkReviewIntent(Intent intent) {
        if (intent!=null && UpdateJob.OPEN.equals(intent.getAction())) {
            intent.setAction(null);
            if (settings.top()==null && !dirty()) { navigate(3); updates(); }
            return;
        }
        if (intent != null && AutomationNotifications.OPEN.equals(intent.getAction())) {
            intent.setAction(null);
            if (settings.top() == null && !dirty()) navigate(2);
            return;
        }
        if (intent != null && RestoreService.REVIEW.equals(intent.getAction())) {
            intent.setAction(null);
            if (new SettingHold(this).active()) reviewHold();
            else if (watcher.any() || SmartMonitor.any(this)) navigate(2);
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        checkReviewIntent(intent);
    }

    private void usageSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null)));
        } catch (RuntimeException unavailable) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
            catch (RuntimeException ignored) { toast("Android 설정에서 사용정보 접근을 확인하세요."); }
        }
    }

    private void toggleWatch(ShortcutStore.Shortcut s, AutomationRule rule) {
        if (busy) return;
        if (watcher.on(rule.id())) {
            run(() -> { watcher.disable(rule.id()); return null; }, ignored ->
                toast(new SettingHold(this).active() ? "감지를 껐어요. 유지 중인 설정은 종료 시 복원돼요." : "앱 실행 감지를 껐어요."), this::toast);
            return;
        }
        if (!automation.shortcutEnabled(s.id())) { toast(ShortcutAccess.HINT); return; }
        if (dirty() && s.id().equals(selectedId)) { toast("동작을 저장한 후 앱 감지를 켜세요."); return; }
        if (!AppWatch.allowed(this)) {
            new MaterialAlertDialogBuilder(this).setTitle("사용정보 접근 허용")
                    .setMessage("선택한 앱이 열렸는지 확인하는 데 필요해요. 앱 사용 이력은 저장하지 않아요. Android 설정에서 AutoFlow를 허용한 뒤 다시 켜세요.")
                    .setPositiveButton("설정 열기", (d,i) -> usageSettings()).setNegativeButton("취소",null).show();
            return;
        }
        if (!requireNotification()) return;
        String target = rule.packages().stream().map(destinations::label).collect(java.util.stream.Collectors.joining(", "));
        var details = new StringBuilder(target + " 앱을 열거나 복귀하면 ‘" + displayName(s) + "’ 단축어를 실행해요. 다른 앱은 자동으로 열지 않아요.");
        for (var t : Program.targets(s.steps())) {
            var opt = DeviceOption.of(t);
            if (opt != null) details.append("\n").append(opt.label).append(" · ").append(DeviceOption.mode(t));
        }
        if (rule.packages().size() > 1 && RestorePolicy.configured(s.steps()))
            details.append("\n선택한 앱 중 실제로 열었던 앱을 모두 종료하면 복원해요.");
        details.append("\n\n실행을 감지하기 전에 첫 화면이 나타날 수 있어요. 감지 중에는 알림을 표시해요.")
                .append(restoreWarning(s.steps()));
        new MaterialAlertDialogBuilder(this).setTitle("앱을 열 때 자동 실행할까요?")
                .setMessage(details).setNegativeButton("취소", null).setPositiveButton("감지 켜기", (d,i) ->
                    run(() -> { watcher.enable(rule, s); return null; }, ok -> toast(target + " 실행을 감지해요."), this::toast)).show();
    }

    private void pinDialog(ShortcutStore.Shortcut shortcut) {
        if (busy) return;
        if (dirty() && shortcut.id().equals(selectedId)) { toast("작업을 저장한 후 바로가기를 추가하세요."); return; }
        if (!HomePolicy.eligible(shortcut.steps()) || !requireSessionNotification(shortcut.steps())) return;
        var pins = new HomePins(this);
        try {
            var own = pins.face(shortcut, false);
            var app = HomePolicy.launcher(shortcut.steps()).isEmpty() ? null : pins.face(shortcut, true);
            boolean linked = pins.pinned(shortcut.id());
            var body = column(10);
            body.setPadding(dp(22), dp(16), dp(22), dp(6));
            var preview = column(6);
            preview.setGravity(Gravity.CENTER_HORIZONTAL);
            var icon = new ImageView(this);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            preview.addView(icon, new LinearLayout.LayoutParams(dp(58), dp(58)));
            var name = text("", TITLE, INK);
            name.setGravity(Gravity.CENTER);
            preview.addView(name);
            body.addView(preview);
            var useApp = new MaterialSwitch(this);
            useApp.setContentDescription("앱 아이콘과 이름 사용");
            useApp.setMinimumHeight(dp(48));
            useApp.setChecked(pins.appStyle(shortcut));
            Runnable update = () -> {
                var face = useApp.isChecked() && app != null ? app : own;
                icon.setImageIcon(face.icon());
                name.setText(face.title());
            };
            useApp.setOnCheckedChangeListener((v, enabled) -> update.run());
            update.run();
            if (app != null) body.addView(group(item(0, "앱 아이콘과 이름 사용", "", useApp::toggle, useApp)));
            String details = "누르면 AutoFlow의 ‘" + shortcut.title() + "’ 단축어가 바로 실행돼요.";
            var targets = Program.targets(shortcut.steps());
            for (var target : targets) {
                var opt = DeviceOption.of(target);
                if (opt != null) details += "\n" + opt.label + " · " + DeviceOption.mode(target);
                else if (target.restore() != RestorePolicy.NONE)
                    details += "\n설정 복원 · " + target.restore().label;
            }
            if (DeviceOption.debug(targets)) details += "\n디버깅을 끄면 ADB 연결이 끊어져요.";
            details += restoreWarning(shortcut.steps());
            if (app != null) details += "\n\n원래 앱 아이콘은 그대로 유지돼요. 홈 앱이 AutoFlow 배지를 표시할 수 있어요.";
            body.addView(text(details, BODY, MUTED));
            var pane = new ScrollView(this);
            pane.addView(body);
            new MaterialAlertDialogBuilder(this).setTitle(linked ? "홈 화면 바로가기 업데이트" : "홈 화면에 추가")
                    .setView(pane).setNegativeButton("취소", null)
                    .setPositiveButton(linked ? "업데이트" : "계속", (dialog, which) -> {
                        try {
                            if (pins.request(shortcut, useApp.isChecked())) toast("바로가기를 업데이트했어요.");
                        } catch (Exception e) { info("바로가기 확인", Automations.message(e)); }
                    }).show();
        } catch (Exception error) { info("바로가기 확인", "홈 화면과 대상 앱의 설치 상태를 확인하세요."); }
    }

    private void tileOption(LinearLayout body, ShortcutStore.Shortcut shortcut) {
        var control = new MaterialSwitch(this);
        boolean connected = Tiles.index(this, shortcut.id()) >= 0;
        var targets = Program.targets(shortcut.steps());
        boolean wireless = DeviceOption.debug(targets);
        String detail = shortcut.writesSim() ? "잠금 해제 후 실행 확인 · 길게 눌러 앱 열기" :
                Tiles.related(targets) ? "탭하여 실행 · 길게 눌러 관련 설정 열기" : "탭하여 실행 · 길게 눌러 앱 열기";
        control.setChecked(connected);
        control.setEnabled(!busy);
        control.setContentDescription("빠른 설정창 항목 추가");
        control.setOnClickListener(v -> {
            control.setChecked(connected);
            if (connected) {
                Tiles.remove(this, shortcut.id());
                refresh(false);
                return;
            }
            Runnable request = () -> Tiles.request(this, shortcut, msg -> {
                if (!isDestroyed() && !isFinishing()) { toast(msg); refresh(false); }
            });
            if (!requireSessionNotification(shortcut.steps())) return;
            if (!wireless && !RestorePolicy.configured(shortcut.steps()) && !shortcut.writesSim()) request.run();
            else new MaterialAlertDialogBuilder(this).setTitle("설정 타일 추가")
                    .setMessage(shortcut.writesSim() ? SimAction.confirm(shortcut.steps()) :
                            DeviceOption.labels(DeviceOption.mask(targets)) + "\n잠금 해제 후 타일을 누르면 선택한 설정을 변경해요."
                            + (wireless ? " 디버깅을 끄면 ADB 연결이 끊어져요." : "") + restoreWarning(shortcut.steps()))
                    .setPositiveButton("계속", (d,i) -> request.run()).setNegativeButton("취소", null).show();
        });
        body.addView(group(item(R.drawable.ic_dashboard, "빠른 설정창 항목 추가", detail, control::performClick, control)));
    }

    private void variablePicker() {
        var page = pickerPage("변수");
        page.addView(group(
                item(R.drawable.ic_play_circle, "앱 실행 변수", "앱과 앱 기능 선택", this::executionPicker, arrow()),
                item(R.drawable.ic_bolt, "실행 변수 실행", "앞에서 만든 실행 변수 사용", () -> runPicker(-1), arrow()),
                item(R.drawable.ic_code, "변수에 값 넣기", "숫자, 참/거짓, 텍스트, SIM", () -> newStep(Workflow.Kind.CONSTANT), arrow()),
                item(R.drawable.ic_check_circle, "기록 남기기", "초기화 주기 선택", () -> newStep(Workflow.Kind.MARK), arrow()),
                item(R.drawable.ic_schedule, "기록 여부 확인", "선택한 주기에 기록을 남겼는지 확인", () ->
                        newRead(Workflow.Source.MARKED, "", "기록 여부"), arrow()),
                item(R.drawable.ic_save, "변수를 기기에 저장", "", () -> newStep(Workflow.Kind.SAVE), arrow()),
                item(R.drawable.ic_output, "저장한 변수 가져오기", "", () -> newRead(Workflow.Source.SAVED, "", ""), arrow())));
    }

    private void conditionPicker() {
        var page = pickerPage("조건");
        page.addView(group(
                item(R.drawable.ic_account_tree, "만약", "조건 끝이 함께 추가됩니다.", () -> newStep(Workflow.Kind.IF), arrow()),
                item(R.drawable.ic_account_tree, "아니면", "", () -> selectStep(new Workflow.Step(Workflow.Kind.ELSE, "", "", "", false)), null),
                item(R.drawable.ic_account_tree, "조건 끝", "", () -> selectStep(new Workflow.Step(Workflow.Kind.END, "", "", "", false)), null)));
    }

    private void selectStep(Workflow.Step step) {
        if (saveStep(editing, step)) settings.popTo(0);
    }

    private void newStep(Workflow.Kind kind) {
        String selection = kind == Workflow.Kind.CONSTANT ? "NUMBER" : kind == Workflow.Kind.IF ? "GE" : "";
        showStepPage(-1, new Workflow.Step(kind, "", selection, "", false));
    }

    private void newRead(Workflow.Source source, String arg, String name) {
        String unique = name.isEmpty() ? "" : Program.unique(steps, name);
        var next = new Workflow.Step(Workflow.Kind.READ, unique, source.name(), arg, false);
        if (clockSource(source)) next = next.every(Workflow.Period.DAY);
        if (source == Workflow.Source.NEW_MONTH || source == Workflow.Source.MARKED) next = next.every(defaultPeriod());
        readPage(-1, next);
    }

    private static boolean clockSource(Workflow.Source source) {
        return source == Workflow.Source.HOUR || source == Workflow.Source.MINUTE || source == Workflow.Source.DAY;
    }

    private Workflow.Period defaultPeriod() {
        return steps.stream().anyMatch(s -> s.kind()==Workflow.Kind.BILLING ||
                s.kind()==Workflow.Kind.READ && SimRole.usage(s.second()))
                ? Workflow.Period.PROFILE : Workflow.Period.MONTH;
    }

    private String cadence(Workflow.Period period) {
        return period == Workflow.Period.PROFILE ? Billing.of(steps).periodLabel() : period.label + " · 기기 시간";
    }

    private MaterialAutoCompleteTextView periodPicker(LinearLayout page, Workflow.Period selected) {
        var options = new ArrayList<String>();
        for (var p : Workflow.Period.values()) options.add(p.label);
        var pick = choices(page, "초기화 주기", options, selected.ordinal());
        var hint = text(cadence(selected),BODY,MUTED);
        page.addView(hint);
        pick.setOnItemClickListener((a,v,i,id) -> {
            pick.setTag(i);
            hint.setText(cadence(Workflow.Period.values()[i]));
        });
        return pick;
    }

    private String sourcePath(Workflow.Step step) {
        var source = Workflow.Source.valueOf(step.second());
        return switch (source) {
            case WIRELESS_ADB -> "개발자 옵션 › 무선 디버깅 켜짐";
            case DEVICE_FLAG -> "설정 › " + DeviceOption.lookup(step.third()).label + " 켜짐";
            case RINGER, MUSIC, RING_VOLUME, ALARM_VOLUME, HEADSET -> "소리 및 알림 › " + source.label;
            case AUTO_TIME, AUTO_ZONE -> "일반 관리 › " + source.label;
            case GPS -> "개인정보 및 보안 › " + source.label;
            case MAIN_SIM -> Billing.of(steps).label("main");
            case SHARE_SIM -> Billing.of(steps).label("share");
            case CALL_MINUTES, SMS_COUNT -> source.label + " · " + (step.reference() ? step.third() : Billing.of(steps).label(step.third()));
            case USAGE_GB -> "데이터 사용량 · " + (step.reference() ? step.third() : Billing.of(steps).label(step.third())) + " (GB)";
            case APP_VERSION -> destinations.label(step.third()) + " › 앱 버전";
            case SAVED -> "저장한 변수 › " + step.third();
            case MARKED -> "기록 여부 · " + step.third() + " · " + cadence(step.period());
            case NEW_MONTH -> "주기 변경 확인 · " + cadence(step.period());
            case HOUR, MINUTE, DAY -> source.label + " · " + (step.period()==Workflow.Period.PROFILE ?
                    Billing.of(steps).zone().getId() : "기기 시간");
            case BATTERY, CHARGING, POWER_SAVE -> "배터리 › " + source.label;
            case DARK, FONT_SCALE, AUTO_ROTATE, BRIGHTNESS, TIMEOUT -> "디스플레이 › " + source.label;
            default -> "연결 › " + source.label;
        };
    }

    private void readPage(int index, Workflow.Step step) {
        var source = Workflow.Source.valueOf(step.second());
        LinearLayout form = formColumn();
        var simNames = SimRole.usage(source.name()) ? simVariables() : List.<String>of();
        var targets = Billing.targets(steps);
        var options = simOptions(targets,simNames);
        int pos = step.reference() ? simNames.indexOf(step.third()) : targets.indexOf(step.third());
        boolean missing = SimRole.usage(source.name()) && pos < 0;
        if (missing) options.add("다시 선택하세요 · " + step.third());
        int indexInList = missing ? options.size()-1 : step.reference() ? targets.size()+pos : pos;
        var sim = SimRole.usage(source.name()) ? choices(form, "회선", options,indexInList) : null;
        if (sim != null) form.addView(text(Billing.of(steps).periodLabel(),BODY,MUTED));
        var period = source == Workflow.Source.NEW_MONTH || source == Workflow.Source.MARKED
                ? periodPicker(form,step.period()) : null;
        var zone = clockSource(source) ? choices(form,"시간대",List.of("기기 시간",Billing.of(steps).zone().getId()),
                step.period()==Workflow.Period.PROFILE ? 1 : 0) : null;
        var saved = source == Workflow.Source.SAVED || source == Workflow.Source.MARKED
                ? field(form, source == Workflow.Source.MARKED ? "기록 이름" : "저장한 변수 이름", step.third(), List.of()) : null;
        EditText name = field(form, "변수 이름", step.first(), List.of());
        String title = source == Workflow.Source.DEVICE_FLAG ? DeviceOption.lookup(step.third()).label + " 켜짐" : source.label;
        settingsPage(title, form, "적용", () -> {
            String key = name.getText().toString().trim();
            if (key.isBlank() || key.length() > 40) { name.setError("변수 이름은 1~40자입니다."); return; }
            int at = sim == null ? -1 : (int)sim.getTag();
            if (missing && at == options.size()-1) { toast("회선이나 SIM 변수를 다시 선택하세요."); return; }
            boolean variable = at >= targets.size();
            String arg = variable ? simNames.get(at - targets.size()) : sim != null ? targets.get(at)
                    : saved != null ? saved.getText().toString().trim() : step.third();
            if (saved != null && (arg.isBlank() || arg.length() > 40)) { saved.setError("저장한 이름을 확인하세요."); return; }
            var chosen = period != null ? Workflow.Period.values()[(int)period.getTag()]
                    : zone != null && (int)zone.getTag()==0 ? Workflow.Period.DAY : Workflow.Period.PROFILE;
            if (saveStep(index, new Workflow.Step(Workflow.Kind.READ,key,source.name(),arg,variable).every(chosen))) settings.popTo(0);
        });
    }

    private List<String> simVariables() {
        var names = new ArrayList<>(variables(insertion));
        names.removeIf(name -> steps.subList(0, insertion).stream().noneMatch(step -> step.first().equals(name)
                && (step.kind() == Workflow.Kind.CONSTANT && step.second().equals("SIM")
                || step.kind() == Workflow.Kind.READ && (step.second().endsWith("_SIM") || step.second().equals("SAVED")))));
        return names;
    }

    private List<String> simOptions(List<String> targets, List<String> names) {
        var options = new ArrayList<String>();
        for (String key : targets) options.add(Billing.of(steps).label(key));
        for (String name : names) options.add("변수 · " + name);
        return options;
    }

    private void chooseSim(int index) {
        chooseSim(index,index<0 ? SimRole.DATA : SimRole.of(steps.get(index)));
    }

    private void chooseSim(int index,SimRole role) {
        var names = simVariables();
        var targets = Billing.targets(steps);
        var options = simOptions(targets,names);
        int size = targets.size();
        var list = pickerPage(role.label+" 회선");
        for (int i = 0; i < options.size(); i++) {
            var step = new Workflow.Step(Workflow.Kind.SET_SIM, i < size ? targets.get(i)
                    : names.get(i-size), role.code(), "", i < size);
            list.addView(item(R.drawable.ic_sim_card, options.get(i), "", () -> {
                if (saveStep(index, step)) settings.popTo(0);
            }, null));
        }
    }

    private boolean saveStep(int index, Workflow.Step modified) {
        List<Workflow.Step> changed = new ArrayList<>(steps);
        if (Program.declares(modified)) {
            for (int i = 0; i < steps.size(); i++) {
                if (index != i && Program.declares(steps.get(i)) && steps.get(i).first().equals(modified.first())) {
                    info("변수 이름 중복", "‘" + modified.first() + "’ 이름이 이미 있어요. 다른 이름을 입력하세요.");
                    return false;
                }
            }
        }
        if (index >= 0) changed.set(index, modified);
        else {
            if (modified.kind() == Workflow.Kind.IF && changed.size() > 62) {
                toast("조건을 추가할 공간이 없습니다.");
                return false;
            }
            changed.add(insertion, modified);
            if (modified.kind() == Workflow.Kind.IF)
                changed.add(insertion + 1, new Workflow.Step(Workflow.Kind.END, "", "", "", false));
        }
        return commitSteps(changed);
    }

    private int icon(Workflow.Kind kind) {
        return switch (kind) {
            case READ -> R.drawable.ic_tune;
            case CONSTANT -> R.drawable.ic_code;
            case IF, ELSE, END -> R.drawable.ic_account_tree;
            case MARK -> R.drawable.ic_check_circle;
            case SAVE -> R.drawable.ic_save;
            case BILLING -> R.drawable.ic_schedule;
            case RESTORE -> R.drawable.ic_undo;
            case SET_SIM, MONTHLY_SIM -> R.drawable.ic_sim_card;
            case ACTION -> R.drawable.ic_play_circle;
            case RUN -> R.drawable.ic_bolt;
            case OPEN -> R.drawable.ic_open_in_new;
            case OUTPUT -> R.drawable.ic_output;
        };
    }


    private void showStepPage(int index, Workflow.Step original) {
        LinearLayout fields = formColumn();
        Workflow.Kind kind = original.kind();
        EditText name = field(fields, kind == Workflow.Kind.MARK ? "기록 이름" : kind == Workflow.Kind.MONTHLY_SIM ? "메인 한도 변수 (GB)" : "변수 이름",
                original.first(), kind == Workflow.Kind.CONSTANT || kind == Workflow.Kind.MARK ? List.of() : variables(insertion));
        var period = kind == Workflow.Kind.MARK ? periodPicker(fields,index < 0 ? defaultPeriod() : original.period()) : null;
        EditText second = null;
        EditText third = null;
        MaterialAutoCompleteTextView options = null;
        CheckBox reference = null;
        if (kind == Workflow.Kind.CONSTANT) {
            options = choices(fields, "값 유형", List.of("숫자", "참/거짓", "텍스트", "SIM"),
                    Workflow.Type.valueOf(original.second()).ordinal());
            third = field(fields, "값", original.third(), List.of());
            var hint = text("", BODY, MUTED);
            fields.addView(hint);
            Consumer<Integer> update = i -> {
                hint.setText(i == 1 ? "true 또는 false" : i == 3 ? "SIM 1은 1, SIM 2는 2" : "");
                hint.setVisibility(i == 1 || i == 3 ? View.VISIBLE : View.GONE);
            };
            update.accept((int) options.getTag());
            var dropdown = options;
            dropdown.setOnItemClickListener((parent, v, i, id) -> { dropdown.setTag(i); update.accept(i); });
        }
        if (kind == Workflow.Kind.IF) {
            options = choices(fields, "비교", List.of("같음  =", "다름  ≠", "이상  ≥", "초과  >", "이하  ≤", "미만  <"),
                    Workflow.Compare.valueOf(original.second()).ordinal());
            third = field(fields, "비교할 값 또는 변수 이름", original.third(), variables(insertion));
            reference = new com.google.android.material.checkbox.MaterialCheckBox(this);
            reference.setText("오른쪽 값을 변수로 읽기");
            reference.setChecked(original.reference());
            fields.addView(reference);
        }
        if (kind == Workflow.Kind.SAVE) second = field(fields, "저장할 이름", original.second(), List.of());
        if (kind == Workflow.Kind.MONTHLY_SIM)
            second = field(fields, "데이터쉐어 한도 변수 (GB)", original.second(), variables(insertion));

        MaterialAutoCompleteTextView selected = options;
        EditText secondary = second;
        EditText value = third;
        CheckBox usesVariable = reference;
        settingsPage(kindName(kind), fields, "적용", () -> {
            String variable = name.getText().toString().trim();
            if (variable.isEmpty() || variable.length() > 40) { name.setError("변수 이름을 1~40자로 입력하세요."); return; }
            String option = switch (kind) {
                case READ -> Workflow.Source.values()[(int) selected.getTag()].name();
                case CONSTANT -> Workflow.Type.values()[(int) selected.getTag()].name();
                case IF -> Workflow.Compare.values()[(int) selected.getTag()].name();
                case SAVE, MONTHLY_SIM -> secondary.getText().toString().trim();
                default -> "";
            };
            String input = value == null ? "" : value.getText().toString();
            boolean comparisonReference = usesVariable != null && usesVariable.isChecked();
            try {
                if (kind == Workflow.Kind.CONSTANT) Workflow.Value.parse(Workflow.Type.valueOf(option), input);
                if ((kind == Workflow.Kind.SAVE || kind == Workflow.Kind.MONTHLY_SIM) && (option.isBlank() || option.length() > 40))
                    throw new IllegalArgumentException("저장할 이름을 1~40자로 입력하세요.");
                if (kind == Workflow.Kind.READ && Workflow.Source.SAVED.name().equals(option) && input.isBlank())
                    throw new IllegalArgumentException("저장한 변수 이름을 입력하세요.");
                if (comparisonReference || kind == Workflow.Kind.READ) input = input.trim();
            } catch (IllegalArgumentException error) {
                toast(Automations.message(error));
                return;
            }
            var valueStep = new Workflow.Step(kind, variable, option, input, comparisonReference);
            if (period != null) valueStep = valueStep.every(Workflow.Period.values()[(int)period.getTag()]);
            if (saveStep(index,valueStep)) settings.popTo(0);
        });
    }

    private List<String> variables(int index) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (int number = 0; number < (index < 0 ? steps.size() : index); number++) {
            Workflow.Step step = steps.get(number);
            if (step.kind() == Workflow.Kind.READ || step.kind() == Workflow.Kind.CONSTANT) names.add(step.first());
        }
        return List.copyOf(names);
    }

    private boolean commitSteps(List<Workflow.Step> changed) {
        ShortcutStore.Shortcut old = selected();
        if (busy) return false;
        if (automation.active(old.id()) || automation.sim.pending(old.id())) {
            toast("편집 전에 자동 실행을 끄고 대기 중인 전환을 확인하세요.");
            return false;
        }
        history.change(changed);
        updateDraft();
        return true;
    }

    private void updateDraft() {
        steps = history.current;
        editorResult = "";

        refresh(false);
    }

    private boolean dirty() {
        return selectedId != null && (pendingNew == selected() || !steps.equals(selected().steps()));
    }

    private ShortcutStore.Shortcut draft() {
        var saved = selected();
        return new ShortcutStore.Shortcut(saved.id(), saved.title(), List.copyOf(steps), saved.trigger());
    }

    private void leave(Runnable next) {
        new MaterialAlertDialogBuilder(this).setTitle("변경 내용을 저장할까요?")
                .setMessage("저장하지 않으면 이번 편집 내용이 사라져요.")
                .setNegativeButton("계속 편집",null)
                .setNeutralButton("버리기",(d,i) -> {
                    if (pendingNew != null) {
                        pendingNew = null;
                        pendingIcon = -1;
                        selectedId = null;
                        history.reset(null,List.of());
                    } else history.reset(selectedId,selected().steps());
                    updateDraft();
                    next.run();
                }).setPositiveButton("저장",(d,i) -> { if (saveDraft()) next.run(); }).show();
    }

    private boolean saveDraft() {
        if (busy || !dirty()) return false;
        var old = selected();
        if (automation.active(old.id()) || automation.sim.pending(old.id())) {
            info("저장할 수 없어요", "자동 실행을 끄고 대기 중인 전환을 확인하세요.");
            return false;
        }
        var changed = steps;
        try { automation.validate(old.id(), changed); }
        catch (IllegalArgumentException e) { info("저장할 수 없어요",Automations.message(e)); return false; }
        List<ShortcutStore.Shortcut> updated = new ArrayList<>(library);
        if (pendingNew != null) {
            inserted = old.id();
            updated.add(0,draft());
            pendingNew = null;
            if (!persist(updated)) { pendingNew = old; return false; }
            if (pendingIcon >= 0) automation.preferences.edit().putInt("icon/" + old.id(),pendingIcon).putInt("tone/"+old.id(),pendingTone).apply();
            pendingIcon = -1;
            if (tab == 1 && collections.find(groupFilter) != null)
                collections.membership(old.id(),java.util.Set.of(groupFilter));
        } else {
            updated.set(updated.indexOf(old),draft());
            if (!persist(updated)) return false;
        }
        if (!old.steps().equals(changed) && watcher.enabled(old.id())) {
            for (var r : automation.rules.linked(old.id())) if (r.app()) watcher.disable(r.id());
            toast("동작이 변경되어 앱 감지를 껐어요. 확인 후 다시 켜세요.");
        }
        if (!old.steps().equals(changed) && new HomePins(this).disconnect(old.id(), false))
            toast("동작이 바뀌었어요. 홈 화면에 추가에서 바로가기를 다시 연결하세요.");
        if (Tiles.index(this, old.id()) >= 0 && (!Tiles.eligible(selected()) ||
                !Program.targets(old.steps()).equals(Program.targets(changed)))) {
            Tiles.remove(this, old.id());
            toast("실행 대상이 바뀌어 빠른 설정 연결을 해제했어요.");
        }
        steps = history.current;
        editorResult = "";

        refresh(false);
        return true;
    }

    private static String kindName(Workflow.Kind kind) {
        return switch (kind) {
            case ACTION -> "앱 실행 변수";
            case RUN -> "실행 변수 실행";
            case OPEN -> "화면 열기";
            case READ -> "값 가져오기";
            case CONSTANT -> "변수에 값 넣기";
            case IF -> "만약";
            case ELSE -> "아니면";
            case END -> "조건 끝";
            case OUTPUT -> "결과에 표시";
            case MARK -> "기록 남기기";
            case RESTORE -> "설정 복원";
            case SAVE -> "변수를 기기에 저장";
            case BILLING -> "월간 기준";
            case SET_SIM -> "기본 SIM 설정";
            case MONTHLY_SIM -> "월간 SIM 전환";
        };
    }

    private String describe(Workflow.Step step) {
        return switch (step.kind()) {
            case READ -> (Workflow.Source.SAVED.name().equals(step.second())
                    ? "저장된 " + step.third() : Workflow.Source.valueOf(step.second()).label) + " → " + step.first();
            case CONSTANT -> step.third() + " → " + step.first();
            case IF -> step.first() + " " + new String[]{"=", "≠", "≥", ">", "≤", "<"}[
                    Workflow.Compare.valueOf(step.second()).ordinal()] + " " + (step.reference() ? "변수 " : "") + step.third();
            case ACTION -> destinations.describe(step);
            case RUN -> "실행 변수 · " + step.first();
            case OPEN -> step.first();
            case OUTPUT -> "변수 " + step.first();
            case BILLING -> Billing.of(List.of(step)).periodLabel();
            case SET_SIM -> SimRole.of(step).label + " · " + (step.reference() ? Billing.of(steps).label(step.first()) : "변수 " + step.first());
            case MARK -> step.first() + " · " + cadence(step.period());
            case RESTORE -> destinations.label(step.third()) + " · " + step.restore().label + (step.restore().pauseNext ? " · " + NextLink.TITLE : "");
            case SAVE -> step.first() + " → " + step.second();
            case MONTHLY_SIM -> Billing.of(steps).summary() + "\n한도 변수 " + step.first() + " · " + step.second();
            case ELSE, END -> "";
        };
    }

    private static final int BODY = TextAppearance_Material3_BodyMedium;
    private static final int TITLE = TextAppearance_Material3_TitleMedium_Emphasized;
    private static final int SMALL = TextAppearance_Material3_LabelLarge_Emphasized;

    private TextView text(String value, int style, int color) {
        TextView view = new com.google.android.material.textview.MaterialTextView(this);
        view.setTextAppearance(style);
        view.setTextColor(color);
        view.setText(value);
        return view;
    }

    private void section(LinearLayout body, String value) {
        var header = text(value, SMALL, PRIMARY);
        header.setPadding(dp(12), dp(8), 0, 0);
        header.setAccessibilityHeading(true);
        body.addView(header);
    }

    private LinearLayout empty(String title, String sub) {
        return empty(R.drawable.ic_widgets,title,sub);
    }

    private LinearLayout empty(int icon, String title, String sub) {
        LinearLayout view = column(12);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(12), dp(52), dp(12), dp(40));
        view.addView(symbol(icon, PRIMARY, 44));
        view.addView(text(title, TITLE, INK));
        TextView description = text(sub, BODY, MUTED);
        description.setGravity(Gravity.CENTER);
        view.addView(description);
        return view;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    private ImageView symbol(int icon, int tint, int size) {
        var image = new ImageView(this);
        image.setImageResource(icon);
        image.setImageTintList(ColorStateList.valueOf(tint));
        image.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    private View iconPlate(int icon, int tint, int fill) {
        var plate = new FrameLayout(this);
        plate.setLayoutParams(new LinearLayout.LayoutParams(dp(38), dp(38)));
        paint(plate, fill, 14, 14);
        plate.addView(symbol(icon, tint, 22), new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER));
        return plate;
    }

    private View arrow() { return symbol(R.drawable.ic_chevron_right, MUTED, 24); }

    private MaterialButton iconButton(int icon, String description, View.OnClickListener listener) {
        MaterialButton button = (MaterialButton) getLayoutInflater().inflate(R.layout.icon_action, null);
        button.setContentDescription(description);
        button.setIconResource(icon);
        button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        button.setEnabled(!busy);
        button.setOnClickListener(listener);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return button;
    }

    private MaterialButton action(String title, int icon, boolean primary, Runnable callback) {
        MaterialButton button = (MaterialButton) getLayoutInflater().inflate(primary ? R.layout.button_filled : R.layout.button_tonal, null);
        button.setText(title);
        button.setIconResource(icon);
        button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        button.setEnabled(!busy);
        button.setOnClickListener(v -> callback.run());
        return button;
    }

    private void option(PopupMenu menu, String title, int icon, Runnable callback) {
        menu.setForceShowIcon(true);
        menu.getMenu().add(title).setIcon(icon).setIconTintList(ColorStateList.valueOf(MUTED))
                .setOnMenuItemClickListener(item -> { callback.run(); return true; });
    }

    private LinearLayout item(int icon, String title, String subtitle, Runnable click, View end) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(subtitle.isBlank() ? 58 : 76));
        row.setPadding(dp(16), dp(12), dp(end instanceof MaterialButton ? 4 : 16), dp(12));
        if (icon != 0) row.addView(symbol(icon, PRIMARY, 24));
        LinearLayout labels = column(2);
        labels.setPadding(dp(icon == 0 ? 0 : 14), 0, dp(6), 0);
        labels.addView(text(title, TITLE, INK));
        if (!subtitle.isBlank()) labels.addView(text(subtitle, BODY, MUTED));
        row.addView(labels, weight());
        if (end != null) row.addView(end);
        if (click != null) row.setOnClickListener(v -> { if (!busy) click.run(); });
        paint(row, SURFACE, 12, 12);
        return row;
    }

    private LinearLayout group(View... items) {
        LinearLayout group = columnPixels(getResources().getDimensionPixelSize(R.dimen.list_group_gap));
        for (int i = 0; i < items.length; i++) {
            paint(items[i], SURFACE, i == 0 ? 22 : 5, i == items.length - 1 ? 22 : 5);
            group.addView(items[i]);
        }
        return group;
    }

    private void paint(View view, int fill, int top, int bottom) {
        var model = com.google.android.material.shape.ShapeAppearanceModel.builder()
                .setTopLeftCornerSize(dp(top)).setTopRightCornerSize(dp(top))
                .setBottomLeftCornerSize(dp(bottom)).setBottomRightCornerSize(dp(bottom)).build();
        var surface = new com.google.android.material.shape.MaterialShapeDrawable(model);
        surface.setFillColor(ColorStateList.valueOf(fill));
        view.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(INK, 32)), surface, null));
    }

    private EditText field(LinearLayout form, String hint, String initial, List<String> suggestions) {
        TextInputLayout container = (TextInputLayout) getLayoutInflater().inflate(R.layout.text_field, form, false);
        container.setHint(hint);
        var input = (MaterialAutoCompleteTextView) container.getEditText();
        input.setText(initial, false);
        if (!suggestions.isEmpty()) {
            input.setSimpleItems(suggestions.toArray(new String[0]));
            input.setThreshold(0);
            input.setOnClickListener(v -> input.showDropDown());
            container.setEndIconMode(TextInputLayout.END_ICON_CUSTOM);
            container.setEndIconDrawable(R.drawable.ic_code);
            container.setEndIconContentDescription("변수 선택");
            container.setEndIconOnClickListener(v -> {
                input.requestFocus();
                input.showDropDown();
            });
        }
        form.addView(container);
        return input;
    }

    private MaterialAutoCompleteTextView choices(LinearLayout form, String label, List<String> options, int initial) {
        var box = (TextInputLayout) getLayoutInflater().inflate(R.layout.choices, form, false);
        box.setHint(label);
        var input = (MaterialAutoCompleteTextView) box.getEditText();
        input.setSimpleItems(options.toArray(new String[0]));
        input.setText(options.get(initial), false);
        input.setTag(initial);
        input.setOnItemClickListener((parent, view, i, id) -> input.setTag(i));
        form.addView(box);
        return input;
    }


    private <T> void run(Callable<T> operation, Consumer<T> success, Consumer<String> failure) {
        if (busy) return;
        startWork(operation,success,failure,true);
    }

    private <T> void mutate(Callable<T> operation, Consumer<T> success, Consumer<String> failure) {
        if (busy) return;
        startWork(operation,success,failure,false);
    }

    private <T> void startWork(Callable<T> operation, Consumer<T> success, Consumer<String> failure, boolean progress) {
        busy = true;
        if (progress) refresh(false);
        Automations.IO.submit(() -> {
            try {
                T result = operation.call();
                runOnUiThread(() -> {
                    if (result instanceof ShortcutStore.Evaluation evaluation && evaluation.session() != null
                            && (isFinishing() || isDestroyed() || !getLifecycle().getCurrentState()
                            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))) {
                        new SettingHold(this).launched(evaluation.session(), false);
                        finishRun(() -> failure.accept("앱 열기를 중단하고 이전 설정으로 복원합니다."));
                        return;
                    }
                    finishRun(() -> success.accept(result));
                });
            } catch (Exception error) {
                runOnUiThread(() -> finishRun(() -> failure.accept(Automations.message(error))));
            }
        });
    }

    private void finishRun(Runnable callback) {
        busy = false;
        if (isDestroyed() || isFinishing()) return;
        callback.run();
        render(false);
    }

    private int color(int attribute) { return MaterialColors.getColor(this, attribute, getString(R.string.app_name)); }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private LinearLayout listColumn() {
        return columnPixels(getResources().getDimensionPixelSize(R.dimen.list_item_gap));
    }

    private LinearLayout formColumn() {
        return columnPixels(getResources().getDimensionPixelSize(R.dimen.form_gap));
    }

    private LinearLayout column(int gap) { return columnPixels(dp(gap)); }

    private LinearLayout columnPixels(int gap) {
        return new LinearLayout(this) {
            { setOrientation(VERTICAL); }
            @Override public void addView(View view, int index, android.view.ViewGroup.LayoutParams params) {
                if (gap > 0 && (index > 0 || (index < 0 && getChildCount() > 0)) && params instanceof LayoutParams p)
                    p.topMargin = gap;
                super.addView(view, index, params);
            }
        };
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void toast(String text) { notice(text, null); }
}
