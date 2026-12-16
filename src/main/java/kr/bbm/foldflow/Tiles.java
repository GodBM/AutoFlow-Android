package kr.bbm.foldflow;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.service.quicksettings.TileService;
import java.util.function.Consumer;

/** Android binds a tile to a manifest component. Bind each component to exactly one shortcut UUID. */
final class Tiles {
    static final int SWITCH_START = 8;
    private static final Class<?>[] SLOTS = {ShortcutTile.T1.class, ShortcutTile.T2.class,
            ShortcutTile.T3.class, ShortcutTile.T4.class, ShortcutTile.T5.class, ShortcutTile.T6.class,
            ShortcutTile.T7.class, ShortcutTile.T8.class, ShortcutTile.T9.class, ShortcutTile.T10.class,
            ShortcutTile.T11.class, ShortcutTile.T12.class, ShortcutTile.T13.class, ShortcutTile.T14.class, ShortcutTile.T15.class, ShortcutTile.T16.class};

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("fold_flow", 0); }
    private static String key(int slot) { return "tile/" + slot; }
    private static ComponentName component(Context c, int slot) { return new ComponentName(c, SLOTS[slot]); }
    static int slot(Context c, ComponentName name) {
        // Only a local index crosses the exported preferences entry point.
        if (name == null || !c.getPackageName().equals(name.getPackageName())) return -1;
        for (int i = 0; i < SLOTS.length; i++) if (SLOTS[i].getName().equals(name.getClassName())) return i;
        return -1;
    }
    static int index(Context c, String id) {
        for (int i = 0; i < SLOTS.length; i++) if (id.equals(prefs(c).getString(key(i), null))) return i;
        return -1;
    }
    static String label(ShortcutStore.Shortcut s) {
        return s.title();
    }
    static boolean eligible(ShortcutStore.Shortcut s) {
        return ShortcutOptions.tileEligible(s.steps());
    }
    static boolean related(java.util.List<Workflow.Step> targets) {
        return targets.size()==1 || DeviceOption.only(targets) && targets.stream()
                .map(t -> DeviceOption.of(t).page).distinct().count()==1;
    }
    static boolean toggle(ShortcutStore.Shortcut s) {
        var targets = Program.targets(s.steps());
        return !s.writesSim() && DeviceOption.only(targets);
    }
    static ShortcutStore.Shortcut find(Context c, int slot) {
        if (slot < 0 || slot >= SLOTS.length) return null;
        String id = prefs(c).getString(key(slot), null);
        if (id == null) return null;
        try {
            var s = new ShortcutStore(c).find(id);
            return eligible(s) && toggle(s) == (slot >= SWITCH_START) ? s : null;
        } catch (Exception failure) { return null; }
    }
    static void refresh(Context c, String id) {
        int i = index(c,id);
        if (i >= 0) TileService.requestListeningState(c, component(c, i));
    }
    static void remove(Context c, String id) {
        int i = index(c,id);
        if (i >= 0) release(c,i);
    }
    static void release(Context c, int i) {
        if (i < 0 || !prefs(c).contains(key(i))) return;
        prefs(c).edit().remove(key(i)).apply();
        c.getPackageManager().setComponentEnabledSetting(component(c,i),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }
    static void request(Activity a, ShortcutStore.Shortcut s, Consumer<String> result) {
        if (!eligible(s) || index(a,s.id()) >= 0) return;
        boolean toggle = toggle(s);
        for (int i = toggle ? SWITCH_START : 0; i < (toggle ? SLOTS.length : SWITCH_START); i++) {
            if (prefs(a).contains(key(i))) continue;
            int slot = i;
            ComponentName component = component(a, i);
            prefs(a).edit().putString(key(i), s.id()).apply();
            try {
                a.getPackageManager().setComponentEnabledSetting(component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
                if (Build.VERSION.SDK_INT < 33) {
                    result.accept("빠른 설정 편집에서 ‘" + a.getString(R.string.app_name) + "’을 추가하세요.");
                    return;
                }
                a.getSystemService(StatusBarManager.class).requestAddTileService(component, label(s),
                        ShortcutIcon.tile(a,s), a.getMainExecutor(), code -> {
                            if (index(a, s.id()) != slot) return;
                            if (code == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                    code == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                                refresh(a, s.id());
                                result.accept("빠른 설정창에 연결했어요.");
                            } else {
                                release(a, slot);
                                result.accept(code == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED
                                        ? "타일을 추가하지 않았어요." : "타일을 추가하지 못했어요. 잠시 후 다시 시도하세요.");
                            }
                        });
            } catch (RuntimeException error) {
                release(a,slot);
                result.accept("이 기기에서는 타일 추가를 요청할 수 없습니다.");
            }
            return;
        }
        result.accept("다른 " + (toggle ? "토글" : "실행") + " 타일을 해제한 후 추가하세요.");
    }
}
