package kr.bbm.foldflow;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import java.util.List;
import java.util.Objects;
import static kr.bbm.foldflow.ShortcutStore.Shortcut;

/** Launcher receives an opaque saved ID, never the program, inputs, or Shizuku credentials. */
final class HomePins {
    static final String RUN = "kr.bbm.foldflow.RUN_HOME";
    static final String EXTRA = "shortcut";
    private final Context app;
    private final ShortcutManager home;
    private final SharedPreferences approved;

    HomePins(Context context) {
        app = context.getApplicationContext();
        home = app.getSystemService(ShortcutManager.class);
        approved = app.getSharedPreferences("home_pins_v1", Context.MODE_PRIVATE);
    }

    private static String key(String id) { return "home." + id; }
    private ShortcutInfo existing(String id) {
        for (var pin : home.getPinnedShortcuts()) if (pin.getId().equals(key(id))) return pin;
        return null;
    }

    boolean pinned(String id) { return existing(id) != null; }
    boolean appStyle(Shortcut s) {
        return !HomePolicy.launcher(s.steps()).isEmpty() && approved.getBoolean("icon." + s.id(), true);
    }

    // Only saved steps need re-approval. Renaming or choosing another icon is cosmetic.
    static String fingerprint(Shortcut s) throws Exception {
        byte[] program = ShortcutStore.encode(s.steps()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256")
                .digest(program), android.util.Base64.NO_WRAP);
    }

    Shortcut load(String id) throws Exception {
        if (id == null || id.isBlank()) throw new IllegalStateException("바로가기를 확인하세요.");
        Shortcut s = new ShortcutStore(app).find(id);
        var info = existing(id);
        if (info == null || !info.isEnabled() || !HomePolicy.eligible(s.steps())
                || !fingerprint(s).equals(approved.getString(key(id), null)))
            throw new IllegalStateException("AutoFlow에서 홈 화면 바로가기를 다시 연결하세요.");
        return s;
    }

    record Face(String title, Icon icon) {}

    Face face(Shortcut s, boolean useApp) throws PackageManager.NameNotFoundException {
        int size = Math.max(96, Math.min(home.getIconMaxWidth(), home.getIconMaxHeight()));
        String pkg = HomePolicy.launcher(s.steps());
        if (useApp && !pkg.isEmpty()) {
            var pm = app.getPackageManager();
            var launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null || launch.getComponent() == null) throw new PackageManager.NameNotFoundException();
            var activity = pm.getActivityInfo(launch.getComponent(), 0);
            Drawable source = activity.loadIcon(pm);
            String label = activity.loadLabel(pm).toString();
            if (source instanceof AdaptiveIconDrawable adaptive) {
                // Adaptive bitmaps include an extra 25% safe margin around each visible edge.
                int pad = size / 4;
                var canvasIcon = Bitmap.createBitmap(size + 2*pad, size + 2*pad, Bitmap.Config.ARGB_8888);
                var canvas = new Canvas(canvasIcon);
                // Draw the full, unmasked layers. The launcher applies its own crop and mask.
                for (Drawable layer : new Drawable[]{adaptive.getBackground(), adaptive.getForeground()}) {
                    if (layer == null) continue;
                    layer.setBounds(0, 0, canvasIcon.getWidth(), canvasIcon.getHeight());
                    layer.draw(canvas);
                }
                return new Face(label, Icon.createWithAdaptiveBitmap(canvasIcon));
            }
            var bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            source.setBounds(0, 0, size, size);
            source.draw(new Canvas(bitmap));
            return new Face(label, Icon.createWithBitmap(bitmap));
        }
        var bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        canvas.drawColor(app.getColor(R.color.autoflow_primary));
        var glyph = Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(app, ShortcutIcon.drawable(
                app.getSharedPreferences("fold_flow", 0), s))).mutate();
        glyph.setTint(app.getColor(R.color.autoflow_on_primary));
        int pad = size * 29 / 100;
        glyph.setBounds(pad, pad, size - pad, size - pad);
        glyph.draw(canvas);
        return new Face(Tiles.label(s), Icon.createWithAdaptiveBitmap(bitmap));
    }

    private ShortcutInfo info(Shortcut s, boolean useApp) throws Exception {
        var face = face(s, useApp);
        return new ShortcutInfo.Builder(app, key(s.id()))
                .setShortLabel(face.title()).setLongLabel(face.title() + " · AutoFlow")
                .setIcon(face.icon())
                .setIntent(new Intent(app, HomeRunActivity.class).setAction(RUN)
                        .putExtra(EXTRA, s.id()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                .build();
    }

    boolean request(Shortcut s, boolean useApp) throws Exception {
        if (!HomePolicy.eligible(s.steps()) || !new ShortcutStore(app).find(s.id()).equals(s))
            throw new IllegalStateException("저장한 단축어를 다시 확인하세요.");
        var old = existing(s.id());
        if (old == null && !home.isRequestPinShortcutSupported())
            throw new IllegalStateException("현재 홈 앱이 바로가기 추가를 지원하지 않아요.");
        var updated = info(s, useApp);
        if (old != null) {
            if (!old.isEnabled()) home.enableShortcuts(List.of(key(s.id())));
            if (!home.updateShortcuts(List.of(updated)))
                throw new IllegalStateException("잠시 후 바로가기를 다시 연결하세요.");
        } else if (!home.requestPinShortcut(updated, null))
            throw new IllegalStateException("홈 화면에 추가할 수 없어요. 홈 화면 설정을 확인하세요.");
        if (!approved.edit().putString(key(s.id()), fingerprint(s)).putBoolean("icon." + s.id(), useApp).commit())
            throw new IllegalStateException("바로가기 연결을 저장할 수 없어요.");
        return old != null;
    }

    void rename(Shortcut s) {
        try {
            if (approved.contains(key(s.id())) && pinned(s.id()) && !appStyle(s))
                home.updateShortcuts(List.of(info(s, false)));
        } catch (Exception ignored) { /* A launcher change must never block saving the library. */ }
    }

    boolean disconnect(String id, boolean deleted) {
        if (!approved.contains(key(id))) return false;
        approved.edit().remove(key(id)).remove("icon." + id).apply();
        try {
            if (!pinned(id)) return false;
            home.disableShortcuts(List.of(key(id)), deleted ? "삭제된 단축어예요." : "AutoFlow에서 바로가기를 다시 연결하세요.");
        } catch (RuntimeException ignored) { /* load() also rejects revoked IDs. */ }
        return true;
    }
}
