package kr.bbm.foldflow;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** One visible service for opt-in app events and durable settings restoration. */
public final class RestoreService extends Service {
    private boolean pinned, holding;
    private static final int ID = 7141;
    static final String REVIEW = "kr.bbm.foldflow.REVIEW_SETTINGS";
    private static volatile CompletableFuture<Void> ready;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean destroyed;
    private boolean busy;
    private String shown;
    private SettingHold session;
    private NotificationManager notifications;
    private AppWatch watch;
    private SmartMonitor smart;
    private android.content.SharedPreferences prefs;
    private boolean refresh;
    private long lastExitCheck;
    private final android.content.BroadcastReceiver screen = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_TIME_CHANGED.equals(intent.getAction())) {
                smart.sync();
                smart.catchUp();
            }
            wake();
        }
    };
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener changes = (p, key) -> {
        if (key != null && (key.startsWith(SmartMonitor.PREFIX) || key.startsWith("mark/") ||
                key.equals(Automations.ACTIVE) || key.equals(RuleStore.KEY) ||
                key.equals(ShortcutAccess.KEY) || key.startsWith(AutomationNotifications.PIN) ||
                key.equals(AppWatch.IDS) || key.equals(SettingHold.KEY))) {
            if (!key.equals(SettingHold.KEY)) refresh = true;
            wake();
        }
    };
    private void wake() {
        if (destroyed) return;
        main.removeCallbacks(check);
        main.post(check);
    }
    private static volatile boolean running;

    static boolean running() { return running; }
    static void stopIfIdle(Context context) {
        if (!new SettingHold(context).active() && !new AppWatch(context).any() && !SmartMonitor.any(context)) {
            running = false;
            context.stopService(new Intent(context, RestoreService.class));
        }
    }
    static void resume(Context context) {
        if (running || (!new AppWatch(context).any() && !SmartMonitor.any(context) && !new SettingHold(context).active())) return;
        try { context.startForegroundService(new Intent(context, RestoreService.class)); }
        catch (RuntimeException e) { new AppWatch(context).note("AutoFlow를 열어 앱 감지를 다시 시작하세요."); }
    }
    public static final class Restart extends android.content.BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) ||
                    Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                UpdateJob.restart(context);
                ShortcutWidget.changed(context);
                resume(context);
            }
        }
    }

    /** Called on the single I/O worker. Restoration still requires a visible recovery channel. */
    static void ensure(Context app) throws Exception {
        if (new SettingHold(app).active() && !AutomationNotifications.allowed(app, AutomationNotifications.HOLD))
            throw new IllegalStateException("설정 유지 안내를 받으려면 AutoFlow 알림을 허용하세요.");
        if (running) return;
        var wait = new CompletableFuture<Void>();
        ready = wait;
        try {
            app.startForegroundService(new Intent(app, RestoreService.class));
            wait.get(4, TimeUnit.SECONDS);
        } catch (Exception failed) {
            throw new IllegalStateException("AutoFlow를 화면에 열고 다시 실행하세요.");
        } finally { ready = null; }
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onCreate() {
        super.onCreate();
        session = new SettingHold(this);
        watch = new AppWatch(this);
        smart = new SmartMonitor(this, main, this::wake);
        prefs = getSharedPreferences("fold_flow", 0);
        prefs.registerOnSharedPreferenceChangeListener(changes);
        var filter = new android.content.IntentFilter(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        registerReceiver(screen, filter);
        notifications = getSystemService(NotificationManager.class);
        AutomationNotifications.register(this);
    }
    private String description() {
        if (session.active()) return session.status();
        if (!smart.active()) return watch.status();
        return (watch.any() ? watch.status() + " · " : "") + smart.status();
    }
    private boolean pin() { return watch.pinned() || smart.pinned(); }
    private Notification message(String status) {
        Intent review = new Intent(this, MainActivity.class).setAction(REVIEW)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        var open = PendingIntent.getActivity(this, ID, review, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        holding = session.active();
        pinned = pin();
        return new Notification.Builder(this, holding ? AutomationNotifications.HOLD : AutomationNotifications.WATCH)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(holding ? "AutoFlow · 설정 유지" : "AutoFlow · 자동화 감지")
                .setContentText(status).setStyle(new Notification.BigTextStyle().bigText(status))
                .setOngoing(holding || pinned).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(open).build();
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            smart.sync();
            shown = description();
            startForeground(ID, message(shown));
            running = true;
            smart.catchUp();
            var waiting = ready;
            if (waiting != null) waiting.complete(null);
            main.removeCallbacks(check);
            main.post(check);
            return START_STICKY;
        } catch (RuntimeException e) {
            var waiting = ready;
            if (waiting != null) waiting.completeExceptionally(e);
            stopSelf();
            return START_NOT_STICKY;
        }
    }
    private final Runnable check = () -> {
        if (destroyed) return;
        if (refresh) { refresh = false; smart.sync(); }
        if (busy) { refresh = true; return; }
        if (!session.active() && !watch.any()) { afterPoll(0); return; }
        busy = true;
        Automations.IO.execute(() -> {
            if (destroyed) return;
            long delay = 0;
            if (watch.any()) {
                if (!session.active() || watch.multi()) delay = watch.poll();
                else watch.reset();
            }
            // A sleeping screen needs no app queries. Resume on screen/unlock broadcasts.
            boolean awake = getSystemService(android.os.PowerManager.class).isInteractive()
                    && !getSystemService(android.app.KeyguardManager.class).isDeviceLocked();
            if (session.active() && awake) {
                long now = android.os.SystemClock.elapsedRealtime();
                if (now - lastExitCheck >= 1400) { lastExitCheck = now; session.poll(); }
                if (delay == 0) delay = 1500;
            }
            long nextDelay = delay;
            main.post(() -> afterPoll(nextDelay));
        });
    };
    private void afterPoll(long delay) {
        busy = false;
        if (destroyed) return;
        if (refresh) { wake(); return; }
        if (!session.active() && !watch.any() && !smart.active()) { running = false; stopSelf(); return; }
        String status = description();
        if (!status.equals(shown) || holding != session.active() || pinned != pin()) {
            notifications.notify(ID, message(status));
            shown = status;
        }
        main.removeCallbacks(check);
        if (delay != 0) main.postDelayed(check, delay);
    }
    @Override public void onDestroy() {
        running = false;
        destroyed = true;
        smart.close();
        prefs.unregisterOnSharedPreferenceChangeListener(changes);
        unregisterReceiver(screen);
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
