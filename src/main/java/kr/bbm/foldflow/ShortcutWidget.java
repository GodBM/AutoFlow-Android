package kr.bbm.foldflow;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

import static android.appwidget.AppWidgetManager.*;
import static kr.bbm.foldflow.ShortcutStore.Shortcut;

/** No polling, permissions, or mutable fill-in intents. The host only receives the visible page. */
public abstract class ShortcutWidget extends AppWidgetProvider {
    public static final class Collection extends ShortcutWidget {}
    public static final class Single extends ShortcutWidget {}
    static final String RUN = "kr.bbm.foldflow.WIDGET_RUN";
    private static final String NEXT = "kr.bbm.foldflow.WIDGET_NEXT";
    private static final int FLAGS = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

    record Choice(boolean follow, Set<String> selected) {
        Choice { selected = Set.copyOf(selected); }
        List<Shortcut> items(Context c) throws Exception {
            var all = new ShortcutStore(c).library();
            var library = new ArrayList<String>();
            for (var s : all) library.add(s.id());
            var ids = Set.copyOf(WidgetGrid.members(library, selected,
                    c.getSharedPreferences("fold_flow",0).getStringSet("favorites",Set.of()), follow));
            var result = new ArrayList<Shortcut>();
            for (var s : all) if (ids.contains(s.id())) result.add(s);
            return result;
        }
    }

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("home_widgets",0); }

    static Choice choice(Context c, int id, boolean single) {
        var prefs = store(c);
        return new Choice(!single && prefs.getBoolean("follow/" + id, true),
                prefs.getStringSet("items/" + id, Set.of()));
    }

    static boolean save(Context c, int id, Choice choice) {
        return store(c).edit().putBoolean("follow/" + id, choice.follow)
                .putStringSet("items/" + id, choice.selected).remove("page/" + id).commit();
    }

    static Class<?> owner(Context c, int id) {
        var info = c.getSystemService(AppWidgetManager.class).getAppWidgetInfo(id);
        if (info == null) return null;
        for (var type : List.of(Single.class, Collection.class))
            if (new ComponentName(c,type).equals(info.provider)) return type;
        return null;
    }

    @Override public void onDeleted(Context c, int[] ids) {
        var edit = store(c).edit();
        for (int id : ids) edit.remove("items/" + id).remove("follow/" + id).remove("page/" + id);
        edit.apply();
    }

    @Override public void onRestored(Context c, int[] oldIds, int[] newIds) {
        var saved = new ArrayList<Choice>();
        for (int id : oldIds) saved.add(choice(c,id,this instanceof Single));
        onDeleted(c,oldIds);
        for (int i=0; i<Math.min(oldIds.length,newIds.length); i++) save(c,newIds[i],saved.get(i));
    }

    @Override public void onReceive(Context c, Intent intent) {
        if (!NEXT.equals(intent.getAction())) { super.onReceive(c,intent); return; }
        int id = intent.getIntExtra(EXTRA_APPWIDGET_ID, INVALID_APPWIDGET_ID);
        if (owner(c,id) != Collection.class) return;
        store(c).edit().putInt("page/" + id,intent.getIntExtra("anchor",0)).apply();
        update(c,id);
    }
    @Override public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) update(c,id);
    }
    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager mgr, int id, Bundle options) {
        update(c,id);
    }

    private static boolean queued;
    static void changed(Context context) {
        if (queued) return;
        queued = true;
        var app = context.getApplicationContext();
        app.getMainExecutor().execute(() -> {
            queued = false;
            var mgr = app.getSystemService(AppWidgetManager.class);
            for (var type : List.of(Single.class, Collection.class))
                for (int id : mgr.getAppWidgetIds(new ComponentName(app,type))) update(app,id);
        });
    }

    @SuppressWarnings("deprecation")
    static void update(Context c, int id) {
        var mgr = c.getSystemService(AppWidgetManager.class);
        var provider = owner(c,id);
        if (provider == null) return;
        boolean single = provider == Single.class;
        var options = mgr.getAppWidgetOptions(id);
        try {
            var pick = choice(c,id,single);
            var data = new Display(c,id,single,pick,store(c).getInt("page/" + id,0));
            ArrayList<SizeF> sizes = Build.VERSION.SDK_INT >= 31 ? options.getParcelableArrayList(OPTION_APPWIDGET_SIZES) : null;
            if (Build.VERSION.SDK_INT >= 31 && sizes != null && !sizes.isEmpty() && sizes.size() <= 8) {
                var views = new LinkedHashMap<SizeF,RemoteViews>();
                for (var size : sizes)
                    views.put(size,data.render((int)size.getWidth(),(int)size.getHeight()));
                mgr.updateAppWidget(id,new RemoteViews(views));
            } else {
                int w = options.getInt(OPTION_APPWIDGET_MIN_WIDTH,single ? 58 : 260);
                int h = options.getInt(OPTION_APPWIDGET_MIN_HEIGHT,single ? 58 : 120);
                var portrait = data.render(w,options.getInt(OPTION_APPWIDGET_MAX_HEIGHT,h));
                var landscape = data.render(options.getInt(OPTION_APPWIDGET_MAX_WIDTH,w),h);
                mgr.updateAppWidget(id,new RemoteViews(landscape,portrait));
            }
        } catch (Exception error) {
            android.util.Log.w("AutoFlow","위젯 표시 실패",error);
            var retry = new RemoteViews(c.getPackageName(),R.layout.widget_single);
            retry.setOnClickPendingIntent(R.id.widget_button, edit(c,id));
            try { mgr.updateAppWidget(id,retry); } catch (RuntimeException unavailable) { /* removed by host */ }
        }
    }

    private static PendingIntent edit(Context c, int id) {
        return PendingIntent.getActivity(c,id,new Intent(c,WidgetSetup.class)
                .setAction(ACTION_APPWIDGET_CONFIGURE).putExtra(EXTRA_APPWIDGET_ID,id), FLAGS);
    }

    // An old launcher view must never execute a different workflow after a move, edit or deletion.
    static Shortcut resolve(Context c, Intent intent) throws Exception {
        int id = intent.getIntExtra(EXTRA_APPWIDGET_ID,INVALID_APPWIDGET_ID);
        var type = owner(c,id);
        if (type != null) {
            var pick = choice(c,id,type == Single.class);
            for (var s : pick.items(c)) {
                if (!s.id().equals(intent.getStringExtra(HomePins.EXTRA))) continue;
                if (!HomePins.fingerprint(s).equals(intent.getStringExtra("revision"))) break;
                Automations.access(c.getSharedPreferences("fold_flow",0)).requireEnabled(s.id());
                if (s.steps().isEmpty()) throw new IllegalStateException("먼저 단축어에 동작을 추가하세요.");
                return s;
            }
        }
        throw new IllegalStateException("위젯이 변경됐어요. 새로 표시된 단축어를 눌러 주세요.");
    }

    static final class Display {
        private final Context c;
        private final int id, anchor;
        private final boolean single;
        private final Choice choice;
        private final List<Shortcut> items;
        private final SharedPreferences prefs;
        private final ShortcutAccess access;

        Display(Context c, int id, boolean single, Choice choice, int anchor) throws Exception {
            this.c = c; this.id = id; this.single = single; this.choice = choice; this.anchor = anchor;
            prefs = c.getSharedPreferences("fold_flow",0);
            access = Automations.access(prefs);
            items = choice.items(c);
        }

        RemoteViews render(int w, int h) throws Exception {
            if (single || items.isEmpty()) {
                boolean wide = w >= 132 && w >= h*2;
                var view = new RemoteViews(c.getPackageName(),wide ? R.layout.widget_wide_single : R.layout.widget_single);
                if (items.isEmpty()) {
                    view.setImageViewResource(R.id.widget_icon,R.drawable.ic_add);
                    view.setViewVisibility(R.id.widget_label,WidgetGrid.singleLabel(w,h) ? View.VISIBLE : View.GONE);
                    view.setTextViewText(R.id.widget_label, choice.follow ? "즐겨찾기 없음" : "단축어 선택");
                    view.setContentDescription(R.id.widget_button,"위젯 편집");
                    if (id != 0) view.setOnClickPendingIntent(R.id.widget_button,edit(c,id));
                } else {
                    populate(view,items.get(0),WidgetGrid.singleLabel(w,h));
                    if (Build.VERSION.SDK_INT >= 31) {
                        int icon = Math.max(20,Math.min(64,Math.min(w/2,h*2/5)));
                        view.setViewLayoutWidth(R.id.widget_icon,icon,TypedValue.COMPLEX_UNIT_DIP);
                        view.setViewLayoutHeight(R.id.widget_icon,icon,TypedValue.COMPLEX_UNIT_DIP);
                    }
                    if (h >= 105 || wide && w >= 180)
                        view.setTextViewTextSize(R.id.widget_label,TypedValue.COMPLEX_UNIT_SP,15);
                }
                return view;
            }
            var grid = WidgetGrid.fit(w,h,items.size(),anchor);
            var view = new RemoteViews(c.getPackageName(),R.layout.widget_collection);
            view.setTextViewText(R.id.widget_title,choice.follow ? "즐겨찾기" : "단축어");
            view.setViewVisibility(R.id.widget_header,grid.header() ? View.VISIBLE : View.GONE);
            boolean paging = grid.pages(items.size()) > 1;
            view.setViewVisibility(R.id.widget_page,grid.header() && paging ? View.VISIBLE : View.GONE);
            view.setViewVisibility(R.id.widget_next,!grid.header() && paging ? View.VISIBLE : View.GONE);
            view.setTextViewText(R.id.widget_page,grid.page() + "/" + grid.pages(items.size()) + " ›");
            view.setContentDescription(R.id.widget_page,grid.page()+"페이지 · 다음 페이지");
            if (id != 0) {
                view.setOnClickPendingIntent(R.id.widget_edit,edit(c,id));
                view.setOnClickPendingIntent(R.id.widget_title,edit(c,id));
                if (paging) {
                    var next = new Intent(c,Collection.class).setAction(NEXT).setIdentifier(id + "/" + grid.next())
                            .putExtra(EXTRA_APPWIDGET_ID,id).putExtra("anchor",grid.next());
                    view.setOnClickPendingIntent(grid.header() ? R.id.widget_page : R.id.widget_next,
                            PendingIntent.getBroadcast(c,id,next,FLAGS));
                }
            }
            view.removeAllViews(R.id.widget_grid);
            for (int start=grid.first(); start<grid.end(); start+=grid.cols()) {
                var row = new RemoteViews(c.getPackageName(),R.layout.widget_row);
                for (int i=start; i<Math.min(grid.end(),start+grid.cols()); i++) {
                    var cell = new RemoteViews(c.getPackageName(),R.layout.widget_cell);
                    populate(cell,items.get(i),grid.labels());
                    row.addView(R.id.widget_row,cell);
                }
                view.addView(R.id.widget_grid,row);
            }
            return view;
        }

        private void populate(RemoteViews cell, Shortcut s, boolean labels) throws Exception {
            boolean paused = !access.allows(s.id());
            String reason = paused ? "꺼짐" : s.steps().isEmpty() ? "동작 없음" : "";
            String title = reason.isEmpty() ? s.title() : reason + " · " + s.title();
            cell.setImageViewResource(R.id.widget_icon, ShortcutIcon.drawable(prefs,s));
            cell.setInt(R.id.widget_icon,"setImageAlpha", reason.isEmpty() ? 255 : 108);
            cell.setTextViewText(R.id.widget_label,title);
            cell.setViewVisibility(R.id.widget_label,labels ? View.VISIBLE : View.GONE);
            cell.setContentDescription(R.id.widget_button, reason.isEmpty() ? title + " 실행" : title);
            if (id == 0) return; // Preview has no PendingIntents.
            String revision = HomePins.fingerprint(s);
            var launch = new Intent(c,HomeRunActivity.class).setAction(RUN)
                    .setIdentifier(id + "/" + s.id() + "/" + revision).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_APPWIDGET_ID,id).putExtra(HomePins.EXTRA,s.id()).putExtra("revision",revision);
            cell.setOnClickPendingIntent(R.id.widget_button,PendingIntent.getActivity(c,id,launch,FLAGS));
        }
    }
}
