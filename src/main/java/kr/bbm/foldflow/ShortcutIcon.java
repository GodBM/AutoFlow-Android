package kr.bbm.foldflow;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;

final class ShortcutIcon {
    // Append choices to preserve IDs across resource renumbering on upgrade.
    static final int[] IMAGES = {R.drawable.ic_widgets, R.drawable.ic_bolt, R.drawable.ic_rocket_launch, R.drawable.ic_play_circle,
            R.drawable.ic_wifi, R.drawable.ic_adb, R.drawable.ic_settings, R.drawable.ic_bluetooth,
            R.drawable.ic_sim_card, R.drawable.ic_swap_horiz, R.drawable.ic_data_usage, R.drawable.ic_battery_full,
            R.drawable.ic_home, R.drawable.ic_schedule, R.drawable.ic_lightbulb, R.drawable.ic_dark_mode,
            R.drawable.ic_music_note, R.drawable.ic_headphones, R.drawable.ic_directions_car, R.drawable.ic_explore};
    static final String[] LABELS = {"단축어","번개","로켓","실행","Wi-Fi","디버깅","설정","블루투스",
            "SIM","전환","데이터","배터리","집","시계","조명","달","음악","헤드폰","자동차","탐색"};
    static int index(SharedPreferences prefs, ShortcutStore.Shortcut s) {
        int choice = prefs.getInt("icon/" + s.id(), -1);
        if (choice >= 0 && choice < IMAGES.length) return choice;
        return 0;
    }

    // Snapshot the old appearance once. New cards never infer styling from the program.
    static void keepAppearance(SharedPreferences prefs, java.util.List<ShortcutStore.Shortcut> library) {
        if (prefs.getBoolean("appearance17",false)) return;
        var edit = prefs.edit();
        for (var s : library) {
            boolean battery = s.steps().stream().anyMatch(v -> v.kind() == Workflow.Kind.READ &&
                    ("BATTERY".equals(v.second()) || "CHARGING".equals(v.second())));
            if (!prefs.contains("icon/"+s.id())) {
                int old = s.writesSim() ? 9 : DeviceOption.debug(s.steps()) ? 5 :
                        s.has(Workflow.Kind.ACTION) || s.has(Workflow.Kind.OPEN) ? 3 : battery ? 11 : 0;
                edit.putInt("icon/"+s.id(),old);
            }
            if (!prefs.contains("tone/"+s.id())) edit.putInt("tone/"+s.id(),s.writesSim()?1:battery?2:0);
        }
        edit.putBoolean("appearance17",true).apply();
    }
    static int tone(SharedPreferences prefs, ShortcutStore.Shortcut s) {
        return Math.min(2,Math.max(0,prefs.getInt("tone/"+s.id(),0)));
    }
    static int drawable(SharedPreferences prefs, ShortcutStore.Shortcut s) { return IMAGES[index(prefs,s)]; }
    static Icon tile(Context ctx, ShortcutStore.Shortcut s) {
        return Icon.createWithResource(ctx, drawable(ctx.getSharedPreferences("fold_flow", 0), s)).setTint(android.graphics.Color.WHITE);
    }
}
