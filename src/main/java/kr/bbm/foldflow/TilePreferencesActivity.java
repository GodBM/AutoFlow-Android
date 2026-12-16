package kr.bbm.foldflow;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.service.quicksettings.TileService;

/** Opening tile preferences can only navigate. Never interpret an incoming intent as an action. */
public final class TilePreferencesActivity extends Activity {
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        try {
            if (!TileService.ACTION_QS_TILE_PREFERENCES.equals(getIntent().getAction())) return;
            ComponentName name = androidx.core.content.IntentCompat.getParcelableExtra(
                    getIntent(), Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
            int slot = Tiles.slot(this, name);
            if (slot < 0) return;
            var shortcut = Tiles.find(this, slot);
            if (shortcut == null) return;
            Intent page = new Intent(this, MainActivity.class);
            if (Automations.available(this, shortcut.id())) {
                var targets = Program.targets(shortcut.steps());
                if (!shortcut.writesSim() && Tiles.related(targets))
                    page = new Destinations(this).preferences(targets.get(0),targets.size()==1);
            }
            startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException unavailable) { /* Malformed request or missing destination. */ }
        finally { finish(); }
    }
}
