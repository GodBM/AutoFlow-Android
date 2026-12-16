package kr.bbm.foldflow;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Non-active tiles receive listening callbacks when the panel opens. No writes on bind or long press. */
public abstract class ShortcutTile extends TileService {
    public static final class T1 extends ShortcutTile {}
    public static final class T2 extends ShortcutTile {}
    public static final class T3 extends ShortcutTile {}
    public static final class T4 extends ShortcutTile {}
    public static final class T5 extends ShortcutTile {}
    public static final class T6 extends ShortcutTile {}
    public static final class T7 extends ShortcutTile {}
    public static final class T8 extends ShortcutTile {}
    public static final class T9 extends ShortcutTile {}
    public static final class T10 extends ShortcutTile {}
    public static final class T11 extends ShortcutTile {}
    public static final class T12 extends ShortcutTile {}
    public static final class T13 extends ShortcutTile {}
    public static final class T14 extends ShortcutTile {}
    public static final class T15 extends ShortcutTile {}
    public static final class T16 extends ShortcutTile {}
    private int slot() { return Tiles.slot(this, new ComponentName(this, getClass())); }
    private boolean working, listening;
    private int generation;

    private String output;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable clearOutput = () -> { output = null; update(); };
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> {
        if (key == null || key.equals(ShortcutStore.LIBRARY) || key.startsWith("icon/") ||
                key.equals(ShortcutAccess.KEY) || key.startsWith("tile/")) {
            output = null;
            update();
        }
    };
    @Override public void onTileAdded() {
        super.onTileAdded();
        var s = Tiles.find(this, slot());
        var tile = getQsTile();
        if (s != null && tile != null) {
            decorate(tile, s, "");
            tile.updateTile();
        }
    }
    @Override public void onTileRemoved() { Tiles.release(this, slot()); }
    @Override public void onStartListening() {
        listening = true;
        getSharedPreferences("fold_flow", 0).registerOnSharedPreferenceChangeListener(changed);
        update();
    }
    @Override public void onStopListening() {
        listening = false;
        generation++;
        output = null;
        main.removeCallbacks(clearOutput);
        getSharedPreferences("fold_flow", 0).unregisterOnSharedPreferenceChangeListener(changed);
    }
    private void update() {
        if (!listening) return;
        int rev = ++generation;
        var shortcut = Tiles.find(this, slot());
        if (shortcut == null) { show(null, Tile.STATE_UNAVAILABLE, "연결 해제됨"); return; }
        if (!Automations.available(this, shortcut.id())) {
            show(shortcut, Tile.STATE_UNAVAILABLE, "단축어 꺼짐");
            return;
        }
        if (working) { show(shortcut, Tile.STATE_INACTIVE, "실행 중"); return; }
        if (!Tiles.toggle(shortcut)) {
            show(shortcut, Tile.STATE_INACTIVE, output == null || isLocked() ? "실행" : output);
            return;
        }
        show(shortcut, Tile.STATE_UNAVAILABLE, "상태 확인 중");
        Automations.IO.submit(() -> {
            int mask = DeviceOption.mask(Program.targets(shortcut.steps()));
            try (var controls = new DeviceControls(this)) {
                int state = controls.options.read(mask);
                boolean enabled = state == mask;
                getMainExecutor().execute(() -> {
                    if (rev == generation) show(shortcut, enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE, DeviceOption.status(mask,state));
                });
            } catch (Exception failure) {
                getMainExecutor().execute(() -> {
                    String why = (mask & DeviceOption.DEBUG) != 0 && !DeviceControls.granted(this)
                            ? "디버깅 권한 필요" : (mask & ~DeviceOption.DEBUG) != 0 && !ShizukuClient.authorized()
                            ? "Shizuku 확인 필요" : "설정 확인 필요";
                    if (rev == generation) show(shortcut, Tile.STATE_UNAVAILABLE, why);
                });
            }
        });
    }
    private void show(ShortcutStore.Shortcut s, int state, String status) {
        Tile tile = getQsTile();
        if (tile == null || !listening) return;
        if (s != null) decorate(tile, s, status);
        tile.setSubtitle(status);
        tile.setState(state);
        tile.updateTile();
    }
    private void decorate(Tile tile, ShortcutStore.Shortcut s, String status) {
        String name = Tiles.label(s);
        tile.setLabel(name);
        tile.setContentDescription(status.isEmpty() ? name : name + " · " + status);
        tile.setIcon(ShortcutIcon.tile(this, s));
    }
    @Override public void onClick() {
        if (working) return;
        var s = Tiles.find(this, slot());
        if (s == null || !Automations.available(this, s.id())) { update(); return; }
        if (isLocked()) unlockAndRun(() -> invoke(s));
        else invoke(s);
    }
    private void invoke(ShortcutStore.Shortcut expected) {
        if (working || isLocked()) return;
        int slot = slot();
        if (expected.writesSim()) {
            try {
                // A click grants no authority to switch. Resolve again in a private,
                // unlocked activity, show the confirmation, then recheck on the worker.
                Intent review = new Intent(this,HomeRunActivity.class).setAction(HomeRunActivity.TILE)
                        .setIdentifier("tile/" + slot + "/" + expected.id())
                        .putExtra("slot",slot).putExtra(HomePins.EXTRA,expected.id())
                        .putExtra("revision",HomePins.fingerprint(expected));
                launch(review,slot);
            } catch (Exception error) { message("실행 확인 화면을 열 수 없어요."); }
            return;
        }
        working = true;
        update();
        Automations.IO.submit(() -> {
            try {
                var current = Tiles.find(this, slot);
                if (!expected.equals(current)) throw new IllegalStateException("단축어가 바뀌었어요. 다시 눌러 주세요.");
                var evaluation = new Automations(this).manual(current, true);
                var result = evaluation.result();
                var target = result.destination();
                getMainExecutor().execute(() -> {
                    var hold = new SettingHold(this);
                    try {
                        if (target != null) {
                            launch(new Destinations(this).resolve(target), slot);
                            hold.launched(evaluation.session(), true);
                        } else if (!isLocked() && (!result.messages().isEmpty() || result.settings().isEmpty())) {
                            String summary = result.messages().isEmpty() ? "실행 조건이 맞지 않아요." :
                                    String.join(" · ", result.messages());
                            if (summary.length() > 160) summary = summary.substring(0,159) + "…";
                            message(summary);
                            if (listening && expected.equals(Tiles.find(this, slot))) {
                                output = summary;
                                main.removeCallbacks(clearOutput);
                                main.postDelayed(clearOutput, 7000);
                            }
                        }
                    } catch (RuntimeException e) {
                        hold.launched(evaluation.session(), false);
                        message("앱을 열 수 없어요.");
                    } finally { working = false; update(); }
                });
            } catch (Exception failure) {
                getMainExecutor().execute(() -> { working = false; message(Automations.message(failure)); update(); });
            }
        });
    }
    @SuppressWarnings("deprecation")
    private void launch(Intent intent, int request) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, request, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else launchLegacy(intent);
    }

    // The PendingIntent overload is absent on API 30–33. Only the pre-34 branch reaches this method.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @SuppressWarnings("deprecation")
    private void launchLegacy(Intent intent) {
        startActivityAndCollapse(intent);
    }
    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
}
