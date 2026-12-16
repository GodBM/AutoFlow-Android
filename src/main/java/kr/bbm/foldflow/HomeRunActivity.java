package kr.bbm.foldflow;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import rikka.shizuku.Shizuku;

/** A private, transient launcher entry. It does not share the editor task or the target app's task. */
public final class HomeRunActivity extends Activity {
    static final String TILE = "kr.bbm.foldflow.REVIEW_TILE";
    private boolean started, widget, tile;
    private volatile boolean foreground;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        widget = ShortcutWidget.RUN.equals(getIntent().getAction());
        tile = TILE.equals(getIntent().getAction());
        if (saved != null || (!tile && !widget && !HomePins.RUN.equals(getIntent().getAction()))) { finish(); return; }
        // Allow the launcher to remain visible during setup. Never accept touches intended for it.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        foreground = true;
        if (started) return;
        started = true;
        invoke(false);
    }

    private ShortcutStore.Shortcut resolve(String id) throws Exception {
        if (tile) {
            var current = Tiles.find(this,getIntent().getIntExtra("slot",-1));
            if (current == null || !current.writesSim() || !current.id().equals(id)
                    || !HomePins.fingerprint(current).equals(getIntent().getStringExtra("revision")))
                throw new IllegalStateException("연결이 바뀌었어요. 타일을 다시 누르세요.");
            return current;
        }
        return widget ? ShortcutWidget.resolve(this,getIntent()) : new HomePins(this).load(id);
    }

    private void invoke(boolean approved) {
        String id = getIntent().getStringExtra(HomePins.EXTRA);
        Automations.IO.execute(() -> {
            try {
                checkActive();
                var shortcut = resolve(id);
                if (!Automations.available(this, id)) throw new IllegalStateException(ShortcutAccess.HINT);
                if ((widget || tile || shortcut.writesSim()) && !approved) {
                    int mask = DeviceOption.mask(Program.targets(shortcut.steps()));
                    if (mask != 0 || shortcut.writesSim()) {
                        runOnUiThread(() -> confirm(shortcut,mask));
                        return;
                    }
                }
                if (shortcut.steps().stream().anyMatch(s -> s.restore().pauseNext)
                        && !new SettingHold(this).active() && !NextLink.running()) {
                    // On a cold launch the Shizuku provider may still be delivering its binder.
                    var ready = new CountDownLatch(1);
                    Shizuku.OnBinderReceivedListener listener = () -> ready.countDown();
                    Shizuku.addBinderReceivedListenerSticky(listener);
                    try { ready.await(2, TimeUnit.SECONDS); }
                    finally { Shizuku.removeBinderReceivedListener(listener); }
                }
                checkActive();
                if ((widget || tile) && !shortcut.equals(resolve(id)))
                    throw new IllegalStateException("단축어가 변경됐어요. 다시 눌러 주세요.");
                var result = new Automations(this).manual(shortcut, true, () -> {
                    if (!foreground) return false;
                    try { return shortcut.equals(resolve(id)); }
                    catch (Exception unavailable) { return false; }
                });
                runOnUiThread(() -> complete(result));
            } catch (Exception error) {
                runOnUiThread(() -> { show(Automations.message(error)); finish(); });
            }
        });
    }

    private void confirm(ShortcutStore.Shortcut s, int mask) {
        if (!foreground || isFinishing() || getSystemService(KeyguardManager.class).isDeviceLocked()) { finish(); return; }
        String message = mask == 0 ? "" : "변경할 설정 · " + DeviceOption.labels(mask);
        if ((mask & DeviceOption.DEBUG) != 0) message += "\n디버깅을 끄면 ADB 연결이 끊겨요.";
        if (s.writesSim()) message += "\n" + SimAction.confirm(s.steps());
        if (RestorePolicy.configured(s.steps())) message += "\n단축어에 지정된 시점에 원래 설정을 복원합니다.";
        var themed = new android.view.ContextThemeWrapper(this,R.style.AppTheme);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(themed)
                .setTitle(s.title() + " 실행").setMessage(message.trim())
                .setNegativeButton("취소",(d,i) -> finish()).setOnCancelListener(d -> finish())
                .setPositiveButton("실행",(d,i) -> invoke(true)).show();
    }

    @Override protected void onPause() {
        foreground = false;
        super.onPause();
    }

    private void checkActive() {
        if (!foreground || getSystemService(KeyguardManager.class).isDeviceLocked())
            throw new IllegalStateException("잠금을 해제하고 바로가기를 다시 눌러 주세요.");
    }

    private void complete(ShortcutStore.Evaluation evaluation) {
        var hold = new SettingHold(this);
        boolean launched = false;
        try {
            checkActive();
            var target = evaluation.result().destination();
            if (target == null) {
                var lines = new java.util.ArrayList<>(evaluation.result().messages());
                if (!evaluation.optionStatus().isEmpty()) lines.add(evaluation.optionStatus());
                if (!evaluation.result().targets().isEmpty()) lines.add(evaluation.result().targetSummary() + " 확인");
                show(lines.isEmpty() ? "실행 조건이 맞지 않아요." : String.join(" · ",lines));
            } else {
                Intent dest = new Destinations(this).resolve(target);
                startActivity(dest.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                launched = true;
            }
        } catch (RuntimeException error) { show(Automations.message(error)); }
        finally {
            hold.launched(evaluation.session(), launched);
            finish();
        }
    }

    private void show(String text) { Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show(); }
}
